package com.serafico.orchestrator;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import androidx.core.content.res.ResourcesCompat;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Simple tonal bottom navigation with a short, restrained active-pill transition. */
public final class NavDockController {
    public interface Listener { void onNavigationSelected(int index); }

    private final Activity activity;
    private final LinearLayout itemsContainer;
    private final View pill;
    private final View[] tabs;
    private final View[] icons;
    private final TextView[] labels;
    private final float density;
    private final Typeface interTypeface;
    private int currentIndex;

    public NavDockController(Activity activity) {
        this.activity = activity;
        density = activity.getResources().getDisplayMetrics().density;
        interTypeface = ResourcesCompat.getFont(activity, R.font.inter_variable);
        itemsContainer = activity.findViewById(R.id.nav_items_container);
        pill = activity.findViewById(R.id.nav_active_pill);
        tabs = new View[] {
            activity.findViewById(R.id.nav_tab_logs),
            activity.findViewById(R.id.nav_tab_blockp),
            activity.findViewById(R.id.nav_tab_blocks),
            activity.findViewById(R.id.nav_tab_locka)
        };
        icons = new View[] {
            activity.findViewById(R.id.nav_icon_logs),
            activity.findViewById(R.id.nav_icon_blockp),
            activity.findViewById(R.id.nav_icon_blocks),
            activity.findViewById(R.id.nav_icon_locka)
        };
        labels = new TextView[] {
            activity.findViewById(R.id.nav_label_logs),
            activity.findViewById(R.id.nav_label_blockp),
            activity.findViewById(R.id.nav_label_blocks),
            activity.findViewById(R.id.nav_label_locka)
        };
        GradientDrawable shape = new GradientDrawable();
        shape.setShape(GradientDrawable.RECTANGLE);
        shape.setCornerRadius(dp(9999));
        shape.setColor(Color.rgb(50, 50, 50));
        pill.setBackground(shape);
        pill.setElevation(0f);
        pill.setClickable(false);
        pill.setFocusable(false);
        for (int i = 0; i < tabs.length; i++) {
            final int index = i;
            tabs[i].setOnClickListener(v -> selectTab(index));
            PressFeedback.attach(tabs[i]);
        }
        itemsContainer.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> positionPill(false));
        itemsContainer.post(() -> positionPill(false));
        applySelection(0);
    }

    private float dp(float value) { return value * density; }

    private void positionPill(boolean animate) {
        if (itemsContainer.getWidth() <= 0 || pill.getLayoutParams() == null) return;
        int innerWidth = itemsContainer.getWidth()
            - itemsContainer.getPaddingLeft() - itemsContainer.getPaddingRight();
        int cellWidth = innerWidth / tabs.length;
        int width = Math.round(dp(56));
        int height = Math.round(dp(32));
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) pill.getLayoutParams();
        params.width = Math.min(width, cellWidth);
        params.height = height;
        params.leftMargin = 0;
        params.topMargin = itemsContainer.getPaddingTop() + Math.round(dp(4));
        params.gravity = android.view.Gravity.TOP | android.view.Gravity.START;
        pill.setLayoutParams(params);
        float targetX = itemsContainer.getLeft() + itemsContainer.getPaddingLeft()
            + currentIndex * cellWidth + (cellWidth - params.width) / 2f;
        if (animate) {
            pill.animate().cancel();
            pill.animate().translationX(targetX).setDuration(180L)
                .setInterpolator(new PathInterpolator(.16f, 1f, .3f, 1f)).start();
        } else {
            pill.setTranslationX(targetX);
        }
    }

    private void selectTab(int next) {
        if (next == currentIndex) return;
        currentIndex = next;
        applySelection(next);
        positionPill(true);
        if (activity instanceof Listener) ((Listener) activity).onNavigationSelected(next);
    }

    private void applySelection(int selected) {
        for (int i = 0; i < tabs.length; i++) {
            boolean active = i == selected;
            int color = activity.getColor(active
                ? R.color.obsidian_text_primary : R.color.obsidian_text_muted);
            labels[i].setTextColor(color);
            labels[i].setTypeface(Build.VERSION.SDK_INT >= 28
                ? Typeface.create(interTypeface, 500, false)
                : Typeface.create(interTypeface, Typeface.NORMAL));
            if (icons[i] instanceof ImageView) ((ImageView) icons[i]).setColorFilter(color);
            else if (icons[i] instanceof TextView) ((TextView) icons[i]).setTextColor(color);
        }
    }
}
