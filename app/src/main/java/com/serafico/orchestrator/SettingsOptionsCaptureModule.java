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
import android.widget.Button;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.Arrays;
import java.util.HashSet;

public final class SettingsOptionsCaptureModule extends XposedModule {
    private static final String TAG = "SeraficoSettingsCapture";
    private static final String SETTINGS_PACKAGE = "com.android.settings";
    private static final String FRAGMENT_CLASS =
        "com.android.settings.applications.appinfo.AppInfoDashboardFragment";
    private static final Uri CAPTURE_URI =
        Uri.parse("content://com.serafico.orchestrator.settingscapture");
    private static volatile String activePackageName;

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
        log(Log.INFO, TAG, "Package ready: " + param.getPackageName()
            + "; classLoader=" + param.getClassLoader());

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
                        log(Log.INFO, TAG, "onResume invoked for AppInfoDashboardFragment.");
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

            // Capture the selected package before Settings binds its action-button preference.
            try {
                Method onCreate = findMethod(fragmentClass, "onCreate",
                    new Class<?>[]{Bundle.class});
                hook(onCreate).intercept(chain -> {
                    Object fragment = chain.getThisObject();
                    if (FRAGMENT_CLASS.equals(fragment.getClass().getName())) {
                        try {
                            activePackageName = resolvePackageName(fragment);
                            log(Log.INFO, TAG, "Active App Info package set before preference binding: "
                                + activePackageName);
                        } catch (Throwable error) {
                            log(Log.WARN, TAG, "Could not resolve package before App Info creation.", error);
                        }
                    }
                    return chain.proceed();
                });
                log(Log.INFO, TAG, "Installed AppInfoDashboardFragment.onCreate package hook.");
            } catch (Throwable error) {
                log(Log.WARN, TAG, "App Info onCreate package hook unavailable.", error);
            }

            try {
                Class<?> actionPreferenceClass = Class.forName(
                    "com.android.settingslib.widget.ActionButtonsPreference", false,
                    param.getClassLoader());
                Class<?> holderClass = Class.forName(
                    "androidx.preference.PreferenceViewHolder", false, param.getClassLoader());
                Method bindMethod = findMethod(actionPreferenceClass, "onBindViewHolder",
                    new Class<?>[]{holderClass});
                hook(bindMethod).intercept(chain -> {
                    Object result = chain.proceed();
                    try {
                        Object preference = chain.getThisObject();
                        Object key = invokeOptional(preference, "getKey");
                        if ("action_buttons".equals(String.valueOf(key))) {
                            String packageName = activePackageName;
                            Object contextObject = invokeOptional(preference, "getContext");
                            if (packageName != null && contextObject instanceof Context) {
                                Object holder = chain.getArg(0);
                                java.lang.reflect.Field itemViewField =
                                    findField(holder.getClass(), "itemView");
                                itemViewField.setAccessible(true);
                                Object itemView = itemViewField.get(holder);
                                if (itemView instanceof View) {
                                    JSONArray actions = new JSONArray();
                                    collectActionButtons((View) itemView, actions);
                                    sendInventory((Context) contextObject, packageName,
                                        actions, "app_actions");
                                    log(Log.INFO, TAG, "Captured ActionButtonsPreference for "
                                        + packageName + ": " + actions.length() + " actions.");
                                }
                            }
                        }
                    } catch (Throwable error) {
                        log(Log.WARN, TAG, "Could not capture ActionButtonsPreference.", error);
                    }
                    return result;
                });
                log(Log.INFO, TAG, "Installed ActionButtonsPreference.onBindViewHolder hook.");
            } catch (Throwable error) {
                log(Log.WARN, TAG, "ActionButtonsPreference hook unavailable.", error);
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
        activePackageName = packageName;
        log(Log.INFO, TAG, "Capture candidate: targetPackage=" + packageName
            + ", fragment=" + fragment.getClass().getName());
        if (!consumeCaptureRequest(context, packageName)) {
            log(Log.DEBUG, TAG, "No pending manual App Info capture request for " + packageName);
            return;
        }
        log(Log.INFO, TAG, "Manual App Info capture authorized for " + packageName);
        if (context == null) {
            log(Log.WARN, TAG, "Capture aborted: fragment context is null.");
            return;
        }
        if (packageName == null || packageName.isEmpty()) {
            log(Log.WARN, TAG, "Capture aborted: target app package could not be resolved.");
            return;
        }

        JSONArray options = new JSONArray();
        Object listView = invokeOptional(fragment, "getListView");
        Object adapter = listView == null ? null : invokeOptional(listView, "getAdapter");
        if (adapter != null) {
            collectRenderedPreferenceAdapter(adapter, options);
            log(Log.INFO, TAG, "Captured " + options.length()
                + " rows from the App Info RecyclerView adapter.");
        } else {
            log(Log.WARN, TAG, "App Info RecyclerView adapter unavailable; no preference tree fallback used.");
        }

        log(Log.INFO, TAG, "Manual App Info inventory ready for " + packageName
            + ": " + options.length() + " rendered adapter rows.");
        sendInventory(context, packageName, options, "app_preferences");
    }

