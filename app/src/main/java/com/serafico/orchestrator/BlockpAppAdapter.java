package com.serafico.orchestrator;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.content.res.ResourcesCompat;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class BlockpAppAdapter extends RecyclerView.Adapter<BlockpAppAdapter.AppViewHolder> {
    public interface Listener { void onAppSelected(AppEntry entry); }
    public static final int SOURCE_SYSTEM = 0, SOURCE_SIDELOAD = 1, SOURCE_PLAY_STORE = 2;

    public static final class AppEntry {
        public final String label, packageName;
        public final Drawable icon;
        public final int source;
        public AppEntry(String label, String packageName, Drawable icon, int source) {
            this.label = label; this.packageName = packageName; this.icon = icon; this.source = source;
        }
    }

    private final Context context;
    private final Listener listener;
    private final SharedPreferences preferences;
    private final List<AppEntry> allApps = new ArrayList<>();
    private final List<AppEntry> visibleApps = new ArrayList<>();

    public BlockpAppAdapter(Context context, Listener listener) {
        this.context = context; this.listener = listener;
        this.preferences = context.getSharedPreferences("blockp_app_toggles", Context.MODE_PRIVATE);
    }

    public void setApps(List<AppEntry> apps) { allApps.clear(); allApps.addAll(apps); filter(""); }

    public void filter(String query) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        visibleApps.clear();
        for (AppEntry app : allApps) {
            if (q.isEmpty() || app.label.toLowerCase(Locale.ROOT).contains(q)
                    || app.packageName.toLowerCase(Locale.ROOT).contains(q)) visibleApps.add(app);
        }
        notifyDataSetChanged();
    }

    @Override public AppViewHolder onCreateViewHolder(ViewGroup parent, int type) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(12), dp(11), dp(10), dp(11));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF121418); bg.setCornerRadius(dp(4)); bg.setStroke(dp(1), 0xFF22262F);
        card.setBackground(bg);
        card.setForeground(context.getDrawable(android.R.drawable.list_selector_background));
        card.setClickable(true); card.setFocusable(true);

        ImageView appIcon = new ImageView(context);
        appIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(38), dp(38));
        iconLp.setMarginEnd(dp(11));
        card.addView(appIcon, iconLp);

        LinearLayout details = new LinearLayout(context);
        details.setOrientation(LinearLayout.VERTICAL);
        details.setGravity(Gravity.CENTER_VERTICAL);
        card.addView(details, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView name = new TextView(context);
        name.setTextColor(0xFFD8DEE9); name.setTextSize(12.5f);
        name.setTypeface(ResourcesCompat.getFont(context, R.font.jetbrains_mono_semibold));
        name.setSingleLine(true); name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        details.addView(name, new LinearLayout.LayoutParams(-1, -2));

        TextView pkg = new TextView(context);
        pkg.setTextColor(0xFF58606E); pkg.setTextSize(9f);
        pkg.setTypeface(ResourcesCompat.getFont(context, R.font.jetbrains_mono));
        pkg.setSingleLine(true); pkg.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams pkgLp = new LinearLayout.LayoutParams(-1, -2);
        pkgLp.topMargin = dp(3); details.addView(pkg, pkgLp);

        LinearLayout sourceRow = new LinearLayout(context);
        sourceRow.setOrientation(LinearLayout.HORIZONTAL); sourceRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams sourceLp = new LinearLayout.LayoutParams(-2, -2);
        sourceLp.topMargin = dp(7); details.addView(sourceRow, sourceLp);

        ImageView sourceIcon = new ImageView(context);
        LinearLayout.LayoutParams sourceIconLp = new LinearLayout.LayoutParams(dp(13), dp(13));
        sourceIconLp.setMarginEnd(dp(5)); sourceRow.addView(sourceIcon, sourceIconLp);
        TextView sourceLabel = new TextView(context);
        sourceLabel.setTextSize(9f);
        sourceLabel.setTypeface(ResourcesCompat.getFont(context, R.font.jetbrains_mono_medium));
        sourceRow.addView(sourceLabel);

        SwitchCompat toggle = new SwitchCompat(context);
        toggle.setShowText(false);
        toggle.setClickable(true); toggle.setFocusable(true);
        toggle.setThumbTintList(new ColorStateList(
            new int[][] { new int[] { android.R.attr.state_checked }, new int[] {} },
            new int[] { 0xFFF2B84B, 0xFF58606E }));
        toggle.setTrackTintList(new ColorStateList(
            new int[][] { new int[] { android.R.attr.state_checked }, new int[] {} },
            new int[] { 0x665B4826, 0xFF292D35 }));
        LinearLayout.LayoutParams toggleLp = new LinearLayout.LayoutParams(-2, -2);
        toggleLp.setMarginStart(dp(8)); card.addView(toggle, toggleLp);

        RecyclerView.LayoutParams cardLp = new RecyclerView.LayoutParams(-1, -2);
        cardLp.bottomMargin = dp(8); card.setLayoutParams(cardLp);
        return new AppViewHolder(card, appIcon, name, pkg, sourceIcon, sourceLabel, toggle);
    }

    @Override public void onBindViewHolder(AppViewHolder holder, int position) {
        AppEntry entry = visibleApps.get(position);
        holder.name.setText(entry.label);
        holder.packageName.setText(entry.packageName);
        holder.appIcon.setImageDrawable(entry.icon);
        int color; int iconRes; String label;
        if (entry.source == SOURCE_SYSTEM) {
            color = 0xFFE58AB5; iconRes = R.drawable.ic_blockp_source_system; label = "SYSTEM";
        } else if (entry.source == SOURCE_PLAY_STORE) {
            color = 0xFF75C995; iconRes = R.drawable.ic_blockp_source_playstore; label = "PLAY STORE";
        } else {
            color = 0xFFF2B84B; iconRes = R.drawable.ic_blockp_source_sideload; label = "SIDELOAD";
        }
        holder.sourceIcon.setImageResource(iconRes);
        holder.sourceIcon.setColorFilter(color);
        holder.sourceLabel.setText(label);
        holder.sourceLabel.setTextColor(color);

        holder.toggle.setOnCheckedChangeListener(null);
        holder.toggle.setChecked(preferences.getBoolean(entry.packageName, false));
        holder.toggle.setOnCheckedChangeListener((button, checked) ->
            preferences.edit().putBoolean(entry.packageName, checked).apply());
        holder.itemView.setOnClickListener(v -> { if (listener != null) listener.onAppSelected(entry); });
    }

    @Override public int getItemCount() { return visibleApps.size(); }
    private int dp(float value) { return (int)(value * context.getResources().getDisplayMetrics().density + 0.5f); }

    static final class AppViewHolder extends RecyclerView.ViewHolder {
        final ImageView appIcon, sourceIcon;
        final TextView name, packageName, sourceLabel;
        final SwitchCompat toggle;
        AppViewHolder(View view, ImageView appIcon, TextView name, TextView packageName,
                ImageView sourceIcon, TextView sourceLabel, SwitchCompat toggle) {
            super(view); this.appIcon = appIcon; this.name = name; this.packageName = packageName;
            this.sourceIcon = sourceIcon; this.sourceLabel = sourceLabel; this.toggle = toggle;
        }
    }
}