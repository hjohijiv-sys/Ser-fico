package com.serafico.orchestrator;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.content.res.ResourcesCompat;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class BlockpAppAdapter extends RecyclerView.Adapter<BlockpAppAdapter.AppViewHolder> {
    public interface Listener { void onAppSelected(AppEntry entry); }
    public static final class AppEntry {
        public final String label;
        public final String packageName;
        public AppEntry(String label, String packageName) { this.label = label; this.packageName = packageName; }
    }
    private final Context context;
    private final Listener listener;
    private final List<AppEntry> allApps = new ArrayList<>();
    private final List<AppEntry> visibleApps = new ArrayList<>();
    public BlockpAppAdapter(Context context, Listener listener) { this.context = context; this.listener = listener; }
    public void setApps(List<AppEntry> apps) { allApps.clear(); allApps.addAll(apps); filter(""); }
    public void filter(String query) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        visibleApps.clear();
        for (AppEntry app : allApps) if (q.isEmpty() || app.label.toLowerCase(Locale.ROOT).contains(q) || app.packageName.toLowerCase(Locale.ROOT).contains(q)) visibleApps.add(app);
        notifyDataSetChanged();
    }
    @Override public AppViewHolder onCreateViewHolder(ViewGroup parent, int type) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(13), dp(11), dp(13), dp(11));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF121418); bg.setCornerRadius(dp(4)); bg.setStroke(dp(1), 0xFF22262F);
        card.setBackground(bg);
        card.setForeground(context.getDrawable(android.R.drawable.list_selector_background));
        card.setClickable(true); card.setFocusable(true);
        TextView name = new TextView(context);
        name.setTextColor(0xFFD8DEE9); name.setTextSize(13f);
        name.setTypeface(ResourcesCompat.getFont(context, R.font.jetbrains_mono_semibold));
        name.setSingleLine(true); name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        card.addView(name, new LinearLayout.LayoutParams(-1, -2));
        TextView pkg = new TextView(context);
        pkg.setTextColor(0xFF58606E); pkg.setTextSize(10f);
        pkg.setTypeface(ResourcesCompat.getFont(context, R.font.jetbrains_mono));
        pkg.setSingleLine(true); pkg.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams pkgLp = new LinearLayout.LayoutParams(-1, -2); pkgLp.topMargin = dp(4);
        card.addView(pkg, pkgLp);
        RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(-1, -2); lp.bottomMargin = dp(8);
        card.setLayoutParams(lp);
        return new AppViewHolder(card, name, pkg);
    }
    @Override public void onBindViewHolder(AppViewHolder holder, int position) {
        AppEntry entry = visibleApps.get(position);
        holder.name.setText(entry.label); holder.packageName.setText(entry.packageName);
        holder.itemView.setOnClickListener(v -> { if (listener != null) listener.onAppSelected(entry); });
    }
    @Override public int getItemCount() { return visibleApps.size(); }
    private int dp(float value) { return (int)(value * context.getResources().getDisplayMetrics().density + 0.5f); }
    static final class AppViewHolder extends RecyclerView.ViewHolder {
        final TextView name, packageName;
        AppViewHolder(View view, TextView name, TextView packageName) { super(view); this.name = name; this.packageName = packageName; }
    }
}