    private boolean consumeCaptureRequest(Context context, String packageName) {
        try {
            Bundle response = context.getContentResolver().call(
                CAPTURE_URI, "consume_capture_request", packageName, null);
            return response != null && response.getBoolean("capture_requested", false);
        } catch (Throwable error) {
            log(Log.WARN, TAG, "Could not verify manual capture request.", error);
            return false;
        }
    }

    /**
     * Reads only rows exposed by the fragment's actual RecyclerView adapter.
     * This avoids recursively traversing PreferenceScreen, which also contains
     * controller-backed and auxiliary preferences that are not part of the rendered list.
     */
    private void collectRenderedPreferenceAdapter(Object adapter, JSONArray output) {
        try {
            int count = ((Number) invoke(adapter, "getItemCount")).intValue();
            Method getItem = findMethod(adapter.getClass(), "getItem",
                new Class<?>[]{int.class});
            getItem.setAccessible(true);
            Set<String> seen = new HashSet<>();
            for (int position = 0; position < count; position++) {
                Object preference = getItem.invoke(adapter, position);
                if (preference == null) continue;

                String className = preference.getClass().getName();
                String simpleName = preference.getClass().getSimpleName();
                if (simpleName.toLowerCase(java.util.Locale.ROOT).contains("category")
                        || simpleName.equals("PreferenceScreen")
                        || simpleName.contains("ActionButtons")
                        || simpleName.contains("AppHeader")
                        || simpleName.contains("HeaderPreference")) continue;

                Object visibleValue = invokeOptional(preference, "isVisible");
                if (!booleanValue(visibleValue, true)) continue;

                Object titleValue = invokeOptional(preference, "getTitle");
                String title = titleValue == null ? "" : titleValue.toString().trim();
                if (title.isEmpty()) continue;

                Object keyValue = invokeOptional(preference, "getKey");
                String key = keyValue == null ? "" : keyValue.toString().trim();
                String stableId = key.isEmpty() ? className + "#" + position : key;
                if (!seen.add(stableId)) continue;

                JSONObject entry = new JSONObject();
                entry.put("id", stableId);
                entry.put("key", key);
                entry.put("title", title);
                Object summaryValue = invokeOptional(preference, "getSummary");
                entry.put("summary", summaryValue == null ? "" : summaryValue.toString());
                entry.put("type", "preference");
                entry.put("category", "app_preference");
                entry.put("source", "app_info_recycler_adapter");
                entry.put("element_type", className);
                entry.put("adapter_position", position);
                entry.put("present", true);
                entry.put("enabled", booleanValue(
                    invokeOptional(preference, "isEnabled"), true));
                entry.put("visible", true);
                entry.put("selectable", booleanValue(
                    invokeOptional(preference, "isSelectable"), false));
                output.put(entry);
            }
        } catch (Throwable error) {
            log(Log.ERROR, TAG, "Could not enumerate rendered App Info adapter rows.", error);
        }
    }

