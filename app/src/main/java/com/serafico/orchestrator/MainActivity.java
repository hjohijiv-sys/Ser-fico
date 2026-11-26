package com.serafico.orchestrator;

import android.content.Intent;
import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.pm.PackageManager;
import android.content.pm.ApplicationInfo;
import android.text.TextWatcher;
import android.text.Editable;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.animation.ValueAnimator;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.KeyEvent;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.widget.Toast;
import android.os.Bundle;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Choreographer;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.JavascriptInterface;
import org.json.JSONArray;
import org.json.JSONObject;
import android.widget.TextView;
import android.widget.Button;
import android.widget.EditText;
import android.text.InputType;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.FrameLayout;
import android.view.Gravity;
import android.util.TypedValue;
import android.graphics.Typeface;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.List;
import java.util.HashSet;
import java.util.Set;
import java.util.IdentityHashMap;
import java.util.Map;
import java.lang.ref.WeakReference;

public class MainActivity extends AppCompatActivity implements ScriptAdapter.Listener, NavDockController.Listener {
    private static WeakReference<MainActivity> activeInstance = new WeakReference<>(null);
    private ScriptRepository repository;
    private final List<Script> scripts = new ArrayList<>();
    private ScriptAdapter adapter;
    private TextView textSubtitle;
    private View layoutEmpty;
    private View timeoutSection, configuredTimeoutsSection;
    private LinearLayout availableScriptsContainer, configuredTimeoutsContainer;
    private RecyclerView recyclerScripts;
    private View logsContentScroll, blockpContentScroll, blockpAppsContent, blockpBappsContent;
    private TextView blockpAppsTab, blockpBappsTab;
    private int blockpSection = 0;
    private EditText blockpSearchInput;
    private LinearLayout blockpRecentContainer;
    private RecyclerView blockpAppsRecycler;
    private WebView bappsRootCardWebView;
    private boolean bappsRootCardPageReady;
    private BlockpAppAdapter blockpAppAdapter;
    private TextView blockpSelectionCount;
    private final List<BlockpAppAdapter.AppEntry> installedBlockpApps = new ArrayList<>();
    private final Map<View, MiniCardSpring> miniCardSprings = new IdentityHashMap<>();
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private SpatialDominoAnimator spatialAnimator;
    private WebView rootCardWebView;
    private RootChecker rootChecker;
    private boolean rootCardPageReady;
    private boolean rootCardSequencePending;
    private ScriptDeathMonitor deathMonitor;
    private boolean firstResume = true;
    private boolean initialSpatialLayoutHandled;
    private boolean spatialNavigationPending;
    private boolean useSpatialMiniCardEntrance = true;
    private boolean returnEntrancePending;
    private static final String DEAD_NOTIFICATION_CHANNEL = "script_dead";
    private static final int NOTIFICATION_PERMISSION_REQUEST = 7401;
    private LinearLayout appInfoOptionsContainer;
    private List<View> appInfoProtectedViews;
    private android.content.SharedPreferences appInfoGranularPreferences;
    private String pendingAppInfoCapturePackage;
    private boolean appInfoRootAvailable;

