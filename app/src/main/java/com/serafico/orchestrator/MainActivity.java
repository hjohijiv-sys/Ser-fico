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
    private BlockpAppAdapter blockpAppAdapter;
    private TextView blockpSelectionCount;
    private final List<BlockpAppAdapter.AppEntry> installedBlockpApps = new ArrayList<>();
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private RootChecker rootChecker;
    private RootChecker.Status rootStatus;
    private ScriptDeathMonitor deathMonitor;
    private boolean spatialNavigationPending;
    private static final String DEAD_NOTIFICATION_CHANNEL = "script_dead";
    private static final int NOTIFICATION_PERMISSION_REQUEST = 7401;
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
        PressFeedback.attach(findViewById(R.id.button_clean_all));
        PressFeedback.attach(findViewById(R.id.fab_add));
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
        rootChecker.setListener(status -> rootStatus = status);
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
        outgoing.setVisibility(View.GONE);
        incoming.animate().alpha(1f).setDuration(160L)
            .setInterpolator(new PathInterpolator(.16f, 1f, .3f, 1f)).start();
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
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(18), dp(18), dp(18));
        card.setBackground(dialogShape(0xFF262626, 0x14FFFFFF, 24f));
        card.setElevation(dp(16));

        LinearLayout appHeader = new LinearLayout(this);
        appHeader.setOrientation(LinearLayout.HORIZONTAL);
        appHeader.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout iconFrame = new FrameLayout(this);
        iconFrame.setBackground(dialogShape(0xFF323232, 0x14FFFFFF, 14f));
        ImageView appIcon = new ImageView(this);
        appIcon.setImageDrawable(entry.icon);
        appIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iconFrame.addView(appIcon,
            new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER));
        LinearLayout.LayoutParams iconParams =
            new LinearLayout.LayoutParams(dp(48), dp(48));
        iconParams.setMarginEnd(dp(12));
        appHeader.addView(iconFrame, iconParams);

        LinearLayout appDetails = new LinearLayout(this);
        appDetails.setOrientation(LinearLayout.VERTICAL);
        appDetails.setGravity(Gravity.CENTER_VERTICAL);
        appHeader.addView(appDetails, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView appName = new TextView(this);
        appName.setText(entry.label);
        appName.setTextColor(0xFFECECEC);
        appName.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f);
        appName.setTypeface(interTypeface(500));
        appName.setSingleLine(true);
        appName.setEllipsize(android.text.TextUtils.TruncateAt.END);
        appDetails.addView(appName);

        TextView packageName = new TextView(this);
        packageName.setText(entry.packageName);
        packageName.setTextColor(0xFF9A9A9A);
        packageName.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 10f);
        packageName.setTypeface(interTypeface(400));
        packageName.setSingleLine(true);
        packageName.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams packageParams =
            new LinearLayout.LayoutParams(-1, -2);
        packageParams.topMargin = dp(5);
        appDetails.addView(packageName, packageParams);
        card.addView(appHeader);

        Button hideButton = createDialogButton("Hide",
            0xFF121212, 0xFFFFFFFF, 0xFFFFFFFF);
        LinearLayout.LayoutParams hideParams =
            new LinearLayout.LayoutParams(-1, dp(42));
        hideParams.topMargin = dp(18);
        card.addView(hideButton, hideParams);

        dialog.setContentView(card);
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
        card.setTranslationY(dp(10));
        card.setScaleX(0.97f);
        card.setScaleY(0.97f);
        dialog.show();
        Window shownWindow = dialog.getWindow();
        if (shownWindow != null) {
            float screenWidthDp = getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density;
            shownWindow.setLayout(dp(Math.min(390f, screenWidthDp - 40f)),
                WindowManager.LayoutParams.WRAP_CONTENT);
        }
        card.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
            .setDuration(220L)
            .setInterpolator(new PathInterpolator(.16f, 1f, .3f, 1f))
            .start();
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
        addBlockpFilter(row, "All", -1, 0xFFB8CBE4, R.drawable.ic_blockp_filter_all, true);
        addBlockpFilter(row, "System", BlockpAppAdapter.SOURCE_SYSTEM, 0xFFB8CBE4, R.drawable.ic_blockp_source_system, false);
        addBlockpFilter(row, "Sideload", BlockpAppAdapter.SOURCE_SIDELOAD, 0xFFE0A965, R.drawable.ic_blockp_source_sideload, false);
        addBlockpFilter(row, "Play Store", BlockpAppAdapter.SOURCE_PLAY_STORE, 0xFF6BBF8A, R.drawable.ic_blockp_source_playstore, false);
    }

    private int blockpSelectedFilter = BlockpAppAdapter.FILTER_ALL;
    private void addBlockpFilter(LinearLayout row, String label, int filter, int color, int iconRes, boolean selected) {
        LinearLayout chip = new LinearLayout(this);
        chip.setOrientation(LinearLayout.HORIZONTAL);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(dp(6), dp(8), dp(6), dp(8));
        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(color);
        chip.addView(icon, new LinearLayout.LayoutParams(dp(12), dp(12)));
        TextView text = new TextView(this);
        text.setText(label);
        text.setTextColor(color);
        text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 8.5f);
        text.setTypeface(ResourcesCompat.getFont(this, R.font.inter_variable));
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(-2, -2);
        textLp.setMarginStart(dp(4));
        chip.addView(text, textLp);
        GradientDrawable background = new GradientDrawable();
        background.setColor(selected ? 0xFF1C1C1C : 0xFF1C1C1C);
        background.setCornerRadius(dp(8));
        background.setStroke(dp(1), selected ? color & 0x99FFFFFF : 0x14FFFFFF);
        chip.setBackground(background);
        chip.setClickable(true);
        chip.setFocusable(true);
        chip.setOnClickListener(v -> {
            blockpSelectedFilter = filter;
            blockpAppAdapter.setSourceFilter(filter);
            refreshBlockpFilterStyles(row);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(40), 1f);
        if (row.getChildCount() > 0) lp.setMarginStart(dp(4));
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
            int displayColor = selected ? 0xFFB8CBE4 : categoryColor;
            GradientDrawable background = new GradientDrawable();
            background.setColor(selected ? 0xFF242B35 : 0xFF1C1C1C);
            background.setCornerRadius(dp(8));
            background.setStroke(dp(1), selected ? 0xFFB8CBE4 : 0x14FFFFFF);
            child.setBackground(background);
            child.setAlpha(1f);
            ImageView icon = (ImageView) ((LinearLayout) child).getChildAt(0);
            TextView label = (TextView) ((LinearLayout) child).getChildAt(1);
            icon.setColorFilter(displayColor);
            label.setTextColor(displayColor);
            label.setTypeface(ResourcesCompat.getFont(this,
                selected ? R.font.inter_variable : R.font.inter_variable));
        }
    }

    private void renderRecentBlockpApps() {
        if (blockpRecentContainer == null) return;
        blockpRecentContainer.removeAllViews();
        String stored = getSharedPreferences("blockp_app_searches", MODE_PRIVATE).getString("recent_packages", "");
        if (stored.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("Your searched apps will appear here");
            empty.setTextColor(getColor(R.color.obsidian_text_muted));
            empty.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 10.5f);
            empty.setTypeface(ResourcesCompat.getFont(this, R.font.inter_variable));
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
            card.setPadding(dp(13), dp(10), dp(14), dp(10));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xFF1C1C1C);
            bg.setCornerRadius(dp(18));
            bg.setStroke(dp(1), 0x14FFFFFF);
            card.setBackground(bg);
            FrameLayout iconFrame = new FrameLayout(this);
            GradientDrawable iconBg = new GradientDrawable();
            iconBg.setColor(0xFF262626);
            iconBg.setCornerRadius(dp(14));
            iconBg.setStroke(dp(1), 0x14FFFFFF);
            iconFrame.setBackground(iconBg);
            ImageView appIcon = new ImageView(this);
            appIcon.setImageDrawable(entry.icon);
            appIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iconFrame.addView(appIcon, new FrameLayout.LayoutParams(dp(31), dp(31), Gravity.CENTER));
            card.addView(iconFrame, new LinearLayout.LayoutParams(dp(44), dp(44)));
            LinearLayout textColumn = new LinearLayout(this);
            textColumn.setOrientation(LinearLayout.VERTICAL);
            textColumn.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams textColumnLp = new LinearLayout.LayoutParams(dp(116), -2);
            textColumnLp.setMarginStart(dp(10));
            card.addView(textColumn, textColumnLp);
            TextView name = new TextView(this);
            name.setText(entry.label);
            name.setTextColor(getColor(R.color.obsidian_text_primary));
            name.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11f);
            name.setTypeface(ResourcesCompat.getFont(this, R.font.inter_variable));
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            textColumn.addView(name);
            int sourceColor = entry.source == BlockpAppAdapter.SOURCE_SYSTEM ? 0xFFB8CBE4
                : entry.source == BlockpAppAdapter.SOURCE_PLAY_STORE ? 0xFF6BBF8A : 0xFFB8CBE4;
            TextView source = new TextView(this);
            source.setText(entry.source == BlockpAppAdapter.SOURCE_SYSTEM ? "SYSTEM"
                : entry.source == BlockpAppAdapter.SOURCE_PLAY_STORE ? "PLAY STORE" : "SIDELOAD");
            source.setTextColor(sourceColor);
            source.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 8.5f);
            source.setTypeface(ResourcesCompat.getFont(this, R.font.inter_variable));
            LinearLayout.LayoutParams sourceLp = new LinearLayout.LayoutParams(-2, -2);
            sourceLp.topMargin = dp(7);
            textColumn.addView(source, sourceLp);
            card.setClickable(true);
            card.setFocusable(true);
            card.setOnClickListener(v -> showBlockpAppDialog(entry));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.setMarginEnd(dp(10));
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
            ? R.color.obsidian_text_accent : R.color.obsidian_text_secondary));
        blockpBappsTab.setTextColor(getColor(apps
            ? R.color.obsidian_text_secondary : R.color.obsidian_text_accent));
        blockpAppsTab.setTypeface(ResourcesCompat.getFont(this,
            apps ? R.font.inter_variable : R.font.inter_variable));
        blockpBappsTab.setTypeface(ResourcesCompat.getFont(this,
            apps ? R.font.inter_variable : R.font.inter_variable));
        View from = apps ? blockpBappsContent : blockpAppsContent;
        View to = apps ? blockpAppsContent : blockpBappsContent;
        from.animate().cancel();
        to.animate().cancel();
        to.setVisibility(View.VISIBLE);
        to.setAlpha(0f);
        to.setTranslationY(dp(3));
        from.animate().alpha(0f).translationY(dp(-2)).setDuration(140L)
            .withEndAction(() -> from.setVisibility(View.GONE)).start();
        to.animate().alpha(1f).translationY(0f).setDuration(180L)
            .setInterpolator(new PathInterpolator(.2f, .8f, .2f, 1f)).start();
    }

    @Override protected void onResume() {
        super.onResume();
        spatialNavigationPending = false;
    }

    @Override public void onBackPressed() {
        super.onBackPressed();
    }

    private void launchAddScriptAfterExit(Intent intent) {
        if (spatialNavigationPending) return;
        spatialNavigationPending = true;
        addLogLauncher.launch(intent);
        overridePendingTransition(0, 0);
    }

    static void beginReturnTransition() {
        MainActivity activity = activeInstance.get();
        if (activity != null && !activity.isFinishing()) {
            activity.spatialNavigationPending = false;
        }
    }

    static void setUnderlyingSheetProgress(float progress) {
        MainActivity activity = activeInstance.get();
        if (activity == null) return;
        float p = Math.max(0f, Math.min(1f, progress));
        View screen = activity.findViewById(android.R.id.content);
        if (screen != null) screen.setAlpha(1f - p * 0.10f);
        View fab = activity.findViewById(R.id.fab_add);
        if (fab != null) fab.setAlpha(1f - p * 0.12f);
    }

    @Override protected void onDestroy() {
        uiHandler.removeCallbacksAndMessages(null);
        if (deathMonitor != null) deathMonitor.stop();
        if (rootChecker != null) rootChecker.release();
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
            0xFFE0A965,
            getString(R.string.cancel),
            getString(R.string.remove),
            0xFFE06C65,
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
            0xFFE0A965,
            getString(R.string.cancel),
            getString(R.string.clean),
            0xFFE0A965,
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
            0xFFE06C65,
            getString(R.string.cancel),
            getString(R.string.clean_all),
            0xFFE06C65,
            () -> {
                int cleared = 0;
                for (Script script : scripts) if (LogTailer.clear(this, script.logUri)) cleared++;
                adapter.notifyDataSetChanged();
                Toast.makeText(this, getString(R.string.clean_all_result, cleared, scripts.size()), Toast.LENGTH_LONG).show();
            });
    }

    private android.graphics.Typeface interTypeface(int weight) {
        android.graphics.Typeface base = ResourcesCompat.getFont(this, R.font.inter_variable);
        if (Build.VERSION.SDK_INT >= 28) return android.graphics.Typeface.create(base, weight, false);
        return android.graphics.Typeface.create(base,
            weight >= 600 ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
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
        card.setBackground(dialogShape(0xFF262626, 0x14FFFFFF, 24f));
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
        titleView.setTextColor(0xFFECECEC);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f);
        titleView.setTypeface(interTypeface(600));
        titleView.setLetterSpacing(-0.01f);
        titleView.setLineHeight(dp(21));
        header.addView(titleView, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(header, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView body = new TextView(this);
        body.setText(message);
        body.setTextColor(0xFF9A9A9A);
        body.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f);
        body.setTypeface(interTypeface(400));
        body.setLineSpacing(0f, 1.5f);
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

        Button cancel = createDialogButton(cancelText, 0xFFECECEC,
            0xFF323232, 0x14FFFFFF);
        Button confirm = createDialogButton(confirmText, confirmColor,
            confirmColor == 0xFFE06C65 ? 0x26E06C65 : 0xFF242B35,
            confirmColor == 0xFFE06C65 ? 0x4DE06C65 : 0x2982A5D2);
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
                .setDuration(220L)
                .setInterpolator(new PathInterpolator(.16f, 1f, .3f, 1f))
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
                .setDuration(220L)
                .setInterpolator(new PathInterpolator(.16f, 1f, .3f, 1f))
                .setListener(new AnimatorListenerAdapter() {
                    @Override public void onAnimationEnd(Animator animation) {
                        dialog.dismiss();
                        if (onConfirm != null && !isFinishing()) onConfirm.run();
                    }
                }).start();
        });

        card.setAlpha(0f);
        card.setTranslationY(dp(12));
        card.setScaleX(0.94f);
        card.setScaleY(0.94f);
        dialog.show();
        Window shownWindow = dialog.getWindow();
        if (shownWindow != null) {
            float screenWidthDp = getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density;
            shownWindow.setLayout(dp(Math.min(390f, screenWidthDp - 32f)),
                WindowManager.LayoutParams.WRAP_CONTENT);
        }
        card.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
            .setDuration(280L)
            .setInterpolator(new PathInterpolator(.22f, 1f, .36f, 1f))
            .start();
    }

    private Button createDialogButton(String text, int textColor, int fillColor, int strokeColor) {
        Button button = new Button(this);
        button.setText(text);
        button.setTextColor(textColor);
        button.setAllCaps(false);
        button.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f);
        button.setTypeface(interTypeface(500));
        button.setIncludeFontPadding(false);
        button.setPadding(dp(12), dp(6), dp(12), dp(6));
        button.setMinHeight(0);
        button.setMinimumHeight(0);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setBackground(dialogShape(fillColor, strokeColor, 9999f));
        PressFeedback.attach(button);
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
        int gradientIndex = 0;

        for (Script script : scripts) {
            if (configured && script.inactivityTimeoutMinutes <= 0) continue;
            desiredIds.add(script.id);

            View chip = findMiniCard(container, script.id);
            if (chip == null) {
                chip = createTimeoutChip(script, configured, gradientIndex);
                chip.setTag(script.id);
                chip.setAlpha(0f);
                chip.setTranslationY(dp(6));
                container.addView(chip, Math.min(desiredPosition, container.getChildCount()));
                chip.animate().alpha(1f).translationY(0f).setDuration(160L)
                    .setInterpolator(new PathInterpolator(.16f, 1f, .3f, 1f)).start();
            } else {
                chip.animate().cancel();
                chip.setEnabled(true);
                chip.setClickable(true);
                bindTimeoutChip(chip, script, configured, gradientIndex);
                int currentPosition = container.indexOfChild(chip);
                if (currentPosition != desiredPosition) {
                    container.removeView(chip);
                    container.addView(chip, Math.min(desiredPosition, container.getChildCount()));
                }
            }
            desiredPosition++;
            if (configured) gradientIndex++;
        }

        for (int i = 0; i < container.getChildCount(); i++) {
            View child = container.getChildAt(i);
            Object tag = child.getTag();
            String id = tag instanceof String ? (String) tag : null;
            if (id != null && desiredIds.contains(id)) continue;
            if (!child.isEnabled()) continue;
            child.setEnabled(false);
            child.setClickable(false);
            child.animate().cancel();
            child.animate().alpha(0f).translationY(-dp(4)).setDuration(130L)
                .setInterpolator(new PathInterpolator(.16f, 1f, .3f, 1f))
                .withEndAction(() -> {
                    if (child.getParent() == container) container.removeView(child);
                    updateMiniCardSectionVisibility();
                }).start();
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
        chip.setBackground(ContextCompat.getDrawable(this, R.drawable.bg_obsidian_chip));
        chip.setClickable(true);
        chip.setFocusable(true);
        PressFeedback.attach(chip);
        LinearLayout.LayoutParams chipParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        chipParams.setMarginEnd(dp(8));
        chip.setLayoutParams(chipParams);

        LinearLayout nameRow = new LinearLayout(this);
        nameRow.setOrientation(LinearLayout.HORIZONTAL);
        nameRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = new TextView(this);
        name.setTextColor(ContextCompat.getColor(this, R.color.obsidian_text_primary));
        name.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f);
        name.setLineHeight(dp(19));
        name.setTypeface(interTypeface(400));
        name.setMaxWidth(dp(150));
        name.setMaxLines(1);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        nameRow.addView(name);
        ImageView code = new ImageView(this);
        code.setImageResource(R.drawable.ic_code_small);
        code.setColorFilter(ContextCompat.getColor(this, R.color.obsidian_text_muted));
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
            time.setTextColor(ContextCompat.getColor(this, R.color.obsidian_text_accent));
            time.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11f);
            time.setLineHeight(dp(17));
            time.setTypeface(interTypeface(400));
            timeRow.addView(time);
            ImageView clock = new ImageView(this);
            clock.setImageResource(R.drawable.ic_clock_small);
            LinearLayout.LayoutParams clockParams = new LinearLayout.LayoutParams(dp(12), dp(12));
            clockParams.setMarginStart(dp(6));
            clock.setColorFilter(ContextCompat.getColor(this, R.color.obsidian_text_accent));
            timeRow.addView(clock, clockParams);
            chip.addView(timeRow);
        }
        bindTimeoutChip(chip, script, configured, gradientIndex);
        return chip;
    }

    private void bindTimeoutChip(View chip, Script script, boolean configured, int gradientIndex) {
        chip.setBackground(ContextCompat.getDrawable(this, R.drawable.bg_obsidian_chip));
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

    private void showTimeoutDialog(Script script) {
        final Dialog dialog = new Dialog(this);
        final boolean[] closing = {false};
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(18), dp(18), dp(16));
        card.setBackground(dialogShape(0xFF262626, 0x14FFFFFF, 24f));
        card.setElevation(dp(16));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.TOP);
        ImageView clock = new ImageView(this);
        clock.setImageResource(R.drawable.ic_clock_small);
        clock.setColorFilter(0xFFFFFFFF);
        LinearLayout.LayoutParams clockParams = new LinearLayout.LayoutParams(dp(18), dp(18));
        clockParams.setMarginEnd(dp(10));
        clockParams.topMargin = dp(2);
        header.addView(clock, clockParams);

        TextView title = new TextView(this);
        title.setText(R.string.timeout_dialog_title);
        title.setTextColor(0xFFECECEC);
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f);
        title.setTypeface(interTypeface(600));
        title.setLineHeight(dp(21));
        header.addView(title, new LinearLayout.LayoutParams(0,
            LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(header);

        TextView message = new TextView(this);
        message.setText(R.string.timeout_dialog_message);
        message.setTextColor(0xFF9A9A9A);
        message.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f);
        message.setTypeface(interTypeface(400));
        message.setLineSpacing(0f, 1.5f);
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
        minutes.setTextColor(0xFFECECEC);
        minutes.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f);
        minutes.setTypeface(interTypeface(400));
        minutes.setPadding(dp(12), dp(10), dp(12), dp(10));
        minutes.setBackground(dialogShape(0xFF121212, 0x2EFFFFFF, 14f));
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
                chips[i].setTextColor(active ? 0xFFB8CBE4 : 0xFF9A9A9A);
                chips[i].setTypeface(interTypeface(500));
                GradientDrawable chipBg = new GradientDrawable();
                chipBg.setColor(active ? 0xFF242B35 : 0xFF1C1C1C);
                chipBg.setCornerRadius(dp(8));
                chipBg.setStroke(dp(1), active ? 0x2982A5D2 : 0x14FFFFFF);
                chips[i].setBackground(chipBg);
                chips[i].setSelected(active);
            }
        };
        for (int i = 0; i < values.length; i++) {
            final int presetValue = values[i];
            TextView chip = new TextView(this);
            chips[i] = chip;
            chip.setText(presetValue + "m");
            chip.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f);
            chip.setTypeface(interTypeface(500));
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

        Runnable updateInputBackground = () -> minutes.setBackground(dialogShape(
            minutes.hasFocus() ? 0xFF262626 : 0xFF121212, 0x2EFFFFFF, 14f));
        minutes.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                syncChips.run();
                updateInputBackground.run();
            }
            @Override public void afterTextChanged(android.text.Editable s) {}
        });
        minutes.setOnFocusChangeListener((v, hasFocus) -> updateInputBackground.run());
        syncChips.run();

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        LinearLayout.LayoutParams actionsParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        actionsParams.topMargin = dp(17);
        Button cancel = createDialogButton(getString(R.string.cancel),
            0xFFECECEC, 0xFF323232, 0x14FFFFFF);
        Button save = createDialogButton(getString(R.string.save_timeout),
            0xFF121212, 0xFFFFFFFF, 0xFFFFFFFF);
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
                .setDuration(200L)
                .setInterpolator(new PathInterpolator(.16f, 1f, .3f, 1f))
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
                .setDuration(200L)
                .setInterpolator(new PathInterpolator(.16f, 1f, .3f, 1f))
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
        card.setScaleX(0.94f);
        card.setScaleY(0.94f);
        dialog.show();
        Window shownWindow = dialog.getWindow();
        if (shownWindow != null) {
            float screenWidthDp = getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density;
            shownWindow.setLayout(dp(Math.min(390f, screenWidthDp - 32f)),
                WindowManager.LayoutParams.WRAP_CONTENT);
        }
        card.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
            .setDuration(280L)
            .setInterpolator(new PathInterpolator(.22f, 1f, .36f, 1f))
            .start();
    }

}