    private void collectActionButtons(View view, JSONArray output) {
        // ActionButtonsPreference uses real Button widgets; matching arbitrary TextViews
        // could accidentally classify labels elsewhere in Settings as app actions.
        if (view instanceof Button && view.getVisibility() == View.VISIBLE) {
            CharSequence text = ((Button) view).getText();
            if (text != null) {
                String label = text.toString().trim();
                String normalized = normalize(label);
                String id = null;
                if ("open".equals(normalized)) id = "open";
                else if (normalized.startsWith("uninstall")) id = "uninstall";
                else if ("force stop".equals(normalized) || "force_stop".equals(normalized)) id = "force_stop";
                else if ("disable".equals(normalized)) id = "disable";
                else if ("enable".equals(normalized)) id = "enable";

                if (id != null) {
                    try {
                        JSONObject entry = new JSONObject();
                        entry.put("type", "action");
                        entry.put("id", id);
                        entry.put("title", label);
                        entry.put("present", true);
                        entry.put("enabled", view.isEnabled());
                        entry.put("visible", view.getVisibility() == View.VISIBLE);
                        entry.put("category", "app_action");
                        entry.put("source", "action_buttons");
                        entry.put("element_type", view.getClass().getName());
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

    private void sendInventory(Context context, String packageName, JSONArray options, String scope) {
        try {
            Bundle extras = new Bundle();
            extras.putString("package_name", packageName);
            extras.putString("options_json", options.toString());
            extras.putString("inventory_scope", scope);
            log(Log.INFO, TAG, "Sending inventory to provider: target=" + packageName
                + ", count=" + options.length() + ", uri=" + CAPTURE_URI);
            ContentResolver resolver = context.getContentResolver();
            Bundle response = resolver.call(CAPTURE_URI, "record_inventory", null, extras);
            if (response == null) {
                log(Log.ERROR, TAG, "Provider returned null response for " + packageName);
            } else {
                log(Log.INFO, TAG, "Provider response for " + packageName
                    + ": stored=" + response.getBoolean("stored", false)
                    + ", option_count=" + response.getInt("option_count", -1)
                    + ", response=" + response);
            }
        } catch (Throwable error) {
            log(Log.ERROR, TAG, "Could not deliver captured options for " + packageName, error);
        }
    }

    private String resolvePackageName(Object fragment) {
        try {
            Object args = invoke(fragment, "getArguments");
            if (args instanceof Bundle) {
                Bundle bundle = (Bundle) args;
                log(Log.DEBUG, TAG, "Fragment arguments: " + bundle);
                String[] keys = {"package", "package_name", "packageName",
                    "arg_package_name", "packageNameKey"};
                for (String key : keys) {
                    String value = bundle.getString(key);
                    if (value != null && !value.isEmpty()) {
                        log(Log.INFO, TAG, "Resolved target package from argument '" + key + "': " + value);
                        return value;
                    }
                }
            } else {
                log(Log.WARN, TAG, "Fragment arguments unavailable: " + args);
            }
        } catch (Throwable error) {
            log(Log.WARN, TAG, "Could not inspect fragment arguments.", error);
        }
        for (String fieldName : new String[]{"mPackageName", "mPackageInfo"}) {
            try {
                java.lang.reflect.Field field = findField(fragment.getClass(), fieldName);
                field.setAccessible(true);
                Object value = field.get(fragment);
                if (value instanceof String && !((String) value).isEmpty()) {
                    log(Log.INFO, TAG, "Resolved target package from field '" + fieldName + "': " + value);
                    return (String) value;
                }
                if (value != null) {
                    Object packageName = invokeOptional(value, "getPackageName");
                    if (packageName instanceof String && !((String) packageName).isEmpty()) {
                        log(Log.INFO, TAG, "Resolved target package from " + fieldName
                            + ".getPackageName(): " + packageName);
                        return (String) packageName;
                    }
                    try {
                        java.lang.reflect.Field packageField = findField(value.getClass(), "packageName");
                        packageField.setAccessible(true);
                        Object packageValue = packageField.get(value);
                        if (packageValue instanceof String && !((String) packageValue).isEmpty()) {
                            log(Log.INFO, TAG, "Resolved target package from " + fieldName
                                + ".packageName: " + packageValue);
                            return (String) packageValue;
                        }
                    } catch (Throwable ignored) { }
                }
            } catch (Throwable error) {
                log(Log.DEBUG, TAG, "Field fallback '" + fieldName + "' unavailable: " + error);
            }
        }
        log(Log.ERROR, TAG, "Unable to resolve target package from AppInfoDashboardFragment.");
        return null;
    }

    private static java.lang.reflect.Field findField(Class<?> type, String name)
            throws NoSuchFieldException {
        Class<?> current = type;
        while (current != null) {
            try { return current.getDeclaredField(name); }
            catch (NoSuchFieldException ignored) { current = current.getSuperclass(); }
        }
        throw new NoSuchFieldException(name);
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