    private final ActivityResultLauncher<Intent> appInfoCaptureLauncher =
        registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            if (pendingAppInfoCapturePackage == null) return;
            refreshAppInfoCaptureSection();
            pendingAppInfoCapturePackage = null;
        });

    private final ActivityResultLauncher<Intent> addLogLauncher =
        registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            if (result.getResultCode() != RESULT_OK || result.getData() == null) return;
            Intent data = result.getData();
            String name = data.getStringExtra(AddScriptActivity.EXTRA_RESULT_NAME);
            String uri = data.getStringExtra(AddScriptActivity.EXTRA_RESULT_LOG_URI);
            String format = data.getStringExtra(AddScriptActivity.EXTRA_RESULT_FORMAT);
            if (name == null || uri == null) return;
            String editId = data.getStringExtra(AddScriptActivity.EXTRA_EDIT_ID);
            if (editId != null) {
                for (int i = 0; i < scripts.size(); i++) {
                    if (editId.equals(scripts.get(i).id)) {
                        Script updated = new Script(editId, name, uri, format, scripts.get(i).inactivityTimeoutMinutes);
                        scripts.set(i, updated);
                        repository.saveAll(scripts);
                        if (deathMonitor != null) deathMonitor.updateScripts(scripts);
                        adapter.notifyItemChanged(i);
                        refreshUi();
                        return;
                    }
                }
            }
            scripts.add(0, new Script(ScriptRepository.newId(), name, uri, format));
            repository.saveAll(scripts);
            if (deathMonitor != null) deathMonitor.updateScripts(scripts);
            adapter.notifyItemInserted(0);
            refreshUi();
        });

    private void postScriptStateNotification(Script script, boolean alive) {
        if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
            return;
        }

        NotificationManager manager =
            (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                DEAD_NOTIFICATION_CHANNEL,
                getString(R.string.dead_notification_channel),
                NotificationManager.IMPORTANCE_DEFAULT);
            channel.setDescription(getString(R.string.dead_notification_channel_description));
            manager.createNotificationChannel(channel);
        }

        String title;
        String message;
        if (alive) {
            title = getString(R.string.recovered_notification_title);
            message = getString(R.string.recovered_notification_message, script.name);
        } else {
            int duration = script.inactivityTimeoutMinutes;
            String elapsed = getResources().getQuantityString(
                R.plurals.timeout_duration, duration, duration);
            title = getString(R.string.dead_notification_title);
            message = getString(R.string.dead_notification_message, script.name, elapsed);
        }
        Intent openApp = new Intent(this, MainActivity.class);
        openApp.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        int notificationId = (script.id.hashCode() * 31
            + (int) (System.currentTimeMillis() & 0x7fffffff)) & 0x7fffffff;
        PendingIntent contentIntent = PendingIntent.getActivity(
            this, notificationId, openApp,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        NotificationCompat.Builder notification = new NotificationCompat.Builder(
                this, DEAD_NOTIFICATION_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(new NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT);
        try {
            NotificationManagerCompat.from(this).notify(notificationId, notification.build());
        } catch (SecurityException ignored) {
            // Android 13+ may revoke notification permission while the app is running.
        }
    }

    private void requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                new String[]{Manifest.permission.POST_NOTIFICATIONS},
                NOTIFICATION_PERMISSION_REQUEST);
        }
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_main);
        new NavDockController(this);
        logsContentScroll = findViewById(R.id.main_content_scroll);
        blockpContentScroll = findViewById(R.id.blockp_content_scroll);
        blockpAppsContent = findViewById(R.id.blockp_apps_content);
        blockpBappsContent = findViewById(R.id.blockp_bapps_content);
        blockpAppsTab = findViewById(R.id.blockp_tab_apps);
        blockpBappsTab = findViewById(R.id.blockp_tab_bapps);
        blockpAppsTab.setOnClickListener(v -> selectBlockpSection(0));
        blockpBappsTab.setOnClickListener(v -> selectBlockpSection(1));
        initializeBlockpApps();
        activeInstance = new WeakReference<>(this);
        repository = new ScriptRepository(this);
        textSubtitle = findViewById(R.id.text_subtitle);
        layoutEmpty = findViewById(R.id.layout_empty);
        timeoutSection = findViewById(R.id.timeout_section);
        configuredTimeoutsSection = findViewById(R.id.configured_timeouts_section);
        availableScriptsContainer = findViewById(R.id.container_available_scripts);
        configuredTimeoutsContainer = findViewById(R.id.container_configured_timeouts);
        recyclerScripts = findViewById(R.id.recycler_scripts);
        RecyclerView recycler = recyclerScripts;
        recycler.setLayoutManager(new LinearLayoutManager(this));
        recycler.setNestedScrollingEnabled(false);
        adapter = new ScriptAdapter(scripts, this);
        recycler.setAdapter(adapter);
        rootChecker = new RootChecker();
        rootChecker.setListener(this::applyRootCardStatus);
        initializeRootCard();
        rootChecker.recheck();
        findViewById(R.id.fab_add).setOnClickListener(v -> {
            Intent intent = new Intent(this, AddScriptActivity.class);
            putMotionOrigin(intent, v);
            launchAddScriptAfterExit(intent);
        });
        findViewById(R.id.button_clean_all).setOnClickListener(v -> confirmCleanAll());
        scripts.addAll(repository.loadAll());
        refreshUi();
        deathMonitor = new ScriptDeathMonitor(this, this::postScriptStateNotification);
        deathMonitor.start(scripts);

        spatialAnimator = new SpatialDominoAnimator(this, collectSpatialTargets());
        View content = findViewById(android.R.id.content);
        content.getViewTreeObserver().addOnGlobalLayoutListener(
            new ViewTreeObserver.OnGlobalLayoutListener() {
                @Override public void onGlobalLayout() {
                    ViewTreeObserver observer = content.getViewTreeObserver();
                    if (observer.isAlive()) observer.removeOnGlobalLayoutListener(this);
                    if (initialSpatialLayoutHandled || isFinishing()) return;
                    initialSpatialLayoutHandled = true;
                    spatialAnimator.setTargets(collectSpatialTargets());
                    spatialAnimator.prepareInitialState();
                    uiHandler.postDelayed(() -> {
                        if (!isFinishing() && spatialAnimator != null) {
                            useSpatialMiniCardEntrance = false;
                            playRootCardSequence();
                            spatialAnimator.playEntrance(null);
                        }
                    }, 120L);
                }
            });
    }

    @Override public void onNavigationSelected(int index) {
        boolean showBlockP = index == 1;
        View outgoing = showBlockP ? logsContentScroll : blockpContentScroll;
        View incoming = showBlockP ? blockpContentScroll : logsContentScroll;
        if (outgoing == null || incoming == null) return;
        outgoing.animate().cancel();
        incoming.animate().cancel();
        incoming.setVisibility(View.VISIBLE);
        incoming.setAlpha(0f);
        incoming.setTranslationY(dp(8));
        outgoing.animate().alpha(0f).translationY(dp(-5)).setDuration(150L)
            .withEndAction(() -> outgoing.setVisibility(View.GONE)).start();
        incoming.animate().alpha(1f).translationY(0f).setDuration(220L)
            .setInterpolator(new PathInterpolator(.2f, .8f, .2f, 1f)).start();
        if (layoutEmpty != null) layoutEmpty.setVisibility(showBlockP
            ? View.GONE : (scripts.isEmpty() ? View.VISIBLE : View.GONE));
        View fab = findViewById(R.id.fab_add);
        if (fab != null) fab.setVisibility(showBlockP ? View.GONE : View.VISIBLE);
    }

    private void initializeBlockpApps() {
        blockpSearchInput = findViewById(R.id.blockp_apps_search);
        blockpRecentContainer = findViewById(R.id.blockp_recent_apps);
        blockpAppsRecycler = findViewById(R.id.blockp_apps_recycler);
        blockpSelectionCount = findViewById(R.id.blockp_selection_count);
        blockpAppAdapter = new BlockpAppAdapter(this, new BlockpAppAdapter.Listener() {
            @Override public void onAppSelected(BlockpAppAdapter.AppEntry entry) {
                rememberRecentBlockpApp(entry);
                showBlockpAppDialog(entry);
            }
            @Override public void onSelectionChanged(int selected, int total) {
                if (blockpSelectionCount != null) {
                    blockpSelectionCount.setText(selected + "/" + total);
                }
            }
        });
        ImageView clearSearch = findViewById(R.id.blockp_search_clear);
        clearSearch.setOnClickListener(v -> { blockpSearchInput.setText(""); blockpSearchInput.requestFocus(); });
        initializeBlockpFilters();
        blockpAppsRecycler.setLayoutManager(new LinearLayoutManager(this));
        blockpAppsRecycler.setNestedScrollingEnabled(false);
        blockpAppsRecycler.setAdapter(blockpAppAdapter);
        blockpSearchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                blockpAppAdapter.filter(s == null ? "" : s.toString());
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        loadInstalledBlockpApps();
        renderRecentBlockpApps();
    }


    private void showBlockpAppDialog(BlockpAppAdapter.AppEntry entry) {
        final Dialog dialog = new Dialog(this);
        final boolean rootAvailable = rootChecker != null
            && rootChecker.getLastStatus().state == RootChecker.State.GRANTED;
        final List<View> rootRequiredViews = new ArrayList<>();
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(18), dp(18), dp(18));
        card.setBackground(dialogShape(0xFF0C0D10, 0xFF323846, 6f));
        card.setElevation(dp(16));

        LinearLayout appHeader = new LinearLayout(this);
        appHeader.setOrientation(LinearLayout.HORIZONTAL);
        appHeader.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout iconFrame = new FrameLayout(this);
        iconFrame.setBackground(dialogShape(0xFF191D24, 0xFF2A303B, 7f));
        ImageView appIcon = new ImageView(this);
        appIcon.setImageDrawable(entry.icon);
        appIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iconFrame.addView(appIcon, new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER));
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(48), dp(48));
        iconParams.setMarginEnd(dp(12));
        appHeader.addView(iconFrame, iconParams);

        LinearLayout appDetails = new LinearLayout(this);
        appDetails.setOrientation(LinearLayout.VERTICAL);
        appDetails.setGravity(Gravity.CENTER_VERTICAL);
        appHeader.addView(appDetails, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView appName = new TextView(this);
        appName.setText(entry.label);
        appName.setTextColor(0xFFD8DEE9);
        appName.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f);
        appName.setTypeface(ResourcesCompat.getFont(this, R.font.jetbrains_mono_semibold));
        appName.setSingleLine(true);
        appName.setEllipsize(android.text.TextUtils.TruncateAt.END);
        appDetails.addView(appName);
        TextView packageName = new TextView(this);
        packageName.setText(entry.packageName);
        packageName.setTextColor(0xFF697382);
        packageName.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 9.5f);
        packageName.setTypeface(ResourcesCompat.getFont(this, R.font.jetbrains_mono));
        packageName.setSingleLine(true);
        packageName.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams packageParams = new LinearLayout.LayoutParams(-1, -2);
        packageParams.topMargin = dp(5);
        appDetails.addView(packageName, packageParams);
        card.addView(appHeader);

        LinearLayout primaryOptions = new LinearLayout(this);
        primaryOptions.setOrientation(LinearLayout.HORIZONTAL);
        primaryOptions.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams primaryParams = new LinearLayout.LayoutParams(-1, dp(48));
        primaryParams.topMargin = dp(18);
        LinearLayout blockpOption = createContpToggleOption("BlockP", R.drawable.ic_contp_lock,
            0xFFE58AB5, (checked, toggle) -> {
                if (!checked) { saveContpToggle(entry.packageName, "blockp", false); return; }
                toggle.setChecked(false, true);
                showTuiConfirmationDialog(
                    "Potential risk of severe damage",
                    "Selecting this option will uninstall the app, regardless of which app it is. Depending on how critical the app is to the system, the damage may be severe. Are you sure?",
                    0xFFE06C75, "No", "Yes", 0xFFE06C75,
                    () -> saveContpToggle(entry.packageName, "blockp", true), true);
            });
        primaryOptions.addView(blockpOption);
        rootRequiredViews.add(blockpOption);
        View primaryDivider = new View(this);
        primaryOptions.addView(primaryDivider, new LinearLayout.LayoutParams(dp(9), 1));
        LinearLayout freezeOption = createContpToggleOption("Freeze", R.drawable.ic_contp_freeze,
            0xFF79A9F5, (checked, toggle) -> {
                if (!checked) { saveContpToggle(entry.packageName, "freeze", false); return; }
                toggle.setChecked(false, true);
                showTuiConfirmationDialog(
                    "Deep freeze",
                    "Selecting this option will place the app into a deep hibernation state. All its activities will be stopped, its options will be locked in Settings, and any permission or state changes made through ADB or other means will have no effect. Are you sure?",
                    0xFFF2B84B, "No", "Yes", 0xFFF2B84B,
                    () -> saveContpToggle(entry.packageName, "freeze", true), true);
            });
        primaryOptions.addView(freezeOption);
        rootRequiredViews.add(freezeOption);
        ((ModalToggle) ((LinearLayout) primaryOptions.getChildAt(0)).getChildAt(2))
            .setChecked(getContpToggle(entry.packageName, "blockp"), false);
        ((ModalToggle) ((LinearLayout) primaryOptions.getChildAt(2)).getChildAt(2))
            .setChecked(getContpToggle(entry.packageName, "freeze"), false);
        card.addView(primaryOptions, primaryParams);

        TextView selectiveTitle = new TextView(this);
        selectiveTitle.setText("Bloqueio seletivo em settings");
        selectiveTitle.setTextColor(0xFFD8DEE9);
        selectiveTitle.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11.5f);
        selectiveTitle.setTypeface(ResourcesCompat.getFont(this, R.font.jetbrains_mono_semibold));
        LinearLayout.LayoutParams selectiveTitleParams = new LinearLayout.LayoutParams(-1, -2);
        selectiveTitleParams.topMargin = dp(20);
        selectiveTitleParams.bottomMargin = dp(10);
        card.addView(selectiveTitle, selectiveTitleParams);
        rootRequiredViews.add(selectiveTitle);

        LinearLayout globalRow = createContpSettingRow("Fechamento global",
            R.drawable.ic_contp_globe, 0xFF8B949E);
        ModalToggle globalToggle = new ModalToggle(this);
        globalToggle.setChecked(getContpToggle(entry.packageName, "global"), false);
        globalRow.addView(globalToggle, new LinearLayout.LayoutParams(dp(42), dp(30)));
        rootRequiredViews.add(globalRow);
        globalToggle.setOnCheckedChangeListener(checked -> {
            if (!checked) {
                saveContpToggle(entry.packageName, "global", false);
                return;
            }
            globalToggle.setChecked(false, true);
            showTuiConfirmationDialog(
                "Tranca não granular",
                "Marcar essa opção impossibilitará ações sobre o app em settings.",
                0xFFF2B84B, "No", "Yes", 0xFFF2B84B,
                () -> {
                    saveContpToggle(entry.packageName, "global", true);
                    globalToggle.setChecked(true, true);
                }, true);
        });
        card.addView(globalRow);

        TextView appInfoTitle = new TextView(this);
        appInfoTitle.setText("App Info");
        appInfoTitle.setTextColor(0xFF8B949E);
        appInfoTitle.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 9.5f);
        appInfoTitle.setTypeface(ResourcesCompat.getFont(this, R.font.jetbrains_mono_bold));
        appInfoTitle.setLetterSpacing(0.08f);
        LinearLayout.LayoutParams appInfoTitleParams = new LinearLayout.LayoutParams(-1, -2);
        appInfoTitleParams.topMargin = dp(18);
        appInfoTitleParams.bottomMargin = dp(8);
        card.addView(appInfoTitle, appInfoTitleParams);
        rootRequiredViews.add(appInfoTitle);

        appInfoGranularPreferences =
            getSharedPreferences("contp_granular_" + entry.packageName, MODE_PRIVATE);
        appInfoProtectedViews = rootRequiredViews;
        appInfoRootAvailable = rootAvailable;
        appInfoOptionsContainer = new LinearLayout(this);
        appInfoOptionsContainer.setOrientation(LinearLayout.VERTICAL);
        appInfoOptionsContainer.setTag(entry.packageName);
        card.addView(appInfoOptionsContainer, new LinearLayout.LayoutParams(-1, -2));

        Button captureAppInfo = createDialogButton("Capture App Info",
            0xFFF2B84B, 0x1FF2B84B, 0x59F2B84B);
        LinearLayout.LayoutParams captureParams = new LinearLayout.LayoutParams(-1, dp(40));
        captureParams.topMargin = dp(3);
        captureParams.bottomMargin = dp(9);
        card.addView(captureAppInfo, captureParams);
        rootRequiredViews.add(captureAppInfo);
        captureAppInfo.setOnClickListener(v -> launchAppInfoCapture(entry.packageName));
        refreshAppInfoCaptureSection();

        for (View protectedView : rootRequiredViews) {
            setRootRequirementEnabled(protectedView, rootAvailable);
        }

        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.setFillViewport(false);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(card, new android.widget.ScrollView.LayoutParams(-1, -2));
        dialog.setContentView(scroll);
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(true);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams attributes = window.getAttributes();
            attributes.dimAmount = 0.32f;
            window.setAttributes(attributes);
            window.setGravity(Gravity.CENTER);
        }
        card.setAlpha(0f);
        card.setTranslationY(dp(12));
        card.setScaleX(0.95f);
        card.setScaleY(0.95f);
        dialog.show();
        Window shownWindow = dialog.getWindow();
        if (shownWindow != null) {
            float screenWidthDp = getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density;
            float screenHeightDp = getResources().getDisplayMetrics().heightPixels
                / getResources().getDisplayMetrics().density;
            shownWindow.setLayout(dp(Math.min(390f, screenWidthDp - 40f)),
                dp(Math.min(screenHeightDp - 64f, 650f)));
        }
        card.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
            .setDuration(420L)
            .setInterpolator(new PathInterpolator(0.22f, 1.18f, 0.36f, 1f))
            .start();
    }

    private void launchAppInfoCapture(String packageName) {
        try {
            Bundle request = new Bundle();
            request.putString("package_name", packageName);
            Bundle response = getContentResolver().call(
                android.net.Uri.parse("content://com.serafico.orchestrator.settingscapture"),
                "request_capture", null, request);
            if (response == null || !response.getBoolean("requested", false)) {
                Toast.makeText(this, "Could not request App Info capture", Toast.LENGTH_SHORT).show();
                return;
            }
            pendingAppInfoCapturePackage = packageName;
            Intent settings = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.parse("package:" + packageName));
            settings.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION | Intent.FLAG_ACTIVITY_NO_HISTORY);
            appInfoCaptureLauncher.launch(settings);
        } catch (Throwable error) {
            pendingAppInfoCapturePackage = null;
            android.util.Log.e("SeraficoSettingsCapture",
                "Could not launch App Info for " + packageName, error);
            Toast.makeText(this, "Could not open App Info in Settings", Toast.LENGTH_SHORT).show();
        }
    }

    private void refreshAppInfoCaptureSection() {
        if (appInfoOptionsContainer == null || appInfoProtectedViews == null
                || appInfoGranularPreferences == null || pendingAppInfoCapturePackage == null
                    && appInfoOptionsContainer.getParent() == null) return;
        appInfoOptionsContainer.removeAllViews();
        for (int i = appInfoProtectedViews.size() - 1; i >= 0; i--) {
            if (appInfoProtectedViews.get(i).getParent() == null) {
                appInfoProtectedViews.remove(i);
            }
        }
        JSONArray capturedOptions = loadCapturedSettingsOptions(
            currentAppInfoPackageFromContainer());
        int displayed = 0;
        displayed += addCapturedOptionSection(appInfoOptionsContainer, appInfoProtectedViews,
            capturedOptions, appInfoGranularPreferences, "app_action", "App Actions");
        displayed += addCapturedOptionSection(appInfoOptionsContainer, appInfoProtectedViews,
            capturedOptions, appInfoGranularPreferences, "app_preference", "App Preferences");
        if (displayed == 0) {
            TextView empty = new TextView(this);
            empty.setText("No App Info fields captured. Tap Capture App Info to scan this app.");
            empty.setTextColor(0xFF697382);
            empty.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 10f);
            empty.setTypeface(ResourcesCompat.getFont(this, R.font.jetbrains_mono));
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(10), dp(16), dp(10), dp(16));
            empty.setBackground(dialogShape(0xFF101318, 0xFF252B35, 4f));
            appInfoOptionsContainer.addView(empty, new LinearLayout.LayoutParams(-1, -2));
            appInfoProtectedViews.add(empty);
        }
        for (View protectedView : appInfoProtectedViews) {
            setRootRequirementEnabled(protectedView, appInfoRootAvailable);
        }
    }

    private String currentAppInfoPackageFromContainer() {
        return appInfoOptionsContainer == null ? "" :
            String.valueOf(appInfoOptionsContainer.getTag());
    }

    private void setRootRequirementEnabled(View view, boolean enabled) {
        view.setEnabled(enabled);
        view.setAlpha(enabled ? 1f : 0.34f);
        view.setClickable(enabled && view.isClickable());
        view.setFocusable(enabled && view.isFocusable());
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                setRootRequirementEnabled(group.getChildAt(i), enabled);
            }
        }
    }

    private interface ContpToggleListener { void onChanged(boolean checked, ModalToggle toggle); }

    private LinearLayout createContpToggleOption(String label, int iconRes, int iconTint,
                                                  ContpToggleListener listener) {
        LinearLayout option = new LinearLayout(this);
        option.setOrientation(LinearLayout.HORIZONTAL);
        option.setGravity(Gravity.CENTER_VERTICAL);
        option.setPadding(dp(10), 0, dp(8), 0);
        option.setBackground(dialogShape(0xFF121418, 0xFF2A303B, 4f));
        option.setLayoutParams(new LinearLayout.LayoutParams(0, -1, 1f));
        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(iconTint);
        option.addView(icon, new LinearLayout.LayoutParams(dp(16), dp(16)));
        TextView text = new TextView(this);
        text.setText(label);
        text.setTextColor(0xFFD8DEE9);
        text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 10.5f);
        text.setTypeface(ResourcesCompat.getFont(this, R.font.jetbrains_mono_medium));
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(0, -2, 1f);
        textParams.setMarginStart(dp(7));
        option.addView(text, textParams);
        ModalToggle toggle = new ModalToggle(this);
        option.addView(toggle, new LinearLayout.LayoutParams(dp(42), dp(30)));
        option.setOnClickListener(v -> toggle.performClick());
        toggle.setOnCheckedChangeListener(checked -> {
            if (listener != null) listener.onChanged(checked, toggle);
        });
        return option;
    }

    private LinearLayout createContpSettingRow(String label, int iconRes, int tint) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(11), 0, dp(8), 0);
        row.setBackground(dialogShape(0xFF121418, 0xFF252B35, 4f));
        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(tint);
        row.addView(icon, new LinearLayout.LayoutParams(dp(17), dp(17)));
        TextView text = new TextView(this);
        text.setText(label);
        text.setTextColor(0xFFD8DEE9);
        text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 10.5f);
        text.setTypeface(ResourcesCompat.getFont(this, R.font.jetbrains_mono_medium));
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(0, -2, 1f);
        textParams.setMarginStart(dp(9));
        row.addView(text, textParams);
        ImageView expand = new ImageView(this);
        expand.setImageResource(R.drawable.ic_code_expand);
        expand.setColorFilter(0xFF8B949E);
        expand.setContentDescription("Expand captured structure");
        expand.setPadding(dp(5), dp(5), dp(5), dp(5));
        row.addView(expand, new LinearLayout.LayoutParams(dp(30), dp(30)));
        return row;
    }

    private int addCapturedOptionSection(LinearLayout card, List<View> protectedViews,
            JSONArray options, android.content.SharedPreferences preferences,
            String category, String heading) {
        java.util.ArrayList<JSONObject> matching = new java.util.ArrayList<>();
        for (int i = 0; i < options.length(); i++) {
            JSONObject option = options.optJSONObject(i);
            if (option == null || !option.optBoolean("present", true)) continue;
            String optionCategory = option.optString("category", "");
            if (optionCategory.isEmpty()) {
                String legacyType = option.optString("type", "");
                optionCategory = "action".equals(legacyType) ? "app_action"
                    : ("preference".equals(legacyType) ? "app_preference" : "");
            }
            if (!category.equals(optionCategory)) continue;
            if (option.optString("title", "").trim().isEmpty()) continue;
            matching.add(option);
        }
        if (matching.isEmpty()) return 0;

        TextView sectionTitle = new TextView(this);
        sectionTitle.setText(heading);
        sectionTitle.setTextColor(0xFF8B949E);
        sectionTitle.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 9f);
        sectionTitle.setTypeface(ResourcesCompat.getFont(this, R.font.jetbrains_mono_bold));
        sectionTitle.setLetterSpacing(0.075f);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(-1, -2);
        titleParams.topMargin = dp(11);
        titleParams.bottomMargin = dp(7);
        card.addView(sectionTitle, titleParams);
        protectedViews.add(sectionTitle);

        for (JSONObject option : matching) {
            String label = option.optString("title", "").trim();
            String type = option.optString("type",
                "app_action".equals(category) ? "action" : "preference");
            String optionId = option.optString("id", "");
            if (optionId.isEmpty()) {
                optionId = label.toLowerCase(java.util.Locale.ROOT)
                    .replaceAll("[^a-z0-9]+", "_");
            }
            String preferenceKey = type + ":" + optionId;
            boolean hidden = preferences.getBoolean(preferenceKey, false);
            LinearLayout row = createGranularSettingRow(
                preferenceKey, label, hidden, preferences);
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, dp(39));
            rowParams.bottomMargin = dp(4);
            card.addView(row, rowParams);
            protectedViews.add(row);

            String structure = option.optString("structure", "");
            if (structure.isEmpty()) {
                JSONObject fallback = new JSONObject();
                try {
                    fallback.put("node", "CapturedOption");
                    fallback.put("type", type);
                    fallback.put("id", optionId);
                    fallback.put("title", label);
                    fallback.put("source", option.optString("source", "legacy_inventory"));
                    structure = fallback.toString(2);
                } catch (Exception ignored) { structure = "{}"; }
            }
            LinearLayout codePanel = createCapturedStructurePanel(structure);
            codePanel.setVisibility(View.GONE);
            LinearLayout.LayoutParams panelParams = new LinearLayout.LayoutParams(-1, -2);
            panelParams.bottomMargin = dp(7);
            card.addView(codePanel, panelParams);
            protectedViews.add(codePanel);

            ImageView expand = (ImageView) row.getChildAt(2);
            expand.setOnClickListener(v -> {
                boolean opening = codePanel.getVisibility() != View.VISIBLE;
                codePanel.setVisibility(opening ? View.VISIBLE : View.GONE);
                expand.animate().rotation(opening ? 180f : 0f).setDuration(150L).start();
            });
        }
        return matching.size();
    }

    private JSONArray loadCapturedSettingsOptions(String packageName) {
        try {
            Bundle result = getContentResolver().call(
                android.net.Uri.parse("content://com.serafico.orchestrator.settingscapture"),
                "read_inventory", packageName, null);
            if (result == null) return new JSONArray();
            String json = result.getString("inventory_json", "");
            if (json.isEmpty()) return new JSONArray();
            JSONObject inventory = new JSONObject(json);
            JSONArray options = inventory.optJSONArray("options");
            return options == null ? new JSONArray() : options;
        } catch (Exception error) {
            android.util.Log.w("SeraficoSettingsCapture",
                "Could not read captured App Info sections for " + packageName, error);
            return new JSONArray();
        }
    }

    private LinearLayout createCapturedStructurePanel(String source) {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(10), dp(8), dp(8), dp(9));
        panel.setBackground(dialogShape(0xFF1A2029, 0xFF303A48, 4f));

        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        ImageView copy = new ImageView(this);
        copy.setImageResource(R.drawable.ic_code_copy);
        copy.setColorFilter(0xFF9AA8B8);
        copy.setContentDescription("Copy captured structure");
        copy.setPadding(dp(5), dp(4), dp(5), dp(4));
        toolbar.addView(copy, new LinearLayout.LayoutParams(dp(28), dp(26)));
        panel.addView(toolbar, new LinearLayout.LayoutParams(-1, dp(26)));

        TextView code = new TextView(this);
        code.setText(source);
        code.setTextColor(0xFFD4DCE7);
        code.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 9.5f);
        code.setTypeface(ResourcesCompat.getFont(this, R.font.jetbrains_mono));
        code.setTextIsSelectable(true);
        code.setPadding(dp(2), dp(3), dp(2), dp(2));
        code.setHorizontallyScrolling(true);
        applyStructureSyntaxColors(code, source);
        panel.addView(code, new LinearLayout.LayoutParams(-1, -2));

        copy.setOnClickListener(v -> {
            android.content.ClipboardManager clipboard = (android.content.ClipboardManager)
                getSystemService(CLIPBOARD_SERVICE);
            if (clipboard != null) {
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText(
                    "Captured App Info structure", source));
                Toast.makeText(this, "Structure copied", Toast.LENGTH_SHORT).show();
            }
        });
        return panel;
    }

    private void applyStructureSyntaxColors(TextView view, String source) {
        android.text.SpannableString styled = new android.text.SpannableString(source);
        java.util.regex.Matcher keys = java.util.regex.Pattern
            .compile("\\\"[^\\\"]+\\\"(?=\\s*:)").matcher(source);
        while (keys.find()) styled.setSpan(new android.text.style.ForegroundColorSpan(0xFF82AAFF),
            keys.start(), keys.end(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        java.util.regex.Matcher strings = java.util.regex.Pattern
            .compile(":\\s*(\\\"(?:\\\\.|[^\\\"])*\\\")").matcher(source);
        while (strings.find()) styled.setSpan(new android.text.style.ForegroundColorSpan(0xFFA5D6A7),
            strings.start(1), strings.end(1), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        java.util.regex.Matcher literals = java.util.regex.Pattern
            .compile("\\b(true|false|null|-?\\d+(?:\\.\\d+)?)\\b").matcher(source);
        while (literals.find()) styled.setSpan(new android.text.style.ForegroundColorSpan(0xFFE6B673),
            literals.start(), literals.end(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        view.setText(styled);
    }

    private LinearLayout createGranularSettingRow(String preferenceKey, String label,
            boolean hidden, android.content.SharedPreferences preferences) {
        LinearLayout row = createContpSettingRow(label,
            hidden ? R.drawable.ic_contp_eye_off : R.drawable.ic_contp_eye,
            hidden ? 0xFFE06C75 : 0xFF8B949E);
        row.setBackground(dialogShape(hidden ? 0xFF241619 : 0xFF121418,
            hidden ? 0xFF63333C : 0xFF252B35, 4f));
        row.setOnClickListener(v -> {
            boolean nextHidden = !Boolean.TRUE.equals(row.getTag());
            row.setTag(nextHidden);
            preferences.edit().putBoolean(preferenceKey, nextHidden).apply();
            row.setBackground(dialogShape(nextHidden ? 0xFF241619 : 0xFF121418,
                nextHidden ? 0xFF63333C : 0xFF252B35, 4f));
            ImageView eye = (ImageView) row.getChildAt(0);
            eye.setImageResource(nextHidden ? R.drawable.ic_contp_eye_off : R.drawable.ic_contp_eye);
            eye.setColorFilter(nextHidden ? 0xFFE06C75 : 0xFF8B949E);
        });
        row.setTag(hidden);
        return row;
    }

    private boolean getContpToggle(String packageName, String key) {
        return getSharedPreferences("contp_options", MODE_PRIVATE)
            .getBoolean(packageName + ":" + key, false);
    }

    private void saveContpToggle(String packageName, String key, boolean value) {
        getSharedPreferences("contp_options", MODE_PRIVATE).edit()
            .putBoolean(packageName + ":" + key, value).apply();
    }

    private void setDialogButtonIcon(Button button, int drawableRes, int tint) {
        android.graphics.drawable.Drawable icon =
            androidx.core.content.ContextCompat.getDrawable(this, drawableRes);
        if (icon == null) return;
        icon = icon.mutate();
        icon.setTint(tint);
        int iconSize = dp(drawableRes == R.drawable.ic_contp_lock ? 13 : 15);
        icon.setBounds(0, 0, iconSize, iconSize);
        button.setCompoundDrawablesRelative(icon, null, null, null);
        button.setCompoundDrawablePadding(dp(6));
        button.setPadding(dp(14), dp(6), dp(12), dp(6));
        button.setGravity(Gravity.CENTER);
    }



    private void loadInstalledBlockpApps() {
        installedBlockpApps.clear();
        PackageManager pm = getPackageManager();
        try {
            for (ApplicationInfo info : pm.getInstalledApplications(PackageManager.GET_META_DATA)) {
                if (info.packageName == null || info.packageName.isEmpty()) continue;
                CharSequence label = pm.getApplicationLabel(info);
                int source = resolveBlockpAppSource(pm, info);
                android.graphics.drawable.Drawable icon = pm.getApplicationIcon(info);
                if (icon == null) icon = getDrawable(R.mipmap.ic_launcher);
                installedBlockpApps.add(new BlockpAppAdapter.AppEntry(
                    label == null ? info.packageName : label.toString(), info.packageName, icon, source));
            }
        } catch (SecurityException ignored) { }
        Collections.sort(installedBlockpApps, (a, b) -> a.label.compareToIgnoreCase(b.label));
        blockpAppAdapter.setApps(installedBlockpApps);
    }

    private int resolveBlockpAppSource(PackageManager pm, ApplicationInfo info) {
        if ((info.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                || (info.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0) {
            return BlockpAppAdapter.SOURCE_SYSTEM;
        }
        String installer = null;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                android.content.pm.InstallSourceInfo installInfo = pm.getInstallSourceInfo(info.packageName);
                installer = installInfo.getInstallingPackageName();
            } else {
                installer = pm.getInstallerPackageName(info.packageName);
            }
        } catch (Exception ignored) { }
        if ("com.android.vending".equals(installer)) return BlockpAppAdapter.SOURCE_PLAY_STORE;
        return BlockpAppAdapter.SOURCE_SIDELOAD;
    }

    private void rememberRecentBlockpApp(BlockpAppAdapter.AppEntry entry) {
        android.content.SharedPreferences prefs = getSharedPreferences("blockp_app_searches", MODE_PRIVATE);
        String stored = prefs.getString("recent_packages", "");
        List<String> recent = new ArrayList<>();
        if (!stored.isEmpty()) for (String value : stored.split(";")) {
            if (!value.isEmpty() && !value.equals(entry.packageName)) recent.add(value);
        }
        recent.add(0, entry.packageName);
        while (recent.size() > 8) recent.remove(recent.size() - 1);
        prefs.edit().putString("recent_packages", android.text.TextUtils.join(";", recent)).apply();
        renderRecentBlockpApps();
    }

    private void initializeBlockpFilters() {
        LinearLayout row = findViewById(R.id.blockp_filter_row);
        row.removeAllViews();
        addBlockpFilter(row, "All", -1, 0xFFF2B84B, R.drawable.ic_blockp_filter_all, true);
        addBlockpFilter(row, "System", BlockpAppAdapter.SOURCE_SYSTEM, 0xFFE58AB5, R.drawable.ic_blockp_source_system, false);
        addBlockpFilter(row, "Sideload", BlockpAppAdapter.SOURCE_SIDELOAD, 0xFFF2B84B, R.drawable.ic_blockp_source_sideload, false);
        addBlockpFilter(row, "Play Store", BlockpAppAdapter.SOURCE_PLAY_STORE, 0xFF75C995, R.drawable.ic_blockp_source_playstore, false);
    }

    private int blockpSelectedFilter = BlockpAppAdapter.FILTER_ALL;
    private void addBlockpFilter(LinearLayout row, String label, int filter, int color, int iconRes, boolean selected) {
        LinearLayout chip = new LinearLayout(this);
        chip.setOrientation(LinearLayout.HORIZONTAL);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(dp(8), dp(8), dp(8), dp(8));
        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(color);
        chip.addView(icon, new LinearLayout.LayoutParams(dp(13), dp(13)));
        TextView text = new TextView(this);
        text.setText(label);
        text.setTextColor(color);
        text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 9f);
        text.setTypeface(ResourcesCompat.getFont(this, R.font.jetbrains_mono_medium));
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(-2, -2);
        textLp.setMarginStart(dp(5));
        chip.addView(text, textLp);
        GradientDrawable background = new GradientDrawable();
        background.setColor(selected ? 0xFF20242C : 0xFF121418);
        background.setCornerRadius(dp(4));
        background.setStroke(dp(1), selected ? color & 0x99FFFFFF : 0xFF252B35);
        chip.setBackground(background);
        chip.setClickable(true);
        chip.setFocusable(true);
        chip.setOnClickListener(v -> {
            blockpSelectedFilter = filter;
            blockpAppAdapter.setSourceFilter(filter);
            refreshBlockpFilterStyles(row);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(35), 1f);
        if (row.getChildCount() > 0) lp.setMarginStart(dp(5));
        row.addView(chip, lp);
        chip.setTag(new Object[]{filter, color});
    }

    private void refreshBlockpFilterStyles(LinearLayout row) {
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            Object[] data = (Object[]) child.getTag();
            int filter = (Integer) data[0];
            int categoryColor = (Integer) data[1];
            boolean selected = filter == blockpSelectedFilter;
            int displayColor = selected ? 0xFFF2B84B : categoryColor;
            GradientDrawable background = new GradientDrawable();
            background.setColor(selected ? 0xFF242019 : 0xFF121418);
            background.setCornerRadius(dp(4));
            background.setStroke(dp(1), selected ? 0xFFF2B84B : 0xFF252B35);
            child.setBackground(background);
            child.setAlpha(1f);
            ImageView icon = (ImageView) ((LinearLayout) child).getChildAt(0);
            TextView label = (TextView) ((LinearLayout) child).getChildAt(1);
            icon.setColorFilter(displayColor);
            label.setTextColor(displayColor);
            label.setTypeface(ResourcesCompat.getFont(this,
                selected ? R.font.jetbrains_mono_bold : R.font.jetbrains_mono_medium));
        }
    }

    private void renderRecentBlockpApps() {
        if (blockpRecentContainer == null) return;
        blockpRecentContainer.removeAllViews();
        String stored = getSharedPreferences("blockp_app_searches", MODE_PRIVATE).getString("recent_packages", "");
        if (stored.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("Your searched apps will appear here");
            empty.setTextColor(getColor(R.color.home_text_muted));
            empty.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 10.5f);
            empty.setTypeface(ResourcesCompat.getFont(this, R.font.jetbrains_mono));
            empty.setPadding(dp(2), dp(8), dp(2), dp(8));
            blockpRecentContainer.addView(empty);
            return;
        }
        for (String packageName : stored.split(";")) {
            BlockpAppAdapter.AppEntry found = null;
            for (BlockpAppAdapter.AppEntry entry : installedBlockpApps) if (entry.packageName.equals(packageName)) { found = entry; break; }
            if (found == null) continue;
            final BlockpAppAdapter.AppEntry entry = found;
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setPadding(dp(12), dp(10), dp(14), dp(10));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xFF171A20);
            bg.setCornerRadius(dp(5));
            bg.setStroke(dp(1), 0xFF303744);
            card.setBackground(bg);
            FrameLayout iconFrame = new FrameLayout(this);
            GradientDrawable iconBg = new GradientDrawable();
            iconBg.setColor(0xFF222832);
            iconBg.setCornerRadius(dp(7));
            iconBg.setStroke(dp(1), 0xFF394250);
            iconFrame.setBackground(iconBg);
            ImageView appIcon = new ImageView(this);
            appIcon.setImageDrawable(entry.icon);
            appIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iconFrame.addView(appIcon, new FrameLayout.LayoutParams(dp(31), dp(31), Gravity.CENTER));
            card.addView(iconFrame, new LinearLayout.LayoutParams(dp(47), dp(47)));
            LinearLayout textColumn = new LinearLayout(this);
            textColumn.setOrientation(LinearLayout.VERTICAL);
            textColumn.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams textColumnLp = new LinearLayout.LayoutParams(dp(116), -2);
            textColumnLp.setMarginStart(dp(10));
            card.addView(textColumn, textColumnLp);
            TextView name = new TextView(this);
            name.setText(entry.label);
            name.setTextColor(getColor(R.color.home_text_primary));
            name.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11f);
            name.setTypeface(ResourcesCompat.getFont(this, R.font.jetbrains_mono_semibold));
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            textColumn.addView(name);
            int sourceColor = entry.source == BlockpAppAdapter.SOURCE_SYSTEM ? 0xFFE58AB5
                : entry.source == BlockpAppAdapter.SOURCE_PLAY_STORE ? 0xFF75C995 : 0xFFF2B84B;
            TextView source = new TextView(this);
            source.setText(entry.source == BlockpAppAdapter.SOURCE_SYSTEM ? "SYSTEM"
                : entry.source == BlockpAppAdapter.SOURCE_PLAY_STORE ? "PLAY STORE" : "SIDELOAD");
            source.setTextColor(sourceColor);
            source.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 8.5f);
            source.setTypeface(ResourcesCompat.getFont(this, R.font.jetbrains_mono_medium));
            LinearLayout.LayoutParams sourceLp = new LinearLayout.LayoutParams(-2, -2);
            sourceLp.topMargin = dp(4);
            textColumn.addView(source, sourceLp);
            card.setClickable(true);
            card.setFocusable(true);
            card.setOnClickListener(v -> showBlockpAppDialog(entry));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.setMarginEnd(dp(9));
            blockpRecentContainer.addView(card, lp);
        }
    }
    private void selectBlockpSection(int section) {
        if (section == blockpSection) return;
        blockpSection = section;
        boolean apps = section == 0;
        blockpAppsTab.setBackgroundResource(apps
            ? R.drawable.bg_blockp_tab_active : R.drawable.bg_blockp_tab_inactive);
        blockpBappsTab.setBackgroundResource(apps
            ? R.drawable.bg_blockp_tab_inactive : R.drawable.bg_blockp_tab_active);
        blockpAppsTab.setTextColor(getColor(apps
            ? R.color.home_accent_amber : R.color.home_text_secondary));
        blockpBappsTab.setTextColor(getColor(apps
            ? R.color.home_text_secondary : R.color.home_accent_amber));
        blockpAppsTab.setTypeface(ResourcesCompat.getFont(this,
            apps ? R.font.jetbrains_mono_bold : R.font.jetbrains_mono_medium));
        blockpBappsTab.setTypeface(ResourcesCompat.getFont(this,
            apps ? R.font.jetbrains_mono_medium : R.font.jetbrains_mono_bold));
        View from = apps ? blockpBappsContent : blockpAppsContent;
        View to = apps ? blockpAppsContent : blockpBappsContent;
        from.animate().cancel();
        to.animate().cancel();
        to.setVisibility(View.VISIBLE);
        to.setAlpha(0f);
        to.setTranslationY(dp(5));
        from.animate().alpha(0f).translationY(dp(-3)).setDuration(110L)
            .withEndAction(() -> from.setVisibility(View.GONE)).start();
        to.animate().alpha(1f).translationY(0f).setDuration(180L)
            .setInterpolator(new PathInterpolator(.2f, .8f, .2f, 1f)).start();
    }

    @Override protected void onResume() {
        super.onResume();
        if (firstResume) {
            firstResume = false;
            return;
        }
        spatialNavigationPending = false;
        if (returnEntrancePending) {
            returnEntrancePending = false;
            return;
        }
        if (spatialAnimator == null || isFinishing()) return;

        useSpatialMiniCardEntrance = true;
        spatialAnimator.setTargets(collectSpatialTargets());
        spatialAnimator.prepareInitialState();
        uiHandler.postDelayed(() -> {
            if (isFinishing() || spatialAnimator == null) return;
            spatialAnimator.setTargets(collectSpatialTargets());
            spatialAnimator.prepareInitialState();
            useSpatialMiniCardEntrance = false;
            playRootCardSequence();
            spatialAnimator.playEntrance(null);
        }, 120L);
    }

    @Override public void onBackPressed() {
        if (spatialNavigationPending) return;
        if (spatialAnimator == null) {
            super.onBackPressed();
            return;
        }
        spatialNavigationPending = true;
        spatialAnimator.setTargets(collectSpatialTargets());
        spatialAnimator.playExit(() -> {
            super.onBackPressed();
            overridePendingTransition(0, 0);
        });
    }

    private List<List<View>> collectSpatialTargets() {
        List<List<View>> groups = new ArrayList<>(9);
        addSpatialGroup(groups, findViewById(R.id.spatial_header));
        if (rootCardWebView != null) groups.get(0).add(rootCardWebView);
        addSpatialGroup(groups, findViewById(R.id.button_clean_all));
        addSpatialGroup(groups, findViewById(R.id.timeout_section));
        List<View> availableChips = new ArrayList<>();
        for (int i = 0; i < availableScriptsContainer.getChildCount(); i++) {
            availableChips.add(availableScriptsContainer.getChildAt(i));
        }
        groups.add(availableChips);

        List<View> configuredChips = new ArrayList<>();
        for (int i = 0; i < configuredTimeoutsContainer.getChildCount(); i++) {
            configuredChips.add(configuredTimeoutsContainer.getChildAt(i));
        }
        groups.add(configuredChips);

        List<View> scriptCards = new ArrayList<>();
        List<View> actionRows = new ArrayList<>();
        List<View> logPanelBars = new ArrayList<>();
        if (recyclerScripts != null) {
            for (int i = 0; i < recyclerScripts.getChildCount(); i++) {
                View item = recyclerScripts.getChildAt(i);
                View card = item.findViewById(R.id.script_card_root);
                View actions = item.findViewById(R.id.script_actions_row);
                View panel = item.findViewById(R.id.log_panel_toggle);
                if (card != null) scriptCards.add(card);
                if (actions != null) actionRows.add(actions);
                if (panel != null) logPanelBars.add(panel);
            }
        }
        groups.add(scriptCards);
        groups.add(actionRows);
        groups.add(logPanelBars);
        addSpatialGroup(groups, findViewById(R.id.fab_add));

        // Transformed cards intentionally grow beyond their original bounds.
        // Remove clipping at every ancestor that could crop their 3D projection.
        for (List<View> group : groups) {
            for (View target : group) disableSpatialClipping(target);
        }
        return groups;
    }

    private void initializeRootCard() {
        rootCardWebView = new WebView(this);
        rootCardWebView.setBackgroundColor(Color.TRANSPARENT);
        rootCardWebView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        rootCardWebView.setVerticalScrollBarEnabled(false);
        rootCardWebView.setHorizontalScrollBarEnabled(false);
        rootCardWebView.setFocusable(false);
        rootCardWebView.getSettings().setJavaScriptEnabled(true);
        rootCardWebView.getSettings().setDomStorageEnabled(false);
        rootCardWebView.addJavascriptInterface(new RootCardJavascriptBridge(), "AndroidRootChecker");
        rootCardWebView.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView view, String url) {
                rootCardPageReady = true;
                if (rootChecker != null) applyRootCardStatus(rootChecker.getLastStatus());
                if (rootCardSequencePending) playRootCardSequence();
            }
        });

        ViewGroup parent = (ViewGroup) timeoutSection.getParent();
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(168));
        params.setMargins(dp(16), 0, dp(16), 0);
        parent.setClipChildren(false);
        parent.setClipToPadding(false);
        View headerContainer = findViewById(R.id.spatial_header).getParent() instanceof View
            ? (View) findViewById(R.id.spatial_header).getParent() : null;
        int headerIndex = headerContainer != null ? parent.indexOfChild(headerContainer) : -1;
        int insertionIndex = headerIndex >= 0 ? headerIndex + 1 : 0;
        parent.addView(rootCardWebView, insertionIndex, params);
        rootCardWebView.loadUrl("file:///android_asset/root_conquered_card.html");

        bappsRootCardWebView = new WebView(this);
        bappsRootCardWebView.setBackgroundColor(Color.TRANSPARENT);
        bappsRootCardWebView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        bappsRootCardWebView.setVerticalScrollBarEnabled(false);
        bappsRootCardWebView.setHorizontalScrollBarEnabled(false);
        bappsRootCardWebView.setFocusable(false);
        bappsRootCardWebView.getSettings().setJavaScriptEnabled(true);
        bappsRootCardWebView.getSettings().setDomStorageEnabled(false);
        bappsRootCardWebView.addJavascriptInterface(new RootCardJavascriptBridge(), "AndroidRootChecker");
        bappsRootCardWebView.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView view, String url) {
                bappsRootCardPageReady = true;
                if (rootChecker != null) {
                    RootChecker.Status status = rootChecker.getLastStatus();
                    String js = "window.applyRootStatus && window.applyRootStatus("
                        + JSONObject.quote(status.state.name()) + ","
                        + JSONObject.quote(status.icon) + ","
                        + JSONObject.quote(status.title) + ","
                        + JSONObject.quote(status.subtitle) + ");";
                    bappsRootCardWebView.evaluateJavascript(js, null);
                    if (status.state == RootChecker.State.GRANTED)
                        bappsRootCardWebView.evaluateJavascript("window.playMagiskSequence && window.playMagiskSequence();", null);
                }
            }
        });
        LinearLayout.LayoutParams bappsParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(168));
        bappsParams.setMargins(0, 0, 0, dp(14));
        ((ViewGroup) blockpAppsContent).addView(bappsRootCardWebView, 0, bappsParams);
        bappsRootCardWebView.loadUrl("file:///android_asset/root_conquered_card.html");
    }

    private void applyRootCardStatus(@androidx.annotation.NonNull RootChecker.Status status) {
        if (rootCardWebView == null || !rootCardPageReady) {
            if (status.state == RootChecker.State.DISABLED) rootCardSequencePending = false;
            return;
        }
        String javascript = "window.applyRootStatus && window.applyRootStatus("
            + JSONObject.quote(status.state.name()) + ","
            + JSONObject.quote(status.icon) + ","
            + JSONObject.quote(status.title) + ","
            + JSONObject.quote(status.subtitle) + ");";
        rootCardWebView.evaluateJavascript(javascript, null);
        if (bappsRootCardWebView != null && bappsRootCardPageReady)
            bappsRootCardWebView.evaluateJavascript(javascript, null);
        if (status.state == RootChecker.State.GRANTED && rootCardSequencePending) {
            playRootCardSequence();
        } else if (status.state == RootChecker.State.DISABLED) {
            rootCardSequencePending = false;
        }
    }

    private final class RootCardJavascriptBridge {
        @JavascriptInterface
        public void recheck() {
            uiHandler.post(() -> {
                if (rootChecker != null && !isFinishing()) rootChecker.recheck();
            });
        }
    }

    private void playRootCardSequence() {
        if (rootCardWebView == null) return;
        if (rootChecker == null
                || rootChecker.getLastStatus().state != RootChecker.State.GRANTED) {
            rootCardSequencePending = rootChecker != null
                && rootChecker.getLastStatus().state == RootChecker.State.CHECKING;
            return;
        }
        rootCardSequencePending = true;
        if (!rootCardPageReady) return;
        rootCardSequencePending = false;
        rootCardWebView.evaluateJavascript(
            "window.playMagiskSequence && window.playMagiskSequence();", null);
    }

    private void disableSpatialClipping(View target) {
        View current = target;
        while (current != null) {
            if (current instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) current;
                group.setClipChildren(false);
                group.setClipToPadding(false);
                group.setClipToOutline(false);
            }
            ViewParent parent = current.getParent();
            current = parent instanceof View ? (View) parent : null;
        }
    }

    private void addSpatialGroup(List<List<View>> groups, View view) {
        List<View> group = new ArrayList<>(1);
        if (view != null) group.add(view);
        groups.add(group);
    }

    private void launchAddScriptAfterExit(Intent intent) {
        if (spatialNavigationPending) return;
        spatialNavigationPending = true;
        if (spatialAnimator == null) {
            addLogLauncher.launch(intent);
            overridePendingTransition(0, 0);
            return;
        }
        spatialAnimator.setTargets(collectSpatialTargets());
        spatialAnimator.playExit(null);
        // AddScriptActivity is translucent: start it over the still-running
        // home-screen exit so its sheet can rise while the background leaves.
        addLogLauncher.launch(intent);
        overridePendingTransition(0, 0);
    }

    static void beginReturnTransition() {
        MainActivity activity = activeInstance.get();
        if (activity == null || activity.isFinishing() || activity.spatialAnimator == null) return;
        activity.returnEntrancePending = true;
        activity.spatialNavigationPending = false;
        activity.spatialAnimator.setTargets(activity.collectSpatialTargets());
        activity.spatialAnimator.prepareInitialState();
        activity.useSpatialMiniCardEntrance = false;
        activity.playRootCardSequence();
        activity.spatialAnimator.playEntrance(null);
    }

    static void setUnderlyingSheetProgress(float progress) {
        MainActivity activity = activeInstance.get();
        if (activity == null) return;
        float p = Math.max(0f, Math.min(1f, progress));
        View screen = activity.findViewById(android.R.id.content);
        if (screen != null && screen.getWidth() > 0) {
            screen.setPivotX(screen.getWidth() * 0.5f);
            screen.setPivotY(0f);
            float bgScale = 1f - p * 0.032f;
            screen.setScaleX(bgScale);
            screen.setScaleY(bgScale);
            screen.setAlpha(1f - p * 0.34f);
        }
        View fab = activity.findViewById(R.id.fab_add);
        if (fab != null && (activity.spatialAnimator == null || !activity.spatialAnimator.isRunning())) {
            float fabScale = 1f - p * 0.14f;
            fab.setScaleX(fabScale);
            fab.setScaleY(fabScale);
            fab.setRotation(p * 45f);
            fab.setAlpha(Math.max(0f, 1f - p * 1.4f));
        }
    }

    @Override protected void onDestroy() {
        uiHandler.removeCallbacksAndMessages(null);
        if (spatialAnimator != null) spatialAnimator.cancel();
        if (deathMonitor != null) deathMonitor.stop();
        if (rootChecker != null) rootChecker.release();
        if (rootCardWebView != null) rootCardWebView.destroy();
        if (bappsRootCardWebView != null) bappsRootCardWebView.destroy();
        if (activeInstance.get() == this) {
            setUnderlyingSheetProgress(0f);
            activeInstance.clear();
        }
        super.onDestroy();
    }

    @Override public void onRemove(Script script, int position) {
        showTuiConfirmationDialog(
            getString(R.string.remove_log_title),
            getString(R.string.remove_log_message, script.name),
            0xFFF2B84B,
            getString(R.string.cancel),
            getString(R.string.remove),
            0xFFE06C75,
            () -> {
                int currentPosition = -1;
                for (int i = 0; i < scripts.size(); i++) {
                    if (scripts.get(i).id.equals(script.id)) {
                        currentPosition = i;
                        break;
                    }
                }
                if (currentPosition == -1) return;
                scripts.remove(currentPosition);
                repository.saveAll(scripts);
                if (deathMonitor != null) deathMonitor.updateScripts(scripts);
                adapter.notifyItemRemoved(currentPosition);
                refreshUi();
            });
    }


    @Override public void onEdit(Script script) {
        Intent intent = new Intent(this, AddScriptActivity.class);
        intent.putExtra(AddScriptActivity.EXTRA_EDIT_ID, script.id);
        intent.putExtra(AddScriptActivity.EXTRA_INITIAL_NAME, script.name);
        intent.putExtra(AddScriptActivity.EXTRA_INITIAL_URI, script.logUri);
        intent.putExtra(AddScriptActivity.EXTRA_INITIAL_FORMAT, script.format);
        int position = scripts.indexOf(script);
        RecyclerView.ViewHolder holder = position >= 0
            ? recyclerScripts.findViewHolderForAdapterPosition(position) : null;
        View anchor = holder != null ? holder.itemView : findViewById(R.id.fab_add);
        putMotionOrigin(intent, anchor);
        launchAddScriptAfterExit(intent);
    }

    private void putMotionOrigin(Intent intent, View anchor) {
        if (anchor == null) return;
        int[] location = new int[2];
        anchor.getLocationOnScreen(location);
        intent.putExtra(AddScriptActivity.EXTRA_MOTION_ORIGIN_X,
            location[0] + anchor.getWidth() / 2);
        intent.putExtra(AddScriptActivity.EXTRA_MOTION_ORIGIN_Y,
            location[1] + anchor.getHeight() / 2);
    }

    @Override public void onClean(Script script) {
        showTuiConfirmationDialog(
            getString(R.string.clean_log_title),
            getString(R.string.clean_log_message, script.name),
            0xFFF2B84B,
            getString(R.string.cancel),
            getString(R.string.clean),
            0xFFF2B84B,
            () -> {
                boolean ok = LogTailer.clear(this, script.logUri);
                Toast.makeText(this, ok ? R.string.clean_success : R.string.clean_failed, Toast.LENGTH_SHORT).show();
                adapter.notifyDataSetChanged();
            });
    }

    private void confirmCleanAll() {
        if (scripts.isEmpty()) {
            Toast.makeText(this, R.string.no_logs_to_clean, Toast.LENGTH_SHORT).show();
            return;
        }
        showTuiConfirmationDialog(
            getString(R.string.clean_all_title),
            getString(R.string.clean_all_message),
            0xFFE06C75,
            getString(R.string.cancel),
            getString(R.string.clean_all),
            0xFFE06C75,
            () -> {
                int cleared = 0;
                for (Script script : scripts) if (LogTailer.clear(this, script.logUri)) cleared++;
                adapter.notifyDataSetChanged();
                Toast.makeText(this, getString(R.string.clean_all_result, cleared, scripts.size()), Toast.LENGTH_LONG).show();
            });
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private GradientDrawable dialogShape(int fill, int stroke, float radiusDp) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(dp(radiusDp));
        shape.setStroke(dp(1), stroke);
        return shape;
    }

    private void showTuiConfirmationDialog(String title, String message, int iconColor,
                                           String cancelText, String confirmText,
                                           int confirmColor, Runnable onConfirm) {
        showTuiConfirmationDialog(title, message, iconColor, cancelText, confirmText,
            confirmColor, onConfirm, false);
    }

    private void showTuiConfirmationDialog(String title, String message, int iconColor,
                                           String cancelText, String confirmText,
                                           int confirmColor, Runnable onConfirm,
                                           boolean confirmFirst) {
        final Dialog dialog = new Dialog(this);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(18), dp(18), dp(16));
        card.setBackground(dialogShape(Color.rgb(12, 13, 16), 0xFF323846, 6f));
        card.setElevation(dp(16));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout iconFrame = new FrameLayout(this);
        LinearLayout.LayoutParams iconBox = new LinearLayout.LayoutParams(dp(22), dp(22));
        iconBox.setMarginEnd(dp(10));
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_alert_triangle);
        icon.setColorFilter(iconColor);
        FrameLayout.LayoutParams iconGlyph = new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER);
        iconFrame.addView(icon, iconGlyph);
        header.addView(iconFrame, iconBox);

        TextView titleView = new TextView(this);
        titleView.setText(title);
        titleView.setTextColor(0xFFD8DEE9);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14.5f);
        titleView.setTypeface(ResourcesCompat.getFont(this, R.font.jetbrains_mono_semibold));
        titleView.setLetterSpacing(-0.01f);
        titleView.setLineHeight(dp(22));
        header.addView(titleView, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(header, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView body = new TextView(this);
        body.setText(message);
        body.setTextColor(0xFF8B949E);
        body.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12.5f);
        body.setTypeface(ResourcesCompat.getFont(this, R.font.jetbrains_mono));
        body.setLineSpacing(0f, 1.30f);
        LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bodyParams.topMargin = dp(12);
        card.addView(body, bodyParams);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        LinearLayout.LayoutParams actionsParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        actionsParams.topMargin = dp(12);

        Button cancel = createDialogButton(cancelText, 0xFF8B949E,
            0xFF121418, 0xFF22262F);
        Button confirm = createDialogButton(confirmText, confirmColor,
            confirmColor == 0xFFE06C75 ? 0x1FE06C75 : 0x1FF2B84B,
            confirmColor == 0xFFE06C75 ? 0x61E06C75 : 0x59F2B84B);
        LinearLayout.LayoutParams cancelParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cancelParams.setMarginEnd(dp(10));
        if (confirmFirst) {
            actions.addView(confirm);
            cancelParams.setMarginStart(dp(10));
            cancelParams.setMarginEnd(0);
            actions.addView(cancel, cancelParams);
        } else {
            actions.addView(cancel, cancelParams);
            actions.addView(confirm);
        }
        card.addView(actions, actionsParams);

        dialog.setContentView(card);
        dialog.setCancelable(false);
        dialog.setCanceledOnTouchOutside(false);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams attributes = window.getAttributes();
            attributes.dimAmount = 0.32f;
            window.setAttributes(attributes);
            window.setGravity(Gravity.CENTER);
        }

        final boolean[] closing = {false};
        Runnable dismissWithAnimation = () -> {
            if (closing[0]) return;
            closing[0] = true;
            card.animate().cancel();
            card.animate().alpha(0f).translationY(dp(8)).scaleX(0.96f).scaleY(0.96f)
                .setDuration(300L)
                .setInterpolator(new PathInterpolator(0.45f, -0.18f, 0.75f, 0.95f))
                .setListener(new AnimatorListenerAdapter() {
                    @Override public void onAnimationEnd(Animator animation) {
                        dialog.dismiss();
                    }
                }).start();
        };
        dialog.setOnKeyListener((d, keyCode, event) -> {
            if (keyCode == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_UP) {
                dismissWithAnimation.run();
                return true;
            }
            return keyCode == KeyEvent.KEYCODE_BACK;
        });
        cancel.setOnClickListener(v -> dismissWithAnimation.run());
        confirm.setOnClickListener(v -> {
            if (closing[0]) return;
            closing[0] = true;
            card.animate().cancel();
            card.animate().alpha(0f).translationY(dp(8)).scaleX(0.96f).scaleY(0.96f)
                .setDuration(300L)
                .setInterpolator(new PathInterpolator(0.45f, -0.18f, 0.75f, 0.95f))
                .setListener(new AnimatorListenerAdapter() {
                    @Override public void onAnimationEnd(Animator animation) {
                        dialog.dismiss();
                        if (onConfirm != null && !isFinishing()) onConfirm.run();
                    }
                }).start();
        });

        card.setAlpha(0f);
        card.setTranslationY(dp(12));
        card.setScaleX(0.95f);
        card.setScaleY(0.95f);
        dialog.show();
        Window shownWindow = dialog.getWindow();
        if (shownWindow != null) {
            float screenWidthDp = getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density;
            shownWindow.setLayout(dp(Math.min(390f, screenWidthDp - 32f)),
                WindowManager.LayoutParams.WRAP_CONTENT);
        }
        card.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
            .setDuration(440L)
            .setInterpolator(new PathInterpolator(0.22f, 1.18f, 0.36f, 1f))
            .start();
    }

    private Button createDialogButton(String text, int textColor, int fillColor, int strokeColor) {
        Button button = new Button(this);
        button.setText(text);
        button.setTextColor(textColor);
        button.setAllCaps(false);
        button.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f);
        button.setTypeface(ResourcesCompat.getFont(this, R.font.jetbrains_mono_semibold));
        button.setIncludeFontPadding(false);
        button.setPadding(dp(12), dp(6), dp(12), dp(6));
        button.setMinHeight(0);
        button.setMinimumHeight(0);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setBackground(dialogShape(fillColor, strokeColor, 4f));
        return button;
    }

    private void refreshUi() {
        textSubtitle.setText(getString(R.string.subtitle_logs, scripts.size()));
        layoutEmpty.setVisibility(scripts.isEmpty() ? View.VISIBLE : View.GONE);
        renderTimeoutSection();
    }

    private void renderTimeoutSection() {
        reconcileMiniCards(availableScriptsContainer, false);
        reconcileMiniCards(configuredTimeoutsContainer, true);
        updateMiniCardSectionVisibility();
    }

    private void reconcileMiniCards(LinearLayout container, boolean configured) {
        Set<String> desiredIds = new HashSet<>();
        int desiredPosition = 0;
        int entryIndex = 0;
        int gradientIndex = 0;

        for (Script script : scripts) {
            if (configured && script.inactivityTimeoutMinutes <= 0) continue;
            desiredIds.add(script.id);

            View chip = findMiniCard(container, script.id);
            if (chip == null) {
                chip = createTimeoutChip(script, configured, gradientIndex);
                chip.setTag(script.id);
                container.addView(chip, Math.min(desiredPosition, container.getChildCount()));

                MiniCardSpring spring = new MiniCardSpring(chip, dp(14), 0f, !configured);
                miniCardSprings.put(chip, spring);
                if (useSpatialMiniCardEntrance) {
                    spring.setProgress(1f);
                } else {
                    spring.setProgress(0f);
                    spring.animateTo(1f, entryIndex * 55L, null);
                    entryIndex++;
                }
            } else {
                bindTimeoutChip(chip, script, configured, gradientIndex);
                MiniCardSpring spring = miniCardSprings.get(chip);
                if (spring != null && !spring.isHeadingTo(1f)) {
                    chip.setEnabled(true);
                    chip.setClickable(true);
                    spring.animateTo(1f, entryIndex * 55L, null);
                    entryIndex++;
                }
                int currentPosition = container.indexOfChild(chip);
                if (currentPosition != desiredPosition) {
                    container.removeView(chip);
                    container.addView(chip, Math.min(desiredPosition, container.getChildCount()));
                }
            }
            desiredPosition++;
            if (configured) gradientIndex++;
        }

        int exitIndex = 0;
        for (int i = 0; i < container.getChildCount(); i++) {
            View child = container.getChildAt(i);
            Object tag = child.getTag();
            String id = tag instanceof String ? (String) tag : null;
            if (id != null && desiredIds.contains(id)) continue;

            MiniCardSpring spring = miniCardSprings.get(child);
            if (spring == null || spring.isHeadingTo(0f)) continue;
            child.setEnabled(false);
            child.setClickable(false);
            final View exiting = child;
            spring.animateTo(0f, exitIndex * 45L, () -> {
                if (exiting.getParent() == container) container.removeView(exiting);
                miniCardSprings.remove(exiting);
                updateMiniCardSectionVisibility();
            });
            exitIndex++;
        }
    }

    private View findMiniCard(LinearLayout container, String scriptId) {
        for (int i = 0; i < container.getChildCount(); i++) {
            View child = container.getChildAt(i);
            if (scriptId.equals(child.getTag())) return child;
        }
        return null;
    }

    private void updateMiniCardSectionVisibility() {
        int configured = 0;
        for (Script script : scripts) {
            if (script.inactivityTimeoutMinutes > 0) configured++;
        }
        timeoutSection.setVisibility(
            scripts.isEmpty() && availableScriptsContainer.getChildCount() == 0
                ? View.GONE : View.VISIBLE);
        configuredTimeoutsSection.setVisibility(
            configured == 0 && configuredTimeoutsContainer.getChildCount() == 0
                ? View.GONE : View.VISIBLE);
    }

    private View createTimeoutChip(Script script, boolean configured, int gradientIndex) {
        LinearLayout chip = new LinearLayout(this);
        chip.setOrientation(configured ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setPadding(dp(configured ? 12 : 11), dp(configured ? 8 : 7), dp(configured ? 12 : 11), dp(configured ? 8 : 7));
        chip.setMinimumHeight(dp(configured ? 58 : 35));
        chip.setBackground(configured
            ? new TimeoutGradientDrawable(gradientIndex, getResources().getDisplayMetrics().density)
            : ContextCompat.getDrawable(this, R.drawable.bg_home_available_chip));
        chip.setClickable(true);
        chip.setFocusable(true);
        LinearLayout.LayoutParams chipParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        chipParams.setMarginEnd(dp(8));
        chip.setLayoutParams(chipParams);

        LinearLayout nameRow = new LinearLayout(this);
        nameRow.setOrientation(LinearLayout.HORIZONTAL);
        nameRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = new TextView(this);
        name.setTextColor(ContextCompat.getColor(this, R.color.home_text_primary));
        name.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12.5f);
        name.setLineHeight(dp(19));
        name.setTypeface(ResourcesCompat.getFont(this, configured ? R.font.jetbrains_mono_medium : R.font.jetbrains_mono));
        name.setMaxWidth(dp(150));
        name.setMaxLines(1);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        nameRow.addView(name);
        ImageView code = new ImageView(this);
        code.setImageResource(R.drawable.ic_code_small);
        code.setColorFilter(ContextCompat.getColor(this, R.color.home_text_muted));
        LinearLayout.LayoutParams codeParams = new LinearLayout.LayoutParams(dp(12), dp(12));
        codeParams.setMarginStart(dp(7));
        nameRow.addView(code, codeParams);
        chip.addView(nameRow);

        if (configured) {
            LinearLayout timeRow = new LinearLayout(this);
            timeRow.setOrientation(LinearLayout.HORIZONTAL);
            timeRow.setGravity(Gravity.CENTER_VERTICAL);
            timeRow.setPadding(0, dp(4), 0, 0);
            TextView time = new TextView(this);
            time.setTextColor(ContextCompat.getColor(this, R.color.home_accent_amber));
            time.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11.5f);
            time.setLineHeight(dp(17));
            time.setTypeface(ResourcesCompat.getFont(this, R.font.jetbrains_mono));
            timeRow.addView(time);
            ImageView clock = new ImageView(this);
            clock.setImageResource(R.drawable.ic_clock_small);
            LinearLayout.LayoutParams clockParams = new LinearLayout.LayoutParams(dp(12), dp(12));
            clockParams.setMarginStart(dp(6));
            clock.setColorFilter(ContextCompat.getColor(this, R.color.home_accent_amber));
            timeRow.addView(clock, clockParams);
            chip.addView(timeRow);
        }
        bindTimeoutChip(chip, script, configured, gradientIndex);
        return chip;
    }

    private void bindTimeoutChip(View chip, Script script, boolean configured, int gradientIndex) {
        chip.setBackground(configured
            ? new TimeoutGradientDrawable(gradientIndex, getResources().getDisplayMetrics().density)
            : ContextCompat.getDrawable(this, R.drawable.bg_home_available_chip));
        LinearLayout card = (LinearLayout) chip;
        LinearLayout nameRow = (LinearLayout) card.getChildAt(0);
        ((TextView) nameRow.getChildAt(0)).setText(script.name);
        if (configured && card.getChildCount() > 1) {
            LinearLayout timeRow = (LinearLayout) card.getChildAt(1);
            ((TextView) timeRow.getChildAt(0)).setText(
                getString(R.string.timeout_minutes_value, script.inactivityTimeoutMinutes));
        }
        chip.setOnClickListener(v -> showTimeoutDialog(script));
    }

    /**
     * Direct port of the reference HTML spring: semi-implicit Euler,
     * dt capped at 32 ms, mass 1, identical spring constants and thresholds.
     */
    private static final class MiniCardSpring implements Choreographer.FrameCallback {
        private final View view;
        private final float translateDistance;
        private final float blurRadius;
        private final float exitStiffness;
        private final float exitDamping;
        private final float enterStiffness;
        private final float enterDamping;
        private final Handler handler = new Handler(Looper.getMainLooper());
        private float value = 1f;
        private float velocity = 0f;
        private float target = 1f;
        private float scheduledTarget = 1f;
        private long lastFrameNanos;
        private boolean running;
        private Runnable delayedTarget;
        private Runnable onSettled;
        private long transitionGeneration;

        MiniCardSpring(View view, float translateDistance, float blurRadius,
                       boolean availableScriptsCard) {
            this.view = view;
            this.translateDistance = translateDistance;
            this.blurRadius = blurRadius;
            exitStiffness = availableScriptsCard ? 260f : 240f;
            exitDamping = availableScriptsCard ? 26f : 24f;
            enterStiffness = availableScriptsCard ? 300f : 280f;
            enterDamping = availableScriptsCard ? 19f : 18f;
        }

        void setProgress(float progress) {
            value = progress;
            velocity = 0f;
            applyVisuals();
        }

        boolean isHeadingTo(float candidate) {
            return scheduledTarget == candidate;
        }

        void animateTo(float nextTarget, long delayMillis, Runnable settled) {
            // Invalidate any pending transition and its completion callback immediately.
            // The current spring may keep moving during the stagger delay, but it must
            // never execute a callback belonging to a transition that has been superseded.
            final long generation = ++transitionGeneration;
            if (delayedTarget != null) {
                handler.removeCallbacks(delayedTarget);
                delayedTarget = null;
            }
            onSettled = null;
            scheduledTarget = nextTarget;

            Runnable begin = () -> {
                if (generation != transitionGeneration) return;
                delayedTarget = null;
                target = nextTarget;
                onSettled = settled;
                if (!running) {
                    running = true;
                    lastFrameNanos = 0L;
                    Choreographer.getInstance().postFrameCallback(this);
                }
            };
            if (delayMillis > 0L) {
                delayedTarget = begin;
                handler.postDelayed(begin, delayMillis);
            } else {
                begin.run();
            }
        }

        @Override public void doFrame(long frameTimeNanos) {
            if (!running) return;
            float dt = lastFrameNanos == 0L ? 0f
                : Math.min((frameTimeNanos - lastFrameNanos) / 1_000_000_000f, 0.032f);
            lastFrameNanos = frameTimeNanos;

            boolean entering = target > 0.5f;
            float stiffness = entering ? enterStiffness : exitStiffness;
            float damping = entering ? enterDamping : exitDamping;
            float force = -stiffness * (value - target) - damping * velocity;
            float acceleration = force; // mass = 1.0
            velocity += acceleration * dt;
            value += velocity * dt;
            applyVisuals();

            boolean settled = Math.abs(value - target) < 0.001f
                && Math.abs(velocity) < 0.005f;
            if (!settled) {
                Choreographer.getInstance().postFrameCallback(this);
                return;
            }

            value = target;
            velocity = 0f;
            running = false;
            lastFrameNanos = 0L;
            applyVisuals();
            if (target == 1f) {
                view.setScaleX(1f);
                view.setScaleY(1f);
                view.setTranslationY(0f);
                view.setAlpha(1f);
                if (Build.VERSION.SDK_INT >= 31) view.setRenderEffect(null);
            }
            Runnable callback = onSettled;
            onSettled = null;
            if (callback != null) callback.run();
        }

        private void applyVisuals() {
            float progress = Math.max(0f, value);
            float bounded = Math.min(1f, Math.max(0f, progress));
            float scale = 0.82f + progress * 0.18f;
            float translateY = (1f - bounded) * translateDistance;
            float alpha = bounded;
            float blur = (1f - bounded) * blurRadius;

            view.setScaleX(scale);
            view.setScaleY(scale);
            view.setTranslationY(translateY);
            view.setAlpha(alpha);
            if (Build.VERSION.SDK_INT >= 31) {
                // Blur disabled for both entry and exit to keep mini-card rendering clean.
                view.setRenderEffect(null);
            }
        }
    }

    private void showTimeoutDialog(Script script) {
        final Dialog dialog = new Dialog(this);
        final boolean[] closing = {false};
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(18), dp(18), dp(16));
        card.setBackground(dialogShape(0xFF0C0D10, 0xFF323846, 6f));
        card.setElevation(dp(16));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.TOP);
        FrameLayout iconFrame = new FrameLayout(this);
        LinearLayout.LayoutParams iconBox = new LinearLayout.LayoutParams(dp(22), dp(22));
        iconBox.setMarginEnd(dp(10));
        iconBox.topMargin = dp(1);
        ImageView clock = new ImageView(this);
        clock.setImageResource(R.drawable.ic_clock_small);
        clock.setColorFilter(0xFFF2B84B);
        iconFrame.addView(clock, new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
        header.addView(iconFrame, iconBox);

        TextView title = new TextView(this);
        title.setText(R.string.timeout_dialog_title);
        title.setTextColor(0xFFD8DEE9);
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14.5f);
        title.setTypeface(ResourcesCompat.getFont(this, R.font.jetbrains_mono_semibold));
        title.setLetterSpacing(-0.01f);
        title.setLineHeight(dp(20));
        header.addView(title, new LinearLayout.LayoutParams(0,
            LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(header);

        TextView message = new TextView(this);
        message.setText(R.string.timeout_dialog_message);
        message.setTextColor(0xFF8B949E);
        message.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12.5f);
        message.setTypeface(ResourcesCompat.getFont(this, R.font.jetbrains_mono));
        message.setLineSpacing(0f, 1.55f);
        LinearLayout.LayoutParams messageParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        messageParams.topMargin = dp(13);
        card.addView(message, messageParams);

        EditText minutes = new EditText(this);
        minutes.setSingleLine(true);
        minutes.setInputType(InputType.TYPE_CLASS_NUMBER);
        minutes.setFilters(new android.text.InputFilter[]{
            new android.text.InputFilter.LengthFilter(4)
        });
        minutes.setText(script.inactivityTimeoutMinutes > 0
            ? String.valueOf(script.inactivityTimeoutMinutes) : "15");
        minutes.setTextColor(0xFFD8DEE9);
        minutes.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13.5f);
        minutes.setTypeface(ResourcesCompat.getFont(this, R.font.jetbrains_mono_medium));
        minutes.setPadding(dp(12), dp(10), dp(12), dp(10));
        minutes.setBackground(dialogShape(0xFF121418, 0xFF22262F, 4f));
        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        inputParams.topMargin = dp(13);
        card.addView(minutes, inputParams);

        LinearLayout presets = new LinearLayout(this);
        presets.setOrientation(LinearLayout.HORIZONTAL);
        presets.setGravity(Gravity.CENTER_VERTICAL);
        int[] values = {1, 3, 6, 10, 15};
        TextView[] chips = new TextView[values.length];
        Runnable syncChips = () -> {
            int selected = -1;
            try { selected = Integer.parseInt(minutes.getText().toString().trim()); }
            catch (Exception ignored) {}
            for (int i = 0; i < values.length; i++) {
                boolean active = values[i] == selected;
                chips[i].setTextColor(active ? 0xFFF2B84B : 0xFF8B949E);
                chips[i].setTypeface(ResourcesCompat.getFont(this,
                    active ? R.font.jetbrains_mono_semibold : R.font.jetbrains_mono_medium));
                GradientDrawable chipBg = new GradientDrawable();
                chipBg.setColor(active ? 0x1FF2B84B : 0xFF121418);
                chipBg.setCornerRadius(dp(4));
                chipBg.setStroke(dp(1), active ? 0x73F2B84B : 0xFF22262F);
                chips[i].setBackground(chipBg);
                chips[i].setSelected(active);
            }
        };
        for (int i = 0; i < values.length; i++) {
            final int presetValue = values[i];
            TextView chip = new TextView(this);
            chips[i] = chip;
            chip.setText(presetValue + "m");
            chip.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f);
            chip.setTypeface(ResourcesCompat.getFont(this, R.font.jetbrains_mono_medium));
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(10), dp(6), dp(10), dp(6));
            chip.setOnClickListener(v -> {
                if (closing[0] || !dialog.isShowing()) return;
                minutes.setText(String.valueOf(presetValue));
                minutes.setSelection(minutes.length());
                syncChips.run();
            });
            LinearLayout.LayoutParams chipParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) chipParams.setMarginStart(dp(8));
            presets.addView(chip, chipParams);
        }
        LinearLayout.LayoutParams presetsParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        presetsParams.topMargin = dp(13);
        card.addView(presets, presetsParams);

        minutes.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                syncChips.run();
                minutes.setBackground(dialogShape(
                    minutes.hasFocus() ? 0xFF171A20 : 0xFF121418,
                    minutes.hasFocus() ? 0xFFF2B84B : 0xFF22262F, 4f));
            }
            @Override public void afterTextChanged(android.text.Editable s) {}
        });
        minutes.setOnFocusChangeListener((v, hasFocus) -> {
            minutes.setBackground(dialogShape(hasFocus ? 0xFF171A20 : 0xFF121418,
                hasFocus ? 0xFFF2B84B : 0xFF22262F, 4f));
        });
        syncChips.run();

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        LinearLayout.LayoutParams actionsParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        actionsParams.topMargin = dp(17);
        Button cancel = createDialogButton(getString(R.string.cancel),
            0xFF8B949E, 0xFF121418, 0xFF22262F);
        Button save = createDialogButton(getString(R.string.save_timeout),
            0xFFF2B84B, 0x1FF2B84B, 0x59F2B84B);
        LinearLayout.LayoutParams cancelParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cancelParams.setMarginEnd(dp(10));
        actions.addView(cancel, cancelParams);
        actions.addView(save);
        card.addView(actions, actionsParams);

        dialog.setContentView(card);
        dialog.setCancelable(false);
        dialog.setCanceledOnTouchOutside(false);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams attributes = window.getAttributes();
            attributes.dimAmount = 0.32f;
            window.setAttributes(attributes);
            window.setGravity(Gravity.CENTER);
        }

        Runnable dismissWithAnimation = () -> {
            if (closing[0]) return;
            closing[0] = true;
            card.animate().cancel();
            card.animate().alpha(0f).translationY(dp(8)).scaleX(0.96f).scaleY(0.96f)
                .setDuration(280L)
                .setInterpolator(new PathInterpolator(0.45f, -0.18f, 0.75f, 0.95f))
                .setListener(new AnimatorListenerAdapter() {
                    @Override public void onAnimationEnd(Animator animation) {
                        dialog.dismiss();
                    }
                }).start();
        };
        dialog.setOnKeyListener((d, keyCode, event) -> {
            if (keyCode == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_UP) {
                dismissWithAnimation.run();
                return true;
            }
            return keyCode == KeyEvent.KEYCODE_BACK;
        });
        cancel.setOnClickListener(v -> dismissWithAnimation.run());
        save.setOnClickListener(v -> {
            if (closing[0]) return;
            String raw = minutes.getText().toString().trim();
            int value;
            try { value = Integer.parseInt(raw); }
            catch (Exception e) { value = 0; }
            if (value <= 0 || value > 9999) {
                minutes.setError(getString(R.string.timeout_invalid));
                return;
            }
            final int savedValue = value;
            closing[0] = true;
            card.animate().cancel();
            card.animate().alpha(0f).translationY(dp(8)).scaleX(0.96f).scaleY(0.96f)
                .setDuration(280L)
                .setInterpolator(new PathInterpolator(0.45f, -0.18f, 0.75f, 0.95f))
                .setListener(new AnimatorListenerAdapter() {
                    @Override public void onAnimationEnd(Animator animation) {
                        dialog.dismiss();
                        if (isFinishing()) return;
                        script.inactivityTimeoutMinutes = savedValue;
                        repository.saveAll(scripts);
                        requestNotificationPermissionIfNeeded();
                        if (deathMonitor != null) deathMonitor.updateScripts(scripts);
                        adapter.notifyDataSetChanged();
                        renderTimeoutSection();
                        Toast.makeText(MainActivity.this, R.string.timeout_saved,
                            Toast.LENGTH_SHORT).show();
                    }
                }).start();
        });

        card.setAlpha(0f);
        card.setTranslationY(dp(12));
        card.setScaleX(0.95f);
        card.setScaleY(0.95f);
        dialog.show();
        Window shownWindow = dialog.getWindow();
        if (shownWindow != null) {
            float screenWidthDp = getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density;
            shownWindow.setLayout(dp(Math.min(390f, screenWidthDp - 32f)),
                WindowManager.LayoutParams.WRAP_CONTENT);
        }
        card.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
            .setDuration(420L)
            .setInterpolator(new PathInterpolator(0.22f, 1.18f, 0.36f, 1f))
            .start();
    }
    private static final class ModalToggle extends View {
        interface Listener { void onChanged(boolean checked); }
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF track = new RectF();
        private final float density;
        private boolean checked;
        private float position;
        private ValueAnimator animator;
        private Listener listener;
        ModalToggle(android.content.Context context) {
            super(context);
            density = getResources().getDisplayMetrics().density;
            setClickable(true);
            setFocusable(true);
            setOnClickListener(v -> {
                checked = !checked;
                animateTo(checked ? 1f : 0f);
                if (listener != null) listener.onChanged(checked);
            });
        }
        void setOnCheckedChangeListener(Listener value) { listener = value; }
        void setChecked(boolean value, boolean animate) {
            checked = value;
            if (animate) animateTo(value ? 1f : 0f);
            else { position = value ? 1f : 0f; invalidate(); }
        }
        private void animateTo(float target) {
            if (animator != null) animator.cancel();
            animator = ValueAnimator.ofFloat(position, target);
            animator.setDuration(170L);
            animator.addUpdateListener(a -> {
                position = (float) a.getAnimatedValue();
                invalidate();
            });
            animator.start();
        }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float trackW = 34f * density, trackH = 18f * density;
            float left = (getWidth() - trackW) / 2f;
            float top = (getHeight() - trackH) / 2f;
            track.set(left, top, left + trackW, top + trackH);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(checked ? 0x665B4826 : 0xFF292D35);
            canvas.drawRoundRect(track, trackH / 2f, trackH / 2f, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1f * density);
            paint.setColor(checked ? 0x99F2B84B : 0xFF3A414D);
            canvas.drawRoundRect(track, trackH / 2f, trackH / 2f, paint);
            paint.setStyle(Paint.Style.FILL);
            float radius = 6.5f * density;
            float cx = left + radius + 2f * density
                + position * (trackW - 2f * (radius + 2f * density));
            paint.setColor(checked ? 0xFFF2B84B : 0xFF77808E);
            canvas.drawCircle(cx, top + trackH / 2f, radius, paint);
        }
        @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            setMeasuredDimension((int) (38f * density), (int) (26f * density));
        }
    }


}