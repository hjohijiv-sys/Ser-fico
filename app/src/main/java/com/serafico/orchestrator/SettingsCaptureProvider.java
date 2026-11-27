package com.serafico.orchestrator;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

public final class SettingsCaptureProvider extends ContentProvider {
    private static final String TAG = "SeraficoSettingsCapture";
    private static final String SETTINGS_PACKAGE = "com.android.settings";
    private static final String PREFS_NAME = "settings_capture_inventory";

    @Override public boolean onCreate() { return true; }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if (getContext() == null) return Bundle.EMPTY;

        if ("request_capture".equals(method)) {
            if (Binder.getCallingUid() != android.os.Process.myUid() || extras == null) {
                Log.w(TAG, "Rejected manual capture request.");
                return Bundle.EMPTY;
            }
            String requestedPackage = extras.getString("package_name", "");
            if (!isValidPackageName(requestedPackage)) return Bundle.EMPTY;
            getContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putString("pending_capture_package", requestedPackage).apply();
            Bundle response = new Bundle();
            response.putBoolean("requested", true);
            return response;
        }

        if ("consume_capture_request".equals(method)) {
            if (!isSettingsCaller()) {
                Log.w(TAG, "Rejected capture request check from non-Settings caller.");
                return Bundle.EMPTY;
            }
            String requestedPackage = arg == null ? "" : arg;
            if (!isValidPackageName(requestedPackage)) return Bundle.EMPTY;
            SharedPreferences prefs = getContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            String pending = prefs.getString("pending_capture_package", null);
            boolean matches = requestedPackage.equals(pending);
            if (matches) prefs.edit().remove("pending_capture_package").apply();
            Bundle response = new Bundle();
            response.putBoolean("capture_requested", matches);
            return response;
        }

        if ("read_inventory".equals(method)) {
            if (Binder.getCallingUid() != android.os.Process.myUid()) {
                Log.w(TAG, "Rejected inventory read from uid " + Binder.getCallingUid());
                return Bundle.EMPTY;
            }
            String requestedPackage = arg == null ? "" : arg;
            if (!isValidPackageName(requestedPackage)) return Bundle.EMPTY;
            String stored = getContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString("inventory:" + requestedPackage, null);
            if (stored == null) return Bundle.EMPTY;
            Bundle result = new Bundle();
            result.putString("inventory_json", stored);
            return result;
        }

