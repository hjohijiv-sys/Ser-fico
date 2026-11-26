package com.serafico.orchestrator;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MenuInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

public final class SettingsOptionsCaptureModule extends XposedModule {
    private static final String TAG = "SeraficoSettingsCapture";
    private static final String SETTINGS_PACKAGE = "com.android.settings";
    private static final String FRAGMENT_CLASS =
        "com.android.settings.applications.appinfo.AppInfoDashboardFragment";
    private static final Uri CAPTURE_URI =
        Uri.parse("content://com.serafico.orchestrator.settingscapture");

    @Override
    public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam param) {
        if (getApiVersion() < API_102) {
            log(Log.ERROR, TAG, "Vector API 102 is required; found " + getApiVersion());
        } else {
            log(Log.INFO, TAG, "Loaded read-only Settings option capture module.");
        }
    }

    @Override
    public void onPackageReady(XposedModuleInterface.PackageReadyParam param) {
        if (!SETTINGS_PACKAGE.equals(param.getPackageName())) return;

        try {
            Class<?> fragmentClass = Class.forName(FRAGMENT_CLASS, false, param.getClassLoader());
            boolean installed = false;

            // Install lifecycle hooks independently: one unavailable callback must not
            // prevent the remaining capture hooks from being registered.
            try {
                Method onResume = findMethod(fragmentClass, "onResume", new Class<?>[0]);
                hook(onResume).intercept(chain -> {
                    Object result = chain.proceed();
                    try {
                        captureFragment(chain.getThisObject());
                    } catch (Throwable error) {
                        log(Log.WARN, TAG, "Could not capture app-info preferences.", error);
                    }
                    return result;
                });
                installed = true;
                log(Log.INFO, TAG, "Installed AppInfoDashboardFragment.onResume hook.");
            } catch (Throwable error) {
                log(Log.ERROR, TAG, "Could not hook AppInfoDashboardFragment.onResume.", error);
            }

            // AOSP AppInfoDashboardFragment populates its options menu through
            // onCreateOptionsMenu(Menu, MenuInflater), not onPrepareOptionsMenu(Menu).
            try {
                Method onCreateOptionsMenu = findMethod(fragmentClass,
                    "onCreateOptionsMenu", new Class<?>[]{Menu.class, MenuInflater.class});
                hook(onCreateOptionsMenu).intercept(chain -> {
                    Object result = chain.proceed();
                    try {
                        captureMenu(chain.getThisObject(), (Menu) chain.getArg(0));
                    } catch (Throwable error) {
                        log(Log.WARN, TAG, "Could not capture app-info menu options.", error);
                    }
                    return result;
                });
                installed = true;
                log(Log.INFO, TAG, "Installed AppInfoDashboardFragment.onCreateOptionsMenu hook.");
            } catch (Throwable error) {
                log(Log.WARN, TAG, "App-info menu hook unavailable; preference capture remains active.", error);
            }

            if (!installed) {
                log(Log.ERROR, TAG, "No App Info capture hooks could be installed.");
            } else {
                log(Log.INFO, TAG, "App Info capture hooks active in " + SETTINGS_PACKAGE);
            }
        } catch (Throwable error) {
            log(Log.ERROR, TAG, "Could not load App Info fragment class " + FRAGMENT_CLASS, error);
        }
    }

    private void captureFragment(Object fragment) throws Exception {
        Context context = (Context) invoke(fragment, "getContext");
        String packageName = resolvePackageName(fragment);
        if (context == null || packageName == null || packageName.isEmpty()) return;

        JSONArray options = new JSONArray();
        Object screen = invoke(fragment, "getPreferenceScreen");
        if (screen != null) {
            Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
            collectPreferenceGroup(screen, options, visited);
        }

        Object root = invoke(fragment, "getView");
        if (root instanceof View) collectActionButtons((View) root, options);

        sendInventory(context, packageName, options);
    }

    private void captureMenu(Object fragment, Menu menu) throws Exception {
        if (menu == null) return;
        Context context = (Context) invoke(fragment, "getContext");
        String packageName = resolvePackageName(fragment);
        if (context == null || packageName == null || packageName.isEmpty()) return;

        JSONArray options = new JSONArray();
        for (int i = 0; i < menu.size(); i++) {
            MenuItem item = menu.getItem(i);
            CharSequence title = item.getTitle();
            if (title == null) continue;
            JSONObject entry = new JSONObject();
            entry.put("type", "menu");
            entry.put("id", item.getItemId() == View.NO_ID ? normalize(title.toString()) : String.valueOf(item.getItemId()));
            entry.put("title", title.toString());
            entry.put("present", true);
            entry.put("enabled", item.isEnabled());
            entry.put("visible", item.isVisible());
            options.put(entry);
        }
        sendInventory(context, packageName, options);
    }

    private void collectPreferenceGroup(Object group, JSONArray output, Set<Object> visited) {
        if (group == null || !visited.add(group)) return;
        try {
            int count = ((Number) invoke(group, "getPreferenceCount")).intValue();
            for (int i = 0; i < count; i++) {
                Object preference = invoke(group, "getPreference", new Class<?>[]{int.class}, new Object[]{i});
                if (preference == null) continue;

                JSONObject entry = new JSONObject();
                entry.put("type", "preference");
                Object key = invoke(preference, "getKey");
                Object title = invoke(preference, "getTitle");
                Object summary = invoke(preference, "getSummary");
                String id = key == null ? "" : key.toString();
                String titleText = title == null ? "" : title.toString();
                if (!id.isEmpty() || !titleText.isEmpty()) {
                    entry.put("id", id.isEmpty() ? normalize(titleText) : id);
                    entry.put("key", id);
                    entry.put("title", titleText);
                    entry.put("summary", summary == null ? "" : summary.toString());
                    entry.put("present", true);
                    entry.put("enabled", booleanValue(invokeOptional(preference, "isEnabled"), true));
                    entry.put("visible", booleanValue(invokeOptional(preference, "isVisible"), true));
                    output.put(entry);
                }

                if (hasMethod(preference.getClass(), "getPreferenceCount")) {
                    collectPreferenceGroup(preference, output, visited);
                }
            }
        } catch (Throwable error) {
            log(Log.DEBUG, TAG, "Skipping an unreadable preference group: " + error);
        }
    }

    private void collectActionButtons(View view, JSONArray output) {
        if (view instanceof TextView) {
            CharSequence text = ((TextView) view).getText();
            if (text != null) {
                String label = text.toString().trim();
                String normalized = normalize(label);
                String id = null;
                if ("open".equals(normalized)) id = "open";
                else if (normalized.startsWith("uninstall")) id = "uninstall";
                else if ("force stop".equals(normalized) || "force_stop".equals(normalized)) id = "force_stop";

                if (id != null) {
                    try {
                        JSONObject entry = new JSONObject();
                        entry.put("type", "action");
                        entry.put("id", id);
                        entry.put("title", label);
                        entry.put("present", true);
                        entry.put("enabled", view.isEnabled());
                        entry.put("visible", view.getVisibility() == View.VISIBLE);
                        output.put(entry);
                    } catch (Exception ignored) { }
                }
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                collectActionButtons(group.getChildAt(i), output);
            }
        }
    }

    private void sendInventory(Context context, String packageName, JSONArray options) {
        try {
            Bundle extras = new Bundle();
            extras.putString("package_name", packageName);
            extras.putString("options_json", options.toString());
            ContentResolver resolver = context.getContentResolver();
            resolver.call(CAPTURE_URI, "record_inventory", null, extras);
        } catch (Throwable error) {
            log(Log.WARN, TAG, "Could not deliver captured options to Serafico.", error);
        }
    }

    private String resolvePackageName(Object fragment) {
        try {
            Object args = invoke(fragment, "getArguments");
            if (args instanceof Bundle) {
                String packageName = ((Bundle) args).getString("package");
                if (packageName != null && !packageName.isEmpty()) return packageName;
            }
        } catch (Throwable ignored) { }
        try {
            Object value = invoke(fragment, "getPackageName");
            return value == null ? null : value.toString();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Object invoke(Object target, String name) throws Exception {
        return invoke(target, name, new Class<?>[0], new Object[0]);
    }

    private static Object invoke(Object target, String name, Class<?>[] types, Object[] args) throws Exception {
        Method method = findMethod(target.getClass(), name, types);
        method.setAccessible(true);
        return method.invoke(target, args);
    }

    private static Object invokeOptional(Object target, String name) {
        try { return invoke(target, name); } catch (Throwable ignored) { return null; }
    }

    private static Method findMethod(Class<?> type, String name, Class<?>[] parameters) throws NoSuchMethodException {
        Class<?> current = type;
        while (current != null) {
            try { return current.getDeclaredMethod(name, parameters); }
            catch (NoSuchMethodException ignored) { current = current.getSuperclass(); }
        }
        throw new NoSuchMethodException(name);
    }

    private static boolean hasMethod(Class<?> type, String name) {
        Class<?> current = type;
        while (current != null) {
            for (Method method : current.getDeclaredMethods()) {
                if (method.getName().equals(name) && method.getParameterTypes().length == 0) return true;
            }
            current = current.getSuperclass();
        }
        return false;
    }

    private static boolean booleanValue(Object value, boolean fallback) {
        return value instanceof Boolean ? (Boolean) value : fallback;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(java.util.Locale.ROOT)
            .replaceAll("[^a-z0-9]+", " ").trim();
    }
}
