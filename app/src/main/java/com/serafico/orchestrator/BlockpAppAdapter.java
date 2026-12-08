package com.serafico.orchestrator;

import android.animation.ValueAnimator;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.widget.Toast;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.content.res.ResourcesCompat;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class BlockpAppAdapter extends RecyclerView.Adapter<BlockpAppAdapter.AppViewHolder> {
    public interface Listener {
        void onAppSelected(AppEntry entry);
        default void onSelectionChanged(int selected, int total) {}
    }
    public static final int SOURCE_SYSTEM = 0, SOURCE_SIDELOAD = 1, SOURCE_PLAY_STORE = 2;
    public static final int FILTER_ALL = -1;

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
    private String query = "";
    private int sourceFilter = FILTER_ALL;

    public BlockpAppAdapter(Context context, Listener listener) {
        this.context = context; this.listener = listener;
        this.preferences = context.getSharedPreferences("blockp_app_toggles", Context.MODE_PRIVATE);
    }

    public void setApps(List<AppEntry> apps) {
        allApps.clear();
        allApps.addAll(apps);
        applyFilters();
        notifySelectionChanged();
    }

    private int getSelectedCount() {
        int selected = 0;
        for (AppEntry app : allApps) {
            if (preferences.getBoolean(app.packageName, false)) selected++;
        }
        return selected;
    }

    private void notifySelectionChanged() {
        if (listener != null) listener.onSelectionChanged(getSelectedCount(), allApps.size());
    }

    public void filter(String value) {
        query = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        applyFilters();
    }

    public void setSourceFilter(int filter) { sourceFilter = filter; applyFilters(); }

    private void applyFilters() {
        visibleApps.clear();
        for (AppEntry app : allApps) {
            boolean matchesQuery = query.isEmpty()
                || app.label.toLowerCase(Locale.ROOT).contains(query)
                || app.packageName.toLowerCase(Locale.ROOT).contains(query);
            boolean matchesSource = sourceFilter == FILTER_ALL || app.source == sourceFilter;
            if (matchesQuery && matchesSource) visibleApps.add(app);
        }
        notifyDataSetChanged();
    }

    @Override public AppViewHolder onCreateViewHolder(ViewGroup parent, int type) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(14), dp(14), dp(12), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF1C1C1C); bg.setCornerRadius(dp(18)); bg.setStroke(dp(1), 0x14FFFFFF);
        card.setBackground(bg);
        GradientDrawable rippleMask = new GradientDrawable();
        rippleMask.setColor(0xFFFFFFFF);
        rippleMask.setCornerRadius(dp(18));
        card.setForeground(new RippleDrawable(
            ColorStateList.valueOf(0x26384556), null, rippleMask));
        card.setClickable(true); card.setFocusable(true);

        FrameLayout iconFrame = new FrameLayout(context);
        GradientDrawable iconBg = new GradientDrawable();
        iconBg.setColor(0xFF262626); iconBg.setCornerRadius(dp(14));
        iconBg.setStroke(dp(1), 0x14FFFFFF);
        iconFrame.setBackground(iconBg);
        ImageView appIcon = new ImageView(context);
        appIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        FrameLayout.LayoutParams imageLp = new FrameLayout.LayoutParams(dp(27), dp(27), Gravity.CENTER);
        iconFrame.addView(appIcon, imageLp);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(43), dp(43));
        iconLp.setMarginEnd(dp(11)); card.addView(iconFrame, iconLp);

        LinearLayout details = new LinearLayout(context);
        details.setOrientation(LinearLayout.VERTICAL);
        details.setGravity(Gravity.CENTER_VERTICAL);
        card.addView(details, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView name = new TextView(context);
        name.setTextColor(0xFFECECEC); name.setTextSize(15f);
        name.setTypeface(ResourcesCompat.getFont(context, R.font.inter_variable));
        name.setSingleLine(true); name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        details.addView(name, new LinearLayout.LayoutParams(-1, -2));

        TextView pkg = new TextView(context);
        pkg.setTextColor(0xFF6E6E6E); pkg.setTextSize(11f);
        pkg.setTypeface(ResourcesCompat.getFont(context, R.font.inter_variable));
        pkg.setSingleLine(true); pkg.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams pkgLp = new LinearLayout.LayoutParams(-1, -2);
        pkgLp.topMargin = dp(3); details.addView(pkg, pkgLp);

        LinearLayout packageRow = new LinearLayout(context);
        packageRow.setOrientation(LinearLayout.HORIZONTAL); packageRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams packageRowLp = new LinearLayout.LayoutParams(-1, -2); packageRowLp.topMargin = dp(3);
        details.addView(packageRow, packageRowLp);
        details.removeView(pkg);
        pkg.setMaxWidth(dp(205));
        packageRow.addView(pkg, new LinearLayout.LayoutParams(-2, -2));
        ImageView copy = new ImageView(context);
        copy.setImageResource(R.drawable.ic_blockp_copy); copy.setColorFilter(0xFF9A9A9A); copy.setAlpha(0.78f);
        copy.setContentDescription("Copy package name"); copy.setPadding(dp(3), dp(3), dp(3), dp(3));
        LinearLayout.LayoutParams copyLp = new LinearLayout.LayoutParams(dp(18), dp(18)); copyLp.setMarginStart(dp(2));
        packageRow.addView(copy, copyLp);

        LinearLayout sourceRow = new LinearLayout(context);
        sourceRow.setOrientation(LinearLayout.HORIZONTAL); sourceRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams sourceLp = new LinearLayout.LayoutParams(-2, -2);
        sourceLp.topMargin = dp(7); details.addView(sourceRow, sourceLp);
        ImageView sourceIcon = new ImageView(context);
        LinearLayout.LayoutParams sourceIconLp = new LinearLayout.LayoutParams(dp(13), dp(13));
        sourceIconLp.setMarginEnd(dp(5)); sourceRow.addView(sourceIcon, sourceIconLp);
        TextView sourceLabel = new TextView(context);
        sourceLabel.setTextSize(9f);
        sourceLabel.setTypeface(ResourcesCompat.getFont(context, R.font.inter_variable));
        sourceRow.addView(sourceLabel);


        AppToggle toggle = new AppToggle(context);
        LinearLayout.LayoutParams toggleLp = new LinearLayout.LayoutParams(dp(38), dp(26));
        toggleLp.setMarginStart(dp(8)); card.addView(toggle, toggleLp);
        RecyclerView.LayoutParams cardLp = new RecyclerView.LayoutParams(-1, -2);
        cardLp.bottomMargin = dp(8); card.setLayoutParams(cardLp);
        return new AppViewHolder(card, appIcon, name, pkg, copy, sourceIcon, sourceLabel, toggle);
    }

    @Override public void onBindViewHolder(AppViewHolder holder, int position) {
        AppEntry entry = visibleApps.get(position);
        holder.name.setText(entry.label);
        holder.packageName.setText(entry.packageName);
        holder.appIcon.setImageDrawable(entry.icon);
        int color; int iconRes; String label;
        if (entry.source == SOURCE_SYSTEM) {
            color = 0xFFB8CBE4; iconRes = R.drawable.ic_blockp_source_system; label = "SYSTEM";
        } else if (entry.source == SOURCE_PLAY_STORE) {
            color = 0xFF6BBF8A; iconRes = R.drawable.ic_blockp_source_playstore; label = "PLAY STORE";
        } else {
            color = 0xFFE0A965; iconRes = R.drawable.ic_blockp_source_sideload; label = "SIDELOAD";
        }
        holder.sourceIcon.setImageResource(iconRes);
        holder.sourceIcon.setColorFilter(color);
        holder.sourceLabel.setText(label);
        holder.sourceLabel.setTextColor(color);

        boolean selected = preferences.getBoolean(entry.packageName, false);
        holder.itemView.setBackground(cardBackground(selected));
        holder.toggle.setOnCheckedChangeListener(null);
        holder.toggle.setChecked(selected, false);
        holder.toggle.setOnCheckedChangeListener(checked -> {
            preferences.edit().putBoolean(entry.packageName, checked).apply();
            holder.itemView.setBackground(cardBackground(checked));
            notifySelectionChanged();
        });
        holder.copy.setOnClickListener(v -> {
            ClipboardManager clipboard = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null) {
                clipboard.setPrimaryClip(ClipData.newPlainText("Package name", entry.packageName));
                Toast.makeText(context, "Package copied", Toast.LENGTH_SHORT).show();
            }
        });
        holder.itemView.setOnClickListener(v -> { if (listener != null) listener.onAppSelected(entry); });
    }

    private GradientDrawable cardBackground(boolean selected) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(selected ? 0xFF242B35 : 0xFF1C1C1C);
        bg.setCornerRadius(dp(18));
        bg.setStroke(dp(1), selected ? 0x2982A5D2 : 0x14FFFFFF);
        return bg;
    }

    @Override public int getItemCount() { return visibleApps.size(); }
    private int dp(float value) { return (int)(value * context.getResources().getDisplayMetrics().density + 0.5f); }

    static final class AppViewHolder extends RecyclerView.ViewHolder {
        final ImageView appIcon, copy, sourceIcon;
        final TextView name, packageName, sourceLabel;
        final AppToggle toggle;
        AppViewHolder(View view, ImageView appIcon, TextView name, TextView packageName,
                ImageView copy, ImageView sourceIcon, TextView sourceLabel, AppToggle toggle) {
            super(view); this.appIcon = appIcon; this.name = name; this.packageName = packageName; this.copy = copy;
            this.sourceIcon = sourceIcon; this.sourceLabel = sourceLabel; this.toggle = toggle;
        }
    }

    private static final class AppToggle extends View {
        interface OnCheckedChangeListener { void onCheckedChanged(boolean checked); }
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF track = new RectF();
        private boolean checked;
        private float position;
        private OnCheckedChangeListener listener;
        private ValueAnimator positionAnimator;
        private final float density;
        AppToggle(Context context) {
            super(context);
            density = getResources().getDisplayMetrics().density;
            setClickable(true); setFocusable(true);
            setContentDescription("App selection");
            setOnClickListener(v -> {
                checked = !checked;
                animatePosition(checked ? 1f : 0f);
                setContentDescription(checked ? "Selected" : "Not selected");
                if (listener != null) listener.onCheckedChanged(checked);
            });
        }
        void setOnCheckedChangeListener(OnCheckedChangeListener value) { listener = value; }
        void setChecked(boolean value, boolean animate) {
            checked = value;
            if (animate) animatePosition(value ? 1f : 0f);
            else { position = value ? 1f : 0f; invalidate(); }
            setContentDescription(value ? "Selected" : "Not selected");
        }
        private void animatePosition(float target) {
            if (positionAnimator != null) {
                positionAnimator.cancel();
            }
            positionAnimator = ValueAnimator.ofFloat(position, target);
            positionAnimator.setDuration(170L);
            positionAnimator.addUpdateListener(a -> {
                position = (float) a.getAnimatedValue();
                invalidate();
            });
            positionAnimator.start();
        }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth(), h = getHeight();
            float trackW = 34f * density, trackH = 18f * density;
            float left = (w - trackW) / 2f, top = (h - trackH) / 2f;
            track.set(left, top, left + trackW, top + trackH);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(checked ? 0xFF384556 : 0xFF323232);
            canvas.drawRoundRect(track, trackH / 2f, trackH / 2f, paint);
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(1f * density);
            paint.setColor(checked ? 0xFFB8CBE4 : 0xFF6E6E6E);
            canvas.drawRoundRect(track, trackH / 2f, trackH / 2f, paint);
            paint.setStyle(Paint.Style.FILL);
            float radius = 6.5f * density;
            float cx = left + radius + 2f * density
                + position * (trackW - 2f * (radius + 2f * density));
            float cy = top + trackH / 2f;
            paint.setColor(checked ? 0xFFFFFFFF : 0xFF9A9A9A);
            canvas.drawCircle(cx, cy, radius, paint);
        }
        @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            setMeasuredDimension((int)(38f * density), (int)(26f * density));
        }
    }

}