        if ("record_destination_mapping".equals(method)) {
            if (!isSettingsCaller() || extras == null) {
                Log.w(TAG, "Rejected destination mapping write from uid " + Binder.getCallingUid());
                return Bundle.EMPTY;
            }
            String packageName = extras.getString("package_name", "");
            String optionKey = extras.getString("option_key", "");
            String destinationType = extras.getString("destination_type", "");
            String destination = extras.getString("destination", "");
            String destinationComponent = extras.getString("destination_component", "");
            String destinationAction = extras.getString("destination_action", "");
            String destinationPackage = extras.getString("destination_package", "");
            boolean validDestination = "fragment".equals(destinationType)
                ? !destination.isEmpty()
                : ("activity".equals(destinationType)
                    && (!destinationComponent.isEmpty() || !destinationAction.isEmpty()));
            if (!isValidPackageName(packageName) || optionKey.isEmpty()
                    || optionKey.length() > 512 || !validDestination
                    || destination.length() > 1024 || destinationComponent.length() > 1024
                    || destinationAction.length() > 512 || destinationPackage.length() > 512) {
                return Bundle.EMPTY;
            }
            Log.i(TAG, "DEST_MAP_WRITE callerUid=" + Binder.getCallingUid()
                + ", package=" + packageName + ", optionKey=" + optionKey
                + ", type=" + destinationType + ", destination=" + destination
                + ", component=" + destinationComponent + ", action=" + destinationAction
                + ", destinationPackage=" + destinationPackage);
            SharedPreferences inventoryPrefs = getContext().getSharedPreferences(
                PREFS_NAME, Context.MODE_PRIVATE);
            String inventoryKey = "inventory:" + packageName;
            String stored = inventoryPrefs.getString(inventoryKey, null);
            if (stored == null) return Bundle.EMPTY;
            try {
                JSONObject inventory = new JSONObject(stored);
                JSONArray options = inventory.optJSONArray("options");
                boolean updated = false;
                if (options != null) {
                    for (int i = 0; i < options.length(); i++) {
                        JSONObject option = options.optJSONObject(i);
                        if (option == null || !optionKey.equals(option.optString("key", ""))) continue;
                        JSONObject structure = new JSONObject(option.optString("structure", "{}"));
                        if ("fragment".equals(destinationType)) {
                            String previousDestination = structure.optString("fragment", "");
                            if (!previousDestination.isEmpty()
                                    && !previousDestination.equals(destination)) {
                                structure.put("fragmentMappingAmbiguous", true);
                                JSONArray candidates = structure.optJSONArray("fragmentCandidates");
                                if (candidates == null) {
                                    candidates = new JSONArray();
                                    candidates.put(previousDestination);
                                }
                                boolean candidateExists = false;
                                for (int candidateIndex = 0;
                                        candidateIndex < candidates.length(); candidateIndex++) {
                                    if (destination.equals(candidates.optString(candidateIndex))) {
                                        candidateExists = true;
                                        break;
                                    }
                                }
                                if (!candidateExists) candidates.put(destination);
                                structure.put("fragmentCandidates", candidates);
                                Log.w(TAG, "Rejected conflicting fragment mapping: package="
                                    + packageName + ", optionKey=" + optionKey
                                    + ", candidates=" + candidates);
                            } else if (!structure.optBoolean("fragmentMappingAmbiguous", false)) {
                                structure.put("fragment", destination);
                            }
                        } else {
                            if (!destinationComponent.isEmpty()) {
                                structure.put("intentComponent", destinationComponent);
                            }
                            if (!destinationAction.isEmpty()) {
                                structure.put("intentAction", destinationAction);
                            }
                            if (!destinationPackage.isEmpty()) {
                                structure.put("intentPackage", destinationPackage);
                            }
                        }
                        option.put("structure", structure.toString(2));
                        updated = true;
                    }
                }
                Log.i(TAG, "DEST_MAP_RESULT package=" + packageName
                    + ", optionKey=" + optionKey + ", matchingInventoryRows="
                    + (updated ? "at_least_one" : "none"));
                if (updated) {
                    inventory.put("destinationMappingUpdatedAt", System.currentTimeMillis());
                    inventoryPrefs.edit().putString(inventoryKey, inventory.toString()).apply();
                }
                Bundle result = new Bundle();
                result.putBoolean("stored", updated);
                return result;
            } catch (Exception error) {
                Log.w(TAG, "Could not store destination mapping for " + packageName
                    + "/" + optionKey, error);
                return Bundle.EMPTY;
            }
        }

        if ("is_destination_locked".equals(method)) {
            if (!isPolicyCaller() || extras == null) {
                Log.w(TAG, "Rejected destination-lock query from uid " + Binder.getCallingUid());
                return Bundle.EMPTY;
            }
            String packageName = extras.getString("package_name", "");
            String destinationType = extras.getString("destination_type", "");
            String destination = extras.getString("destination", "");
            String destinationAction = extras.getString("destination_action", "");
            String destinationPackage = extras.getString("destination_package", "");
            if (!isValidPackageName(packageName) || destination.isEmpty()
                    || destination.length() > 1024
                    || !("activity".equals(destinationType) || "fragment".equals(destinationType))) {
                return Bundle.EMPTY;
            }
            int policyUid = Binder.getCallingUid();
            String[] policyPackages = getContext().getPackageManager().getPackagesForUid(policyUid);
            Log.i(TAG, "DEST_POLICY_QUERY callerUid=" + policyUid
                + ", callerPackages=" + java.util.Arrays.toString(policyPackages)
                + ", target=" + packageName + ", type=" + destinationType
                + ", destination=" + destination + ", action=" + destinationAction
                + ", destinationPackage=" + destinationPackage);
            SharedPreferences toggles = getContext().getSharedPreferences(
                "blockp_app_toggles", Context.MODE_PRIVATE);
            boolean appSelected = toggles.getBoolean(packageName, false);
            boolean locked = false;
            if (appSelected) {
                String inventoryJson = getContext().getSharedPreferences(
                    PREFS_NAME, Context.MODE_PRIVATE)
                    .getString("inventory:" + packageName, null);
                if (inventoryJson != null) {
                    try {
                        JSONArray options = new JSONObject(inventoryJson).optJSONArray("options");
                        if (options != null) {
                            SharedPreferences granular = getContext().getSharedPreferences(
                                "contp_granular_" + packageName, Context.MODE_PRIVATE);
                            for (int i = 0; i < options.length() && !locked; i++) {
                                JSONObject option = options.optJSONObject(i);
                                if (option == null) continue;
                                String key = option.optString("key", "");
                                if (key.isEmpty()) continue;
                                String structureText = option.optString("structure", "");
                                if (structureText.isEmpty()) continue;
                                JSONObject structure = new JSONObject(structureText);
                                String mappedDestination;
                                boolean actionMatches = false;
                                if ("fragment".equals(destinationType)) {
                                    if (structure.optBoolean("fragmentMappingAmbiguous", false)) {
                                        Log.w(TAG, "Skipping ambiguous fragment destination policy: "
                                            + "package=" + packageName + ", optionKey=" + key
                                            + ", candidates="
                                            + structure.optJSONArray("fragmentCandidates"));
                                        continue;
                                    }
                                    mappedDestination = structure.optString("fragment", "");
                                } else {
                                    mappedDestination = structure.optString("intentComponent", "");
                                    String mappedAction = structure.optString("intentAction", "");
                                    String mappedPackage = structure.optString("intentPackage", "");
                                    actionMatches = !destinationAction.isEmpty()
                                        && destinationAction.equals(mappedAction)
                                        && (mappedPackage.isEmpty()
                                            || mappedPackage.equals(destinationPackage));
                                    if (mappedDestination.contains("/")) {
                                        String ownerPackage = mappedDestination.substring(
                                            0, mappedDestination.indexOf('/'));
                                        mappedDestination = mappedDestination.substring(
                                            mappedDestination.indexOf('/') + 1);
                                        if (mappedDestination.startsWith(".")) {
                                            mappedDestination = ownerPackage + mappedDestination;
                                        }
                                    }
                                }
                                boolean matches = "activity".equals(destinationType)
                                    ? (destination.equals(mappedDestination) || actionMatches)
                                    : destination.equals(mappedDestination);
                                boolean granularLocked = granular.getBoolean("preference:" + key, false);
                                if (matches || granularLocked) {
                                    Log.i(TAG, "DEST_POLICY_CANDIDATE target=" + packageName
                                        + ", optionKey=" + key + ", mappedDestination="
                                        + mappedDestination + ", matches=" + matches
                                        + ", granularLocked=" + granularLocked
                                        + ", actionMatches=" + actionMatches);
                                }
                                if (matches && granularLocked) locked = true;
                            }
                        }
                    } catch (Exception error) {
                        Log.w(TAG, "Could not inspect captured destination metadata for "
                            + packageName, error);
                    }
                }
            }
            Log.i(TAG, "DEST_POLICY_RESULT target=" + packageName
                + ", type=" + destinationType + ", destination=" + destination
                + ", locked=" + locked + ", masterEnabled=" + appSelected);
            Bundle result = new Bundle();
            result.putBoolean("locked", locked);
            return result;
        }

        if ("is_option_locked".equals(method)) {
            if (!isSettingsCaller() || extras == null) {
                Log.w(TAG, "Rejected option-lock query from non-Settings caller.");
                return Bundle.EMPTY;
            }
            String packageName = extras.getString("package_name", "");
            String optionId = extras.getString("option_id", "");
            if (!isValidPackageName(packageName) || optionId.isEmpty()
                    || optionId.length() > 512) return Bundle.EMPTY;
            boolean appSelected = getContext().getSharedPreferences(
                "blockp_app_toggles", Context.MODE_PRIVATE).getBoolean(packageName, false);
            String granularKey = optionId.startsWith("action:")
                ? optionId : "preference:" + optionId;
            boolean locked = appSelected && getContext().getSharedPreferences(
                "contp_granular_" + packageName, Context.MODE_PRIVATE)
                .getBoolean(granularKey, false);
            Bundle result = new Bundle();
            result.putBoolean("locked", locked);
            return result;
        }

        if (!"record_inventory".equals(method) || extras == null) {
            Log.w(TAG, "Ignored provider call: method=" + method + ", extrasPresent=" + (extras != null));
            return Bundle.EMPTY;
        }
        int callerUid = Binder.getCallingUid();
        String[] callerPackages = getContext().getPackageManager().getPackagesForUid(callerUid);
        Log.i(TAG, "Inventory write request: callerUid=" + callerUid
            + ", callerPackages=" + java.util.Arrays.toString(callerPackages));
        if (!isSettingsCaller()) {
            Log.w(TAG, "Rejected inventory write from uid " + callerUid);
            return Bundle.EMPTY;
        }

        String packageName = extras.getString("package_name", "");
        String incoming = extras.getString("options_json", "[]");
        if (!isValidPackageName(packageName)) {
            Log.e(TAG, "Rejected inventory: invalid target package '" + packageName + "'");
            return Bundle.EMPTY;
        }

        try {
            JSONArray additionsForLog = new JSONArray(incoming);
            Log.i(TAG, "Accepted inventory from Settings: target=" + packageName
                + ", incomingCount=" + additionsForLog.length()
                + ", payload=" + additionsForLog);
            SharedPreferences preferences = getContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            String key = "inventory:" + packageName;
            String scope = extras.getString("inventory_scope", "all");
            JSONArray additions = new JSONArray(incoming);
            JSONObject inventory = new JSONObject();
            inventory.put("packageName", packageName);
            JSONArray merged = new JSONArray();
            String previous = preferences.getString(key, null);
            if (previous != null && ("app_actions".equals(scope)
                    || "app_preferences".equals(scope))) {
                JSONArray oldOptions = new JSONObject(previous).optJSONArray("options");
                if (oldOptions != null) {
                    String preserve = "app_actions".equals(scope)
                        ? "app_preference" : "app_action";
                    for (int i = 0; i < oldOptions.length(); i++) {
                        JSONObject old = oldOptions.optJSONObject(i);
                        if (old != null && preserve.equals(old.optString("category"))) merged.put(old);
                    }
                }
            }
            for (int i = 0; i < additions.length(); i++) {
                JSONObject item = additions.optJSONObject(i);
                if (item != null) merged.put(item);
            }
            inventory.put("options", merged);
            inventory.put("capturedAt", System.currentTimeMillis());
            preferences.edit().putString(key, inventory.toString()).apply();
            Log.i(TAG, "Updated Settings inventory: target=" + packageName
                + ", scope=" + scope + ", optionCount=" + merged.length());

            Bundle result = new Bundle();
            result.putBoolean("stored", true);
            result.putInt("option_count", merged.length());
            return result;
        } catch (Exception error) {
            Log.e(TAG, "Could not store Settings inventory for " + packageName, error);
            return Bundle.EMPTY;
        }
    }

    private boolean isPolicyCaller() {
        return Binder.getCallingUid() == android.os.Process.SYSTEM_UID || isSettingsCaller();
    }

    private boolean isSettingsCaller() {
        PackageManager pm = getContext().getPackageManager();
        String[] packages = pm.getPackagesForUid(Binder.getCallingUid());
        if (packages == null) {
            Log.w(TAG, "Could not resolve packages for caller uid " + Binder.getCallingUid());
            return false;
        }
        for (String packageName : packages) {
            if (SETTINGS_PACKAGE.equals(packageName)) return true;
        }
        return false;
    }

    private boolean isValidPackageName(String packageName) {
        return packageName != null && packageName.matches("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+");
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) { return null; }
    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String selection, String[] selectionArgs) { return 0; }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) { return 0; }
}
