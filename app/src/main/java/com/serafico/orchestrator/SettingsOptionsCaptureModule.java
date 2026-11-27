package com.serafico.orchestrator;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MenuInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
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
    private static final ThreadLocal<String> activeOptionClickKey = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> diagnosticInProgress = new ThreadLocal<>();
    private static final Set<ClassLoader> installedSettingsLoaders = Collections.newSetFromMap(
        new java.util.WeakHashMap<ClassLoader, Boolean>());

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
        String packageName = param.getPackageName();
        if (packageName != null && packageName.toLowerCase(java.util.Locale.ROOT)
                .contains("permissioncontroller")) {
            installPermissionControllerActivityDiagnostics(param.getClassLoader(), packageName);
            return;
        }
        if (!SETTINGS_PACKAGE.equals(packageName)) return;
        synchronized (installedSettingsLoaders) {
            if (!installedSettingsLoaders.add(param.getClassLoader())) {
                log(Log.DEBUG, TAG, "Settings hooks already installed for this class loader.");
                return;
            }
        }
        log(Log.INFO, TAG, "Package ready: " + packageName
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

            installSettingsFragmentDestinationGuard(param.getClassLoader());
            installFragmentLifecycleDiagnostic(param.getClassLoader());
            installActivityRouteDiagnostics(param.getClassLoader());

            // Lock hidden App Info rows in the actual Settings preference hierarchy.
            try {
                Class<?> preferenceClass = Class.forName(
                    "androidx.preference.Preference", false, param.getClassLoader());
                Class<?> holderClass = Class.forName(
                    "androidx.preference.PreferenceViewHolder", false, param.getClassLoader());
                Method bindPreference = findMethod(preferenceClass, "onBindViewHolder",
                    new Class<?>[]{holderClass});
                hook(bindPreference).intercept(chain -> {
                    Object preference = chain.getThisObject();
                    String boundPackageName = activePackageName;
                    String optionId = "";
                    boolean locked = false;
                    try {
                        Object keyValue = invokeOptional(preference, "getKey");
                        optionId = keyValue == null ? "" : keyValue.toString();
                        Object contextObject = invokeOptional(preference, "getContext");
                        if (contextObject instanceof Context && boundPackageName != null
                                && !boundPackageName.isEmpty() && !optionId.isEmpty()) {
                            locked = isOptionLocked((Context) contextObject, boundPackageName, optionId);
                        }
                        // Set the Preference state BEFORE Android binds its row. The
                        // original implementation did this after chain.proceed(), too
                        // late for Preference.onBindViewHolder() to render disabled state.
                        if (locked) {
                            invoke(preference, "setEnabled",
                                new Class<?>[]{boolean.class}, new Object[]{false});
                            invoke(preference, "setSelectable",
                                new Class<?>[]{boolean.class}, new Object[]{false});
                        }
                    } catch (Throwable error) {
                        log(Log.WARN, TAG, "Could not resolve App Info preference lock before binding.", error);
                    }
                    Object result = chain.proceed();
                    if (locked) {
                        try {
                            Object holder = chain.getArg(0);
                            java.lang.reflect.Field itemViewField = findField(holder.getClass(), "itemView");
                            itemViewField.setAccessible(true);
                            Object itemView = itemViewField.get(holder);
                            if (itemView instanceof View) {
                                View row = (View) itemView;
                                row.setAlpha(0.42f);
                                row.setEnabled(false);
                                row.setClickable(false);
                                row.setLongClickable(false);
                                row.setFocusable(false);
                            }
                            log(Log.INFO, TAG, "Applied disabled visual lock: package="
                                + boundPackageName + ", preferenceKey=" + optionId);
                        } catch (Throwable error) {
                            log(Log.WARN, TAG, "Could not render App Info preference lock.", error);
                        }
                    }
                    return result;
                });
                log(Log.INFO, TAG, "Installed App Info preference lock binding hook.");
            } catch (Throwable error) {
                log(Log.ERROR, TAG, "Could not hook App Info preference binding.", error);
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
                            String actionPackageName = activePackageName;
                            Object contextObject = invokeOptional(preference, "getContext");
                            if (actionPackageName != null && contextObject instanceof Context) {
                                Object holder = chain.getArg(0);
                                java.lang.reflect.Field itemViewField =
                                    findField(holder.getClass(), "itemView");
                                itemViewField.setAccessible(true);
                                Object itemView = itemViewField.get(holder);
                                if (itemView instanceof View) {
                                    JSONArray actions = new JSONArray();
                                    View actionRoot = (View) itemView;
                                    collectActionButtons(actionRoot, actions);
                                    // App Actions are ordinary Android Buttons inside the
                                    // special ActionButtonsPreference, not Preference rows.
                                    // Their granular keys are stored as action:<id>.
                                    applyActionLocks(actionRoot, (Context) contextObject, actionPackageName);
                                    sendInventory((Context) contextObject, actionPackageName,
                                        actions, "app_actions");
                                    log(Log.INFO, TAG, "Captured and checked ActionButtonsPreference for "
                                        + actionPackageName + ": " + actions.length() + " actions.");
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

    /**
     * Intercepts Settings' generic fragment-routing method before it instantiates the
     * destination. This covers destinations reached through Settings navigation rather
     * than a new Activity.
     */
    private void installSettingsFragmentDestinationGuard(ClassLoader loader) {
        try {
            Class<?> settingsActivity = Class.forName(
                "com.android.settings.SettingsActivity", false, loader);
            Method switchMethod = null;
            for (Method candidate : settingsActivity.getDeclaredMethods()) {
                if ("switchToFragment".equals(candidate.getName())
                        && candidate.getParameterTypes().length >= 2
                        && candidate.getParameterTypes()[0] == String.class
                        && Bundle.class.isAssignableFrom(candidate.getParameterTypes()[1])) {
                    switchMethod = candidate;
                    break;
                }
            }
            if (switchMethod == null) throw new NoSuchMethodException("SettingsActivity.switchToFragment");
            hook(switchMethod).intercept(chain -> {
                String destination = String.valueOf(chain.getArg(0));
                Object args = chain.getArg(1);
                String targetPackage = resolvePackageFromBundle(args);
                Object activity = chain.getThisObject();
                Object context = activity instanceof Context ? activity : null;
                if (context instanceof Context) {
                    logDestinationDiagnostic((Context) context, "switchToFragment",
                        destination, args instanceof Bundle ? (Bundle) args : null, null, null);
                }
                String clickedKey = activeOptionClickKey.get();
                if (context instanceof Context && targetPackage != null
                        && clickedKey != null && !clickedKey.isEmpty()) {
                    recordDestinationMapping((Context) context, targetPackage,
                        clickedKey, "fragment", destination, null);
                }
                if (context instanceof Context && targetPackage != null
                        && isDestinationLocked((Context) context, targetPackage,
                            "fragment", destination)) {
                    log(Log.INFO, TAG, "Blocked Settings fragment before instantiation: package="
                        + targetPackage + ", destination=" + destination);
                    return null;
                }
                return chain.proceed();
            });
            // SubSettingLauncher is the common Android Settings route used by many
            // secondary pages. Guard it before it constructs/starts the SubSettings
            // Activity; this catches routes that never call switchToFragment in the
            // originating Activity and keeps the check package-aware.
            try {
                Class<?> launcherClass = Class.forName(
                    "com.android.settings.core.SubSettingLauncher", false, loader);
                int launcherHooks = 0;
                for (Method candidate : launcherClass.getDeclaredMethods()) {
                    String methodName = candidate.getName();
                    boolean supported = "launch".equals(methodName)
                        && candidate.getParameterTypes().length == 0;
                    boolean launchWithIntent = "launchWithIntent".equals(methodName)
                        && candidate.getParameterTypes().length == 1
                        && android.content.Intent.class.isAssignableFrom(
                            candidate.getParameterTypes()[0]);
                    if (!supported && !launchWithIntent) continue;
                    final boolean usesIntent = launchWithIntent;
                    hook(candidate).intercept(chain -> {
                        try {
                            Object launcher = chain.getThisObject();
                            Object contextValue = readFieldOptional(launcher, "mContext");
                            String destination = null;
                            Object arguments = null;
                            if (usesIntent) {
                                Object intentValue = chain.getArg(0);
                                if (intentValue instanceof android.content.Intent) {
                                    android.content.Intent launchIntent =
                                        (android.content.Intent) intentValue;
                                    destination = launchIntent.getStringExtra(
                                        ":settings:show_fragment");
                                    arguments = launchIntent.getBundleExtra(
                                        ":settings:show_fragment_args");
                                }
                            } else {
                                Object request = readFieldOptional(launcher, "mLaunchRequest");
                                Object destinationValue =
                                    readFieldOptional(request, "mDestinationName");
                                destination = destinationValue == null
                                    ? null : destinationValue.toString();
                                arguments = readFieldOptional(request, "mArguments");
                            }
                            String targetPackage = resolvePackageFromBundle(arguments);
                            if (contextValue instanceof Context) {
                                logDestinationDiagnostic((Context) contextValue,
                                    usesIntent ? "SubSettingLauncher.launchWithIntent" : "SubSettingLauncher.launch",
                                    destination, arguments instanceof Bundle ? (Bundle) arguments : null,
                                    null, usesIntent ? chain.getArg(0) : null);
                            }
                            if (contextValue instanceof Context && targetPackage != null
                                    && destination != null && !destination.isEmpty()
                                    && isDestinationLocked((Context) contextValue,
                                        targetPackage, "fragment", destination)) {
                                log(Log.INFO, TAG, "Blocked SubSettingLauncher route before "
                                    + "Activity launch: package=" + targetPackage
                                    + ", destination=" + destination);
                                return null;
                            }
                        } catch (Throwable error) {
                            log(Log.WARN, TAG, "Could not evaluate SubSettingLauncher route; "
                                + "allowing normal Settings navigation.", error);
                        }
                        return chain.proceed();
                    });
                    launcherHooks++;
                }
                log(Log.INFO, TAG, "Installed SubSettingLauncher pre-launch guards: "
                    + launcherHooks);
            } catch (Throwable error) {
                log(Log.WARN, TAG, "SubSettingLauncher guard unavailable.", error);
            }
            log(Log.INFO, TAG, "Installed generic SettingsActivity fragment destination guard.");
            try {
                Class<?> dashboardClass = Class.forName(
                    "com.android.settings.dashboard.DashboardFragment", false, loader);
                Class<?> preferenceClass = Class.forName(
                    "androidx.preference.Preference", false, loader);
                Method preferenceClick = findMethod(dashboardClass, "onPreferenceTreeClick",
                    new Class<?>[]{preferenceClass});
                hook(preferenceClick).intercept(chain -> {
                    Object dashboard = chain.getThisObject();
                    String dashboardName = dashboard == null ? "" : dashboard.getClass().getName();
                    if (!FRAGMENT_CLASS.equals(dashboardName)) return chain.proceed();
                    Object preference = chain.getArg(0);
                    Object keyValue = invokeOptional(preference, "getKey");
                    String previous = activeOptionClickKey.get();
                    activeOptionClickKey.set(keyValue == null ? null : keyValue.toString());
                    try {
                        return chain.proceed();
                    } finally {
                        if (previous == null) activeOptionClickKey.remove();
                        else activeOptionClickKey.set(previous);
                    }
                });

                Class<?> activityClass = Class.forName("android.app.Activity", false, loader);
                Method startForResult = findMethod(activityClass, "startActivityForResult",
                    new Class<?>[]{android.content.Intent.class, int.class});
                hook(startForResult).intercept(chain -> {
                    try {
                        String clickedKey = activeOptionClickKey.get();
                        String packageName = activePackageName;
                        Object intent = chain.getArg(0);
                        Object context = chain.getThisObject();
                        if (context instanceof Context) {
                            logDestinationDiagnostic((Context) context, "Activity.startActivityForResult",
                                null, null, null, intent);
                            logRouteEvent((Context) context, "Activity.startActivityForResult",
                                intent instanceof android.content.Intent
                                    ? (android.content.Intent) intent : null, null);
                        }
                        String targetPackage = resolvePackageFromIntent(intent);
                    if (targetPackage == null && clickedKey != null) targetPackage = packageName;
                    if (targetPackage != null && context instanceof Context) {
                        if (clickedKey != null && packageName != null) {
                            recordDestinationMapping((Context) context, packageName,
                                clickedKey, "activity", null, intent);
                        }
                        String destination = "";
                        if (intent instanceof android.content.Intent) {
                            android.content.Intent launchIntent = (android.content.Intent) intent;
                            if (launchIntent.getComponent() != null) {
                                destination = launchIntent.getComponent().getClassName();
                            } else if (launchIntent.getAction() != null) {
                                destination = launchIntent.getAction();
                            }
                        }
                        if (!destination.isEmpty() && isActivityDestinationLocked(
                                (Context) context, targetPackage, destination, intent)) {
                            log(Log.INFO, TAG, "Blocked Activity launch in Settings before system dispatch: "
                                + "package=" + targetPackage + ", destination=" + destination);
                            return null;
                        }
                    }
                    } catch (Throwable error) {
                        log(Log.WARN, TAG, "Could not learn Activity destination from preference click.", error);
                    }
                    return chain.proceed();
                });
                log(Log.INFO, TAG, "Installed generic preference-click destination discovery hooks.");
                // Catch Fragment transactions that do not pass through SettingsActivity's
                // switchToFragment method. The transaction is canceled before FragmentManager
                // attaches or displays any of its destination fragments.
                try {
                    Class<?> backStackRecord = Class.forName(
                        "androidx.fragment.app.BackStackRecord", false, loader);
                    int transactionHooks = 0;
                    for (Method commitMethod : backStackRecord.getDeclaredMethods()) {
                        String commitName = commitMethod.getName();
                        if (!("commit".equals(commitName)
                                || "commitAllowingStateLoss".equals(commitName)
                                || "commitNow".equals(commitName)
                                || "commitNowAllowingStateLoss".equals(commitName))) continue;
                        final Method hookedCommitMethod = commitMethod;
                        hook(hookedCommitMethod).intercept(chain -> {
                        try {
                            Object transaction = chain.getThisObject();
                            Object operations = readFieldOptional(transaction, "mOps");
                            Object manager = readFieldOptional(transaction, "mManager");
                            Object host = readFieldOptional(manager, "mHost");
                            Object context = readFieldOptional(host, "mContext");
                            if (!(context instanceof Context)) {
                                Object activity = readFieldOptional(host, "mActivity");
                                if (activity instanceof Context) context = activity;
                            }
                            if (context instanceof Context && operations instanceof java.util.List) {
                                for (Object operation : (java.util.List<?>) operations) {
                                    Object fragment = readFieldOptional(operation, "mFragment");
                                    if (fragment == null) continue;
                                    Object args = invokeOptional(fragment, "getArguments");
                                    logDestinationDiagnostic((Context) context, "FragmentTransaction",
                                        fragment.getClass().getName(), args instanceof Bundle ? (Bundle) args : null,
                                        fragment, null);
                                    String targetPackage = resolvePackageFromBundle(args);
                                    String destination = fragment.getClass().getName();
                                    String clickedKey = activeOptionClickKey.get();
                                    if (targetPackage != null && clickedKey != null
                                            && !clickedKey.isEmpty()) {
                                        recordDestinationMapping((Context) context, targetPackage,
                                            clickedKey, "fragment", destination, null);
                                    }
                                    if (targetPackage != null && isDestinationLocked(
                                            (Context) context, targetPackage, "fragment", destination)) {
                                        log(Log.INFO, TAG, "Canceled Fragment transaction before attachment: "
                                            + "package=" + targetPackage + ", destination=" + destination);
                                        return hookedCommitMethod.getReturnType() == int.class ? -1 : null;
                                    }
                                }
                            }
                        } catch (Throwable error) {
                            log(Log.WARN, TAG, "Fragment transaction destination check failed; "
                                + "allowing normal transaction.", error);
                        }
                        return chain.proceed();
                        });
                        transactionHooks++;
                    }
                    if (transactionHooks == 0) {
                        throw new NoSuchMethodException("No supported BackStackRecord commit methods");
                    }
                    log(Log.INFO, TAG, "Installed FragmentManager commit guards: " + transactionHooks);
                } catch (Throwable error) {
                    log(Log.WARN, TAG, "Generic FragmentManager transaction guard unavailable.", error);
                }

            } catch (Throwable error) {
                log(Log.WARN, TAG, "Preference-click destination discovery hooks unavailable.", error);
            }
        } catch (Throwable error) {
            log(Log.WARN, TAG, "Generic Settings fragment destination hook unavailable.", error);
        }
    }

    /**
     * Diagnostic-only observer: records the requested route and the Fragment class
     * that AndroidX actually creates. It never changes navigation or policy decisions.
     */
    private void installFragmentLifecycleDiagnostic(ClassLoader loader) {
        try {
            Class<?> fragmentClass = Class.forName("androidx.fragment.app.Fragment", false, loader);
            Method performCreate = findMethod(fragmentClass, "performCreate",
                new Class<?>[]{Bundle.class});
            hook(performCreate).intercept(chain -> {
                Object fragment = chain.getThisObject();
                try {
                    Object activity = invokeOptional(fragment, "getActivity");
                    Context context = activity instanceof Context ? (Context) activity : null;
                    Object args = invokeOptional(fragment, "getArguments");
                    if (context != null) {
                        logDestinationDiagnostic(context, "Fragment.performCreate",
                            fragment.getClass().getName(),
                            args instanceof Bundle ? (Bundle) args : null, fragment, null);
                    }
                } catch (Throwable error) {
                    log(Log.WARN, TAG, "Destination diagnostic could not inspect created Fragment.", error);
                }
                return chain.proceed();
            });
            log(Log.INFO, TAG, "Installed destination diagnostic on AndroidX Fragment.performCreate.");
        } catch (Throwable error) {
            log(Log.WARN, TAG, "AndroidX Fragment lifecycle diagnostic unavailable.", error);
        }
    }

    /**
     * Runs in the PermissionController package's own process. Settings-side lifecycle
     * hooks cannot observe the resolved Activity when the permission UI is hosted there.
     */
    private void installPermissionControllerActivityDiagnostics(ClassLoader loader,
            String packageName) {
        synchronized (installedSettingsLoaders) {
            if (!installedSettingsLoaders.add(loader)) return;
        }
        try {
            Class<?> activityClass = Class.forName("android.app.Activity", false, loader);
            int installed = 0;
            for (Method candidate : activityClass.getDeclaredMethods()) {
                String name = candidate.getName();
                Class<?>[] types = candidate.getParameterTypes();
                boolean create = "performCreate".equals(name) && types.length >= 1
                    && Bundle.class.isAssignableFrom(types[0]);
                boolean lifecycle = ("performStart".equals(name)
                    || "performResume".equals(name)) && types.length == 0;
                boolean newIntent = "onNewIntent".equals(name) && types.length == 1
                    && android.content.Intent.class.isAssignableFrom(types[0]);
                if (!create && !lifecycle && !newIntent) continue;
                hook(candidate).intercept(chain -> {
                    Object result = chain.proceed();
                    Object host = chain.getThisObject();
                    if (host instanceof android.app.Activity
                            && !Boolean.TRUE.equals(diagnosticInProgress.get())) {
                        android.app.Activity activity = (android.app.Activity) host;
                        logRouteEvent(activity, "PermissionController."
                            + activity.getClass().getName() + "." + name,
                            activity.getIntent(), null);
                    }
                    return result;
                });
                installed++;
            }
            log(Log.INFO, TAG, "Installed PermissionController resolved-Activity diagnostics: "
                + installed + "; package=" + packageName);
        } catch (Throwable error) {
            log(Log.WARN, TAG, "Could not install PermissionController Activity diagnostics for "
                + packageName, error);
        }
    }

    /** Diagnostic-only hooks for observing actual Settings route dispatch and lifecycle. */
    private void installActivityRouteDiagnostics(ClassLoader loader) {
        int installed = 0;
        try {
            Class<?> activityClass = Class.forName("android.app.Activity", false, loader);
            for (Method candidate : activityClass.getDeclaredMethods()) {
                String name = candidate.getName();
                Class<?>[] types = candidate.getParameterTypes();
                if ("startActivity".equals(name)
                        && types.length >= 1 && android.content.Intent.class.isAssignableFrom(types[0])) {
                    hook(candidate).intercept(chain -> {
                        Object value = chain.getArg(0); Object host = chain.getThisObject();
                        if (host instanceof Context && !Boolean.TRUE.equals(diagnosticInProgress.get())) logRouteEvent((Context) host, "Activity.startActivity", value instanceof android.content.Intent ? (android.content.Intent) value : null, null);
                        return chain.proceed();
                    }); installed++;
                } else if ("performCreate".equals(name) && types.length >= 1 && Bundle.class.isAssignableFrom(types[0])) {
                    hook(candidate).intercept(chain -> {
                        Object result = chain.proceed(); Object host = chain.getThisObject();
                        if (host instanceof android.app.Activity) { android.app.Activity a = (android.app.Activity) host; logRouteEvent(a, "Activity.performCreate:" + signature(candidate), a.getIntent(), null); }
                        return result;
                    }); installed++;
                } else if (("performStart".equals(name) || "performResume".equals(name)) && types.length == 0) {
                    hook(candidate).intercept(chain -> {
                        Object result = chain.proceed(); Object host = chain.getThisObject();
                        if (host instanceof android.app.Activity) { android.app.Activity a = (android.app.Activity) host; logRouteEvent(a, "Activity." + name, a.getIntent(), null); }
                        return result;
                    }); installed++;
                } else if ("onNewIntent".equals(name) && types.length == 1 && android.content.Intent.class.isAssignableFrom(types[0])) {
                    hook(candidate).intercept(chain -> {
                        Object value = chain.getArg(0); Object host = chain.getThisObject();
                        if (host instanceof Context) logRouteEvent((Context) host, "Activity.onNewIntent", value instanceof android.content.Intent ? (android.content.Intent) value : null, null);
                        return chain.proceed();
                    }); installed++;
                }
            }
            log(Log.INFO, TAG, "Installed Activity route/lifecycle diagnostic hooks: " + installed);
        } catch (Throwable error) { log(Log.WARN, TAG, "Activity route diagnostics partially unavailable.", error); }
        try {
            Class<?> fragmentClass = Class.forName("androidx.fragment.app.Fragment", false, loader);
            int count = 0;
            for (Method candidate : fragmentClass.getDeclaredMethods()) {
                String name = candidate.getName(); Class<?>[] types = candidate.getParameterTypes();
                if ("startActivity".equals(name) && types.length >= 1 && android.content.Intent.class.isAssignableFrom(types[0])) {
                    hook(candidate).intercept(chain -> {
                        Object value = chain.getArg(0); Object f = chain.getThisObject(); Object a = invokeOptional(f, "getActivity");
                        if (a instanceof Context) logRouteEvent((Context) a, "Fragment." + name + ":" + f.getClass().getName(), value instanceof android.content.Intent ? (android.content.Intent) value : null, f);
                        return chain.proceed();
                    }); count++;
                } else if (("performStart".equals(name) || "performResume".equals(name)) && types.length == 0) {
                    hook(candidate).intercept(chain -> {
                        Object result = chain.proceed(); Object f = chain.getThisObject(); Object a = invokeOptional(f, "getActivity"); Object args = invokeOptional(f, "getArguments");
                        if (a instanceof Context) logDestinationDiagnostic((Context) a, "Fragment." + name, f.getClass().getName(), args instanceof Bundle ? (Bundle) args : null, f, null);
                        return result;
                    }); count++;
                }
            }
            log(Log.INFO, TAG, "Installed Fragment route/lifecycle diagnostic hooks: " + count);
        } catch (Throwable error) { log(Log.WARN, TAG, "Fragment route diagnostics partially unavailable.", error); }
    }

    private String signature(Method method) {
        StringBuilder out = new StringBuilder(method.getName()).append('('); Class<?>[] types = method.getParameterTypes();
        for (int i = 0; i < types.length; i++) { if (i > 0) out.append(','); out.append(types[i].getName()); }
        return out.append(')').toString();
    }

    private void logRouteEvent(Context context, String stage, android.content.Intent intent, Object fragment) {
        try {
            if (Boolean.TRUE.equals(diagnosticInProgress.get())) return;
            diagnosticInProgress.set(Boolean.TRUE);
            JSONObject event = new JSONObject(); event.put("stage", stage); event.put("timestamp", System.currentTimeMillis());
            event.put("thread", Thread.currentThread().getName()); event.put("process", android.os.Process.myPid()); event.put("uid", android.os.Process.myUid());
            event.put("context_class", context.getClass().getName());
            event.put("actual_activity", context instanceof android.app.Activity
                ? context.getClass().getName() : JSONObject.NULL);
            event.put("intent", describeDiagnosticIntent(intent));
            if (fragment != null) { Object args = invokeOptional(fragment, "getArguments"); event.put("fragment_class", fragment.getClass().getName()); event.put("fragment_arguments", describeDiagnosticBundle(args instanceof Bundle ? (Bundle) args : null)); }
            StringBuilder trace = new StringBuilder(); StackTraceElement[] frames = Thread.currentThread().getStackTrace();
            for (int i = 0; i < Math.min(frames.length, 28); i++) { if (i > 0) trace.append(" <- "); trace.append(frames[i].getClassName()).append('#').append(frames[i].getMethodName()).append(':').append(frames[i].getLineNumber()); }
            event.put("call_stack", trace.toString()); log(Log.INFO, TAG, "ROUTE_TRACE " + event.toString());
        } catch (Throwable error) { log(Log.WARN, TAG, "Could not write route trace for " + stage, error); }
        finally { diagnosticInProgress.remove(); }
    }
    private void logDestinationDiagnostic(Context context, String stage,
            String requestedDestination, Bundle arguments, Object fragment, Object routeIntent) {
        try {
            JSONObject record = new JSONObject();
            record.put("stage", stage);
            record.put("timestamp", System.currentTimeMillis());
            record.put("requested_destination", requestedDestination == null ? JSONObject.NULL : requestedDestination);
            record.put("target_package_from_arguments",
                resolvePackageFromBundle(arguments) == null ? JSONObject.NULL : resolvePackageFromBundle(arguments));
            record.put("argument_keys", bundleKeys(arguments));
            record.put("argument_snapshot", describeDiagnosticBundle(arguments));

            Object activity = fragment == null ? context : invokeOptional(fragment, "getActivity");
            if (activity instanceof android.app.Activity) {
                android.app.Activity host = (android.app.Activity) activity;
                record.put("host_activity", host.getClass().getName());
                android.content.Intent hostIntent = host.getIntent();
                record.put("host_intent", describeDiagnosticIntent(hostIntent));
            } else {
                record.put("host_activity", JSONObject.NULL);
            }

            if (fragment != null) {
                record.put("actual_fragment", fragment.getClass().getName());
                Object actualArgs = invokeOptional(fragment, "getArguments");
                record.put("actual_argument_keys",
                    bundleKeys(actualArgs instanceof Bundle ? (Bundle) actualArgs : null));
            } else {
                record.put("actual_fragment", JSONObject.NULL);
                record.put("actual_argument_keys", new JSONArray());
            }
            record.put("route_intent", describeDiagnosticIntent(
                routeIntent instanceof android.content.Intent
                    ? (android.content.Intent) routeIntent : null));
            log(Log.INFO, TAG, "DEST_DIAG " + record.toString());
        } catch (Throwable error) {
            log(Log.WARN, TAG, "Could not write destination diagnostic record.", error);
        }
    }

    private JSONObject describeDiagnosticBundle(Bundle bundle) {
        JSONObject values = new JSONObject();
        if (bundle == null) return values;
        try {
            for (String key : bundle.keySet()) {
                Object value = bundle.get(key);
                if (value == null) {
                    values.put(key, JSONObject.NULL);
                } else if (value instanceof String || value instanceof Number
                        || value instanceof Boolean) {
                    String rendered = String.valueOf(value);
                    values.put(key, rendered.length() > 256
                        ? rendered.substring(0, 256) : rendered);
                } else if (value instanceof android.content.Intent) {
                    values.put(key, describeDiagnosticIntent((android.content.Intent) value));
                } else if (value instanceof Bundle) {
                    values.put(key, describeDiagnosticBundle((Bundle) value));
                } else if (value instanceof android.net.Uri) {
                    values.put(key, value.toString());
                } else {
                    values.put(key, "<" + value.getClass().getName() + ">");
                }
            }
        } catch (Throwable error) {
            try { values.put("_inspection_error", error.getClass().getSimpleName()); }
            catch (Throwable ignored) { }
        }
        return values;
    }

    private JSONArray bundleKeys(Bundle bundle) {
        JSONArray keys = new JSONArray();
        if (bundle == null) return keys;
        try {
            java.util.ArrayList<String> sorted = new java.util.ArrayList<>(bundle.keySet());
            java.util.Collections.sort(sorted);
            for (String key : sorted) keys.put(key);
        } catch (Throwable ignored) { }
        return keys;
    }

    private JSONObject describeDiagnosticIntent(android.content.Intent intent) {
        JSONObject result = new JSONObject();
        try {
            if (intent == null) return result;
            result.put("component", intent.getComponent() == null ? JSONObject.NULL
                : intent.getComponent().flattenToString());
            result.put("action", intent.getAction() == null ? JSONObject.NULL : intent.getAction());
            result.put("package", intent.getPackage() == null ? JSONObject.NULL : intent.getPackage());
            result.put("data", intent.getData() == null ? JSONObject.NULL : intent.getData().toString());
            result.put("flags", intent.getFlags());
            result.put("flags_hex", "0x" + Integer.toHexString(intent.getFlags()));
            result.put("type", intent.getType() == null ? JSONObject.NULL : intent.getType());
            result.put("categories", intent.getCategories() == null ? new JSONArray() : new JSONArray(intent.getCategories()));
            result.put("extras_keys", bundleKeys(intent.getExtras()));
            result.put("extras_snapshot", describeDiagnosticBundle(intent.getExtras()));
            String fragment = intent.getStringExtra(":settings:show_fragment");
            result.put("settings_fragment", fragment == null ? JSONObject.NULL : fragment);
            Bundle fragmentArgs = intent.getBundleExtra(":settings:show_fragment_args");
            result.put("settings_fragment_argument_keys", bundleKeys(fragmentArgs));
            String packageName = resolvePackageFromIntent(intent);
            result.put("target_package", packageName == null ? JSONObject.NULL : packageName);
        } catch (Throwable error) {
            try { result.put("inspection_error", error.getClass().getSimpleName()); }
            catch (Throwable ignored) { }
        }
        return result;
    }

    /**
     * Android's AppInfoPreferenceControllerBase owns the real destination class for many
     * controller-backed rows. Learn that mapping from the controller itself, rather than
     * maintaining a hand-written list of Settings section names.
     */
    private void installAppInfoControllerDestinationCapture(ClassLoader loader) {
        try {
            Class<?> controllerClass = Class.forName(
                "com.android.settings.applications.appinfo.AppInfoPreferenceControllerBase",
                false, loader);
            Class<?> preferenceClass = Class.forName(
                "androidx.preference.Preference", false, loader);
            Method click = findMethod(controllerClass, "handlePreferenceTreeClick",
                new Class<?>[]{preferenceClass});
            hook(click).intercept(chain -> {
                try {
                    Object controller = chain.getThisObject();
                    Object preference = chain.getArg(0);
                    Object keyValue = invokeOptional(preference, "getKey");
                    Object destinationValue = readFieldOptional(controller, "mDetailFragmentClass");
                    Object contextValue = invokeOptional(preference, "getContext");
                    String packageName = activePackageName;
                    if (keyValue != null && destinationValue instanceof Class
                            && contextValue instanceof Context
                            && packageName != null && !packageName.isEmpty()) {
                        String optionKey = keyValue.toString();
                        String destination = ((Class<?>) destinationValue).getName();
                        Bundle extras = new Bundle();
                        extras.putString("package_name", packageName);
                        extras.putString("option_key", optionKey);
                        extras.putString("destination_type", "fragment");
                        extras.putString("destination", destination);
                        ((Context) contextValue).getContentResolver().call(
                            CAPTURE_URI, "record_destination_mapping", null, extras);
                        log(Log.INFO, TAG, "Learned controller destination mapping: "
                            + optionKey + " -> " + destination);
                    }
                } catch (Throwable error) {
                    log(Log.WARN, TAG, "Could not learn App Info controller destination.", error);
                }
                return chain.proceed();
            });
            log(Log.INFO, TAG, "Installed generic AppInfoPreferenceControllerBase destination mapping hook.");
        } catch (Throwable error) {
            log(Log.WARN, TAG, "App Info controller destination mapping hook unavailable.", error);
        }
    }

    /**
     * Settings does not always pass the target package as a top-level String extra.
     * SettingsActivity can wrap the originating Intent inside the fragment arguments
     * under "intent"; AppInfoBase then obtains the package from its package: URI.
     * Resolve both representations so alternate Settings entry points use the same
     * package-scoped granular policy as the App Info dashboard.
     */
    private String resolvePackageFromBundle(Object value) {
        if (!(value instanceof Bundle)) return null;
        Bundle bundle = (Bundle) value;
        for (String key : new String[]{"package", "package_name", "packageName",
                "arg_package_name", "packageNameKey",
                "android.intent.extra.PACKAGE_NAME"}) {
            try {
                String candidate = bundle.getString(key);
                if (candidate != null && !candidate.isEmpty()) return candidate;
            } catch (Throwable ignored) { }
        }

        for (String key : new String[]{"intent", "android.intent.extra.INTENT"}) {
            try {
                Object nested = bundle.getParcelable(key);
                String candidate = resolvePackageFromIntent(nested);
                if (candidate != null && !candidate.isEmpty()) return candidate;
            } catch (Throwable ignored) { }
        }
        return null;
    }

    private void recordDestinationMapping(Context context, String packageName,
            String optionKey, String destinationType, String destination, Object intentValue) {
        try {
            Bundle extras = new Bundle();
            extras.putString("package_name", packageName);
            extras.putString("option_key", optionKey);
            extras.putString("destination_type", destinationType);
            if (destination != null) extras.putString("destination", destination);
            if ("activity".equals(destinationType)
                    && intentValue instanceof android.content.Intent) {
                android.content.Intent intent = (android.content.Intent) intentValue;
                if (intent.getComponent() != null) {
                    extras.putString("destination_component",
                        intent.getComponent().flattenToString());
                }
                extras.putString("destination_action", intent.getAction());
                extras.putString("destination_package", intent.getPackage());
            }
            context.getContentResolver().call(
                CAPTURE_URI, "record_destination_mapping", null, extras);
        } catch (Throwable error) {
            log(Log.WARN, TAG, "Could not persist discovered destination mapping.", error);
        }
    }

    private boolean isDestinationLocked(Context context, String packageName,
            String destinationType, String destination) {
        try {
            Bundle extras = new Bundle();
            extras.putString("package_name", packageName);
            extras.putString("destination_type", destinationType);
            extras.putString("destination", destination);
            Bundle response = context.getContentResolver().call(
                CAPTURE_URI, "is_destination_locked", null, extras);
            return response != null && response.getBoolean("locked", false);
        } catch (Throwable error) {
            log(Log.WARN, TAG, "Destination policy lookup failed for " + packageName
                + "/" + destination, error);
            return false;
        }
    }

    /**
     * System-wide pre-dispatch guard. ActivityTaskManagerService receives the Intent before
     * it resolves and forwards the launch to ActivityStarter. This hook therefore also covers
     * explicit launches that do not originate inside the Settings process (including shell/ADB).
     */
    @Override
    public void onSystemServerStarting(XposedModuleInterface.SystemServerStartingParam param) {
        try {
            Class<?> serviceClass = Class.forName(
                "com.android.server.wm.ActivityTaskManagerService", false, param.getClassLoader());
            int installed = 0;
            for (Method candidate : serviceClass.getDeclaredMethods()) {
                if (!"startActivityAsUser".equals(candidate.getName())) continue;
                boolean hasIntent = false;
                for (Class<?> type : candidate.getParameterTypes()) {
                    if (android.content.Intent.class.isAssignableFrom(type)) {
                        hasIntent = true;
                        break;
                    }
                }
                if (!hasIntent) continue;

                hook(candidate).intercept(chain -> {
                    try {
                        Object intentValue = null;
                        for (int i = 0; i < candidate.getParameterTypes().length; i++) {
                            if (android.content.Intent.class.isAssignableFrom(
                                    candidate.getParameterTypes()[i])) {
                                intentValue = chain.getArg(i);
                                break;
                            }
                        }
                        Object contextValue = readFieldOptional(chain.getThisObject(), "mContext");
                        if (intentValue instanceof android.content.Intent
                                && contextValue instanceof Context) {
                            android.content.Intent intent = (android.content.Intent) intentValue;
                            logRouteEvent((Context) contextValue,
                                "system_server.ActivityTaskManager.startActivityAsUser",
                                intent, null);

                            // Some Settings destinations are Fragments encoded inside the
                            // launch Intent rather than separate Activity components.
                            String fragmentName = intent.getStringExtra(":settings:show_fragment");
                            Bundle fragmentArgs = intent.getBundleExtra(
                                ":settings:show_fragment_args");
                            String fragmentPackage = resolvePackageFromBundle(fragmentArgs);
                            if (fragmentName != null && fragmentPackage != null
                                    && isDestinationLocked((Context) contextValue, fragmentPackage,
                                        "fragment", fragmentName)) {
                                log(Log.INFO, TAG, "Blocked encoded Settings Fragment before "
                                    + "ActivityTaskManager dispatch: package=" + fragmentPackage
                                    + ", destination=" + fragmentName);
                                return -6;
                            }

                            String targetPackage = resolvePackageFromIntent(intent);
                            if (targetPackage == null && intent.getPackage() != null
                                    && !SETTINGS_PACKAGE.equals(intent.getPackage())) {
                                targetPackage = intent.getPackage();
                            }
                            if (targetPackage == null && intent.getComponent() != null
                                    && !SETTINGS_PACKAGE.equals(
                                        intent.getComponent().getPackageName())) {
                                targetPackage = intent.getComponent().getPackageName();
                            }

                            String destination = intent.getComponent() != null
                                ? intent.getComponent().getClassName() : intent.getAction();
                            if (targetPackage != null && destination != null
                                    && isActivityDestinationLocked((Context) contextValue,
                                        targetPackage, destination, intent)) {
                                log(Log.INFO, TAG, "Blocked Activity before ActivityTaskManager "
                                    + "dispatch: package=" + targetPackage
                                    + ", destination=" + destination);
                                return -6;
                            }
                        }
                    } catch (Throwable error) {
                        log(Log.WARN, TAG, "System-wide destination check failed; allowing "
                            + "normal ActivityTaskManager dispatch.", error);
                    }
                    return chain.proceed();
                });
                installed++;
            }
            log(Log.INFO, TAG, "Installed " + installed
                + " ActivityTaskManager pre-dispatch destination hooks in system_server.");
        } catch (Throwable error) {
            log(Log.ERROR, TAG, "Could not install system_server pre-dispatch destination guard.", error);
        }
    }

    private boolean isActivityDestinationLocked(Context context, String packageName,
            String destinationClass, Object intentValue) {
        try {
            Bundle extras = new Bundle();
            extras.putString("package_name", packageName);
            extras.putString("destination_type", "activity");
            extras.putString("destination", destinationClass);
            if (intentValue instanceof android.content.Intent) {
                android.content.Intent intent = (android.content.Intent) intentValue;
                extras.putString("destination_action", intent.getAction());
                extras.putString("destination_package", intent.getPackage());
            }
            Bundle response = context.getContentResolver().call(
                CAPTURE_URI, "is_destination_locked", null, extras);
            return response != null && response.getBoolean("locked", false);
        } catch (Throwable error) {
            log(Log.WARN, TAG, "Activity destination policy lookup failed for "
                + packageName + "/" + destinationClass, error);
            return false;
        }
    }

    private String resolvePackageFromIntent(Object value) {
        if (!(value instanceof android.content.Intent)) return null;
        android.content.Intent intent = (android.content.Intent) value;
        for (String key : new String[]{"package", "package_name", "packageName",
                "android.intent.extra.PACKAGE_NAME"}) {
            try {
                String candidate = intent.getStringExtra(key);
                if (candidate != null && !candidate.isEmpty()) return candidate;
            } catch (Throwable ignored) { }
        }

        // APPLICATION_DETAILS_SETTINGS and related Settings entry points commonly
        // identify their subject only through data=package:<package.name>.
        try {
            android.net.Uri data = intent.getData();
            if (data != null && "package".equals(data.getScheme())) {
                String candidate = data.getSchemeSpecificPart();
                if (candidate != null && !candidate.isEmpty()) return candidate;
            }
        } catch (Throwable ignored) { }

        Bundle extras = intent.getExtras();
        return resolvePackageFromBundle(extras);
    }

    private static Object readFieldOptional(Object target, String name) {
        if (target == null) return null;
        try {
            java.lang.reflect.Field field = findField(target.getClass(), name);
            field.setAccessible(true);
            return field.get(target);
        } catch (Throwable ignored) { return null; }
    }

    private void captureFragment(Object fragment) throws Exception {
        Context context = (Context) invoke(fragment, "getContext");
        String packageName = resolvePackageName(fragment);
        activePackageName = packageName;
        log(Log.INFO, TAG, "Capture candidate: targetPackage=" + packageName
            + ", fragment=" + fragment.getClass().getName());
        if (context == null || packageName == null || packageName.isEmpty()) {
            log(Log.WARN, TAG, "Capture aborted: missing Settings context or target package.");
            return;
        }
        if (!consumeCaptureRequest(context, packageName)) {
            log(Log.DEBUG, TAG, "No pending internal App Info capture request for " + packageName);
            return;
        }

        hideTransientSettingsWindow(fragment);
        log(Log.INFO, TAG, "Internal App Info capture accepted; Settings window hidden while its adapter remains active.");
        scheduleStableAdapterCapture(fragment, context, packageName);
    }

    /**
     * AppInfoDashboardFragment.refreshUi() can update preferences after onResume.
     * PreferenceGroupAdapter coalesces hierarchy changes onto the main-thread Handler,
     * so capture only after the actual displayed adapter has stopped changing.
     */
    private void scheduleStableAdapterCapture(Object fragment, Context context, String packageName) {
        final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
        final String[] previousSnapshot = new String[]{null};
        final int[] stableSamples = new int[]{0};
        final int[] attempts = new int[]{0};
        final Runnable[] poll = new Runnable[1];

        poll[0] = () -> {
            attempts[0]++;
            try {
                Object listView = invokeOptional(fragment, "getListView");
                Object adapter = listView == null ? null : invokeOptional(listView, "getAdapter");
                if (adapter == null) {
                    log(Log.DEBUG, TAG, "Waiting for App Info adapter; attempt=" + attempts[0]);
                } else {
                    String snapshot = buildAdapterSnapshot(adapter);
                    if (snapshot.equals(previousSnapshot[0])) {
                        stableSamples[0]++;
                    } else {
                        previousSnapshot[0] = snapshot;
                        stableSamples[0] = 0;
                    }
                    int count = ((Number) invoke(adapter, "getItemCount")).intValue();
                    log(Log.DEBUG, TAG, "App Info adapter sample: count=" + count
                        + ", stableSamples=" + stableSamples[0] + ", attempt=" + attempts[0]);

                    // Three identical samples (initial + two repeats) avoid reading the
                    // stale/partially refreshed list immediately after Fragment.onResume.
                    if (stableSamples[0] >= 2) {
                        captureStableAdapter(fragment, context, packageName, adapter, snapshot);
                        return;
                    }
                }
            } catch (Throwable error) {
                log(Log.WARN, TAG, "Adapter stabilization sample failed.", error);
            }

            if (attempts[0] >= 14) {
                log(Log.WARN, TAG, "Adapter did not stabilize within 3.5 seconds; capturing latest available list.");
                Object listView = invokeOptional(fragment, "getListView");
                Object adapter = listView == null ? null : invokeOptional(listView, "getAdapter");
                if (adapter != null) {
                    try {
                        captureStableAdapter(fragment, context, packageName, adapter,
                            buildAdapterSnapshot(adapter));
                    } catch (Throwable error) {
                        log(Log.ERROR, TAG, "Final App Info adapter capture failed.", error);
                    }
                } else {
                    JSONArray empty = new JSONArray();
                    sendInventory(context, packageName, empty, "app_preferences");
                    finishSettingsActivity(fragment);
                }
                return;
            }
            handler.postDelayed(poll[0], 250L);
        };
        handler.postDelayed(poll[0], 300L);
    }

    private String buildAdapterSnapshot(Object adapter) throws Exception {
        int count = ((Number) invoke(adapter, "getItemCount")).intValue();
        StringBuilder snapshot = new StringBuilder().append(count);
        Method getItem = findMethod(adapter.getClass(), "getItem", new Class<?>[]{int.class});
        getItem.setAccessible(true);
        for (int position = 0; position < count; position++) {
            Object item = getItem.invoke(adapter, position);
            snapshot.append('|');
            if (item == null) {
                snapshot.append("null");
                continue;
            }
            Object key = invokeOptional(item, "getKey");
            Object title = invokeOptional(item, "getTitle");
            snapshot.append(item.getClass().getName()).append(':')
                .append(key == null ? "" : key.toString()).append(':')
                .append(title == null ? "" : title.toString());
        }
        return snapshot.toString();
    }

    private void captureStableAdapter(Object fragment, Context context, String packageName,
            Object adapter, String snapshot) {
        try {
            JSONArray options = new JSONArray();
            collectRenderedPreferenceAdapter(adapter, options);
            log(Log.INFO, TAG, "Stable App Info adapter captured: target=" + packageName
                + ", adapterSnapshot=" + snapshot + ", actionableRows=" + options.length()
                + ", rawAdapterCount=" + ((Number) invoke(adapter, "getItemCount")).intValue());
            sendInventory(context, packageName, options, "app_preferences");
            finishSettingsActivity(fragment);
        } catch (Throwable error) {
            log(Log.ERROR, TAG, "Could not capture stable App Info adapter.", error);
        }
    }

    /**
     * Makes the transient Settings Activity transparent without destroying its view
     * hierarchy. The fragment and PreferenceGroupAdapter continue loading normally,
     * so the capture can inspect the same rows while the user stays on Seráfico.
     */
    /**
     * Snapshot controller-owned Fragment destinations while the full App Info controller
     * registry is available. This maps destinations even when the user never taps the row.
     */
    private void captureControllerDestinationMappings(Object fragment, Context context,
            String packageName) {
        try {
            Object registry = readFieldOptional(fragment, "mPreferenceControllers");
            int mapped = captureControllerDestinationEntries(registry, context, packageName);
            log(Log.INFO, TAG, "Captured controller destination mappings: package="
                + packageName + ", mapped=" + mapped + ", registryType="
                + (registry == null ? "null" : registry.getClass().getName()));
        } catch (Throwable error) {
            log(Log.WARN, TAG, "Could not snapshot App Info controller destination mappings.", error);
        }
    }

    private void hideTransientSettingsWindow(Object fragment) {
        try {
            Object activityObject = invokeOptional(fragment, "getActivity");
            if (!(activityObject instanceof android.app.Activity)) return;
            android.app.Activity activity = (android.app.Activity) activityObject;
            activity.runOnUiThread(() -> {
                try {
                    android.view.Window window = activity.getWindow();
                    if (window == null) return;
                    WindowManager.LayoutParams attributes = window.getAttributes();
                    attributes.alpha = 0f;
                    attributes.dimAmount = 0f;
                    window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                    window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
                    window.setAttributes(attributes);
                    View decor = window.getDecorView();
                    if (decor != null) decor.setAlpha(0f);
                    log(Log.INFO, TAG, "Transient Settings window made fully transparent for capture.");
                } catch (Throwable error) {
                    log(Log.WARN, TAG, "Could not hide transient Settings window; capture will continue visibly.", error);
                }
            });
        } catch (Throwable error) {
            log(Log.WARN, TAG, "Could not schedule Settings window hiding; capture will continue.", error);
        }
    }

    private void finishSettingsActivity(Object fragment) {
        try {
            Object activity = invokeOptional(fragment, "getActivity");
            if (activity instanceof android.app.Activity) {
                ((android.app.Activity) activity).runOnUiThread(() -> {
                    log(Log.INFO, TAG, "Finishing transient Settings activity after internal capture.");
                    ((android.app.Activity) activity).finish();
                });
            }
        } catch (Throwable error) {
            log(Log.WARN, TAG, "Could not automatically close transient Settings activity.", error);
        }
    }

    private boolean isOptionLocked(Context context, String packageName, String optionId) {
        try {
            Bundle extras = new Bundle();
            extras.putString("package_name", packageName);
            extras.putString("option_id", optionId);
            Bundle response = context.getContentResolver().call(
                CAPTURE_URI, "is_option_locked", null, extras);
            return response != null && response.getBoolean("locked", false);
        } catch (Throwable error) {
            log(Log.WARN, TAG, "Could not read option lock for " + packageName
                + "/" + optionId, error);
            return false;
        }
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
     * Android 12 DashboardFragment stores mPreferenceControllers as a List, not a Map.
     * Accept both collection shapes because OEM Settings builds can wrap controller groups
     * differently. Nested collections are traversed; actual controller instances are
     * inspected for AppInfoPreferenceControllerBase's key and destination class.
     */
    private int captureControllerDestinationEntries(Object value, Context context,
            String packageName) {
        if (value == null) return 0;
        int mapped = 0;
        if (value instanceof java.util.Map) {
            for (Object nested : ((java.util.Map<?, ?>) value).values()) {
                mapped += captureControllerDestinationEntries(nested, context, packageName);
            }
            return mapped;
        }
        if (value instanceof Iterable) {
            for (Object nested : (Iterable<?>) value) {
                mapped += captureControllerDestinationEntries(nested, context, packageName);
            }
            return mapped;
        }
        if (value.getClass().isArray()) {
            int length = java.lang.reflect.Array.getLength(value);
            for (int i = 0; i < length; i++) {
                mapped += captureControllerDestinationEntries(
                    java.lang.reflect.Array.get(value, i), context, packageName);
            }
            return mapped;
        }

        Object keyValue = readFieldOptional(value, "mPreferenceKey");
        Object destinationValue = readFieldOptional(value, "mDetailFragmentClass");
        if (!(keyValue instanceof String) || !(destinationValue instanceof Class)) return 0;
        String optionKey = (String) keyValue;
        String destination = ((Class<?>) destinationValue).getName();
        if (optionKey.isEmpty() || destination.isEmpty()) return 0;

        try {
            Bundle extras = new Bundle();
            extras.putString("package_name", packageName);
            extras.putString("option_key", optionKey);
            extras.putString("destination_type", "fragment");
            extras.putString("destination", destination);
            Bundle response = context.getContentResolver().call(
                CAPTURE_URI, "record_destination_mapping", null, extras);
            if (response != null && response.getBoolean("stored", false)) {
                log(Log.DEBUG, TAG, "Mapped App Info controller: "
                    + optionKey + " -> " + destination);
                return 1;
            }
        } catch (Throwable error) {
            log(Log.WARN, TAG, "Could not persist controller destination "
                + optionKey + " -> " + destination, error);
        }
        return 0;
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
                entry.put("structure", buildPreferenceStructure(preference, position).toString(2));
                output.put(entry);
            }
        } catch (Throwable error) {
            log(Log.ERROR, TAG, "Could not enumerate rendered App Info adapter rows.", error);
        }
    }

    private void applyActionLocks(View view, Context context, String packageName) {
        if (view instanceof Button) {
            Button button = (Button) view;
            CharSequence labelValue = button.getText();
            String label = labelValue == null ? "" : labelValue.toString().trim();
            String normalized = normalize(label);
            String actionId = null;
            if ("open".equals(normalized)) actionId = "open";
            else if (normalized.startsWith("uninstall")) actionId = "uninstall";
            else if ("force stop".equals(normalized) || "force_stop".equals(normalized)) actionId = "force_stop";
            else if ("disable".equals(normalized)) actionId = "disable";
            else if ("enable".equals(normalized)) actionId = "enable";

            if (actionId != null && isOptionLocked(context, packageName, "action:" + actionId)) {
                button.setEnabled(false);
                button.setClickable(false);
                button.setFocusable(false);
                button.setAlpha(0.42f);
                log(Log.INFO, TAG, "Applied disabled visual lock to App Action: package="
                    + packageName + ", action=" + actionId);
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                applyActionLocks(group.getChildAt(i), context, packageName);
            }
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
                        entry.put("structure", buildViewStructure(view).toString(2));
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

    private JSONObject buildPreferenceStructure(Object preference, int position) throws Exception {
        JSONObject node = new JSONObject();
        node.put("node", "Preference");
        node.put("class", preference.getClass().getName());
        node.put("adapterPosition", position);
        putOptional(node, "key", invokeOptional(preference, "getKey"));
        putOptional(node, "title", invokeOptional(preference, "getTitle"));
        putOptional(node, "summary", invokeOptional(preference, "getSummary"));
        putOptional(node, "enabled", invokeOptional(preference, "isEnabled"));
        putOptional(node, "selectable", invokeOptional(preference, "isSelectable"));
        putOptional(node, "visible", invokeOptional(preference, "isVisible"));
        putOptional(node, "order", invokeOptional(preference, "getOrder"));
        putOptional(node, "layoutResource", invokeOptional(preference, "getLayoutResource"));
        putOptional(node, "widgetLayoutResource", invokeOptional(preference, "getWidgetLayoutResource"));
        putOptional(node, "persistent", invokeOptional(preference, "isPersistent"));
        putOptional(node, "dependency", invokeOptional(preference, "getDependency"));
        putOptional(node, "fragment", invokeOptional(preference, "getFragment"));
        Object intentValue = invokeOptional(preference, "getIntent");
        if (intentValue instanceof android.content.Intent) {
            android.content.Intent intent = (android.content.Intent) intentValue;
            if (intent.getComponent() != null) {
                node.put("intentComponent", intent.getComponent().flattenToString());
            }
            if (intent.getAction() != null) node.put("intentAction", intent.getAction());
            if (intent.getPackage() != null) node.put("intentPackage", intent.getPackage());
        }
        return node;
    }

    private JSONObject buildViewStructure(View view) throws Exception {
        JSONObject node = new JSONObject();
        node.put("node", view instanceof Button ? "Button" : "View");
        node.put("class", view.getClass().getName());
        node.put("id", view.getId());
        node.put("enabled", view.isEnabled());
        node.put("clickable", view.isClickable());
        node.put("focusable", view.isFocusable());
        node.put("visibility", view.getVisibility());
        node.put("alpha", view.getAlpha());
        node.put("contentDescription", String.valueOf(view.getContentDescription()));
        if (view instanceof TextView) node.put("text", ((TextView) view).getText().toString());
        ViewGroup.LayoutParams params = view.getLayoutParams();
        if (params != null) {
            JSONObject layout = new JSONObject();
            layout.put("class", params.getClass().getName());
            layout.put("width", params.width);
            layout.put("height", params.height);
            node.put("layoutParams", layout);
        }
        android.view.ViewParent parent = view.getParent();
        if (parent instanceof View) node.put("parentClass", parent.getClass().getName());
        return node;
    }

    private void putOptional(JSONObject target, String key, Object value) throws Exception {
        if (value == null) return;
        if (value instanceof Number || value instanceof Boolean) target.put(key, value);
        else if (value instanceof CharSequence || value instanceof Enum) target.put(key, value.toString());
        else target.put(key, value.getClass().getName());
    }

    private boolean sendInventory(Context context, String packageName, JSONArray options, String scope) {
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
                boolean stored = response.getBoolean("stored", false);
                log(Log.INFO, TAG, "Provider response for " + packageName
                    + ": stored=" + stored
                    + ", option_count=" + response.getInt("option_count", -1)
                    + ", response=" + response);
                return stored;
            }
        } catch (Throwable error) {
            log(Log.ERROR, TAG, "Could not deliver captured options for " + packageName, error);
        }
        return false;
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
