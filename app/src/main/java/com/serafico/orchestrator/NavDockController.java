package com.serafico.orchestrator;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Matrix;
import android.os.Build;
import android.graphics.drawable.GradientDrawable;
import android.view.Choreographer;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.animation.ValueAnimator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.util.TypedValue;
import java.util.ArrayList;
import java.util.List;

/** UI-only port of the HTML dock spring, active-pill deformation and icon pulses. */
public final class NavDockController implements Choreographer.FrameCallback {
    public interface Listener { void onNavigationSelected(int index); }
    private final Activity activity;
    private final FrameLayout surface;
    private final LinearLayout itemsContainer;
    private final View pill;
    private final View[] tabs;
    private final View[] icons;
    private final TextView[] labels;
    private final GradientDrawable pillShape;
    private final float density;
    private int currentIndex = 0;
    private float pillPos = 0f, pillVel = 0f, targetPos = 0f;
    private long lastFrameNanos;
    private boolean running;

    public NavDockController(Activity activity) {
        this.activity = activity;
        density = activity.getResources().getDisplayMetrics().density;
        surface = activity.findViewById(R.id.nav_dock_surface);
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
        pillShape = new GradientDrawable();
        pillShape.setShape(GradientDrawable.RECTANGLE);
        pillShape.setCornerRadius(dp(4));
        pillShape.setColor(Color.argb(31, 242, 184, 75));
        pillShape.setStroke(Math.max(1, Math.round(dp(1))), Color.argb(115, 242, 184, 75));
        pill.setBackground(pillShape);
        pill.setElevation(0f);
        itemsContainer.setElevation(dp(1));
        pill.setClickable(false);
        pill.setFocusable(false);
        for (int i = 0; i < tabs.length; i++) {
            final int index = i;
            tabs[i].setOnClickListener(v -> selectTab(index));
        }
        surface.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_UP) return false;
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                selectTab((currentIndex + 1) % tabs.length);
                tabs[currentIndex].requestFocus();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                selectTab((currentIndex - 1 + tabs.length) % tabs.length);
                tabs[currentIndex].requestFocus();
                return true;
            }
            return false;
        });
        surface.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> sizePill());
        itemsContainer.post(this::sizePill);
        applySelection(0, 0);
    }

    private float dp(float value) { return value * density; }

    private void sizePill() {
        int cellWidth = Math.max(0, (itemsContainer.getWidth() - Math.round(dp(8))) / tabs.length);
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) pill.getLayoutParams();
        if (params == null) params = new FrameLayout.LayoutParams(cellWidth, ViewGroup.LayoutParams.MATCH_PARENT);
        params.width = cellWidth;
        params.height = ViewGroup.LayoutParams.MATCH_PARENT;
        params.leftMargin = Math.round(dp(4));
        params.topMargin = Math.round(dp(4));
        params.bottomMargin = Math.round(dp(4));
        params.gravity = android.view.Gravity.TOP | android.view.Gravity.START;
        pill.setLayoutParams(params);
        pill.setTranslationX(currentIndex * cellWidth);
    }

    private void applySelection(int selected, int direction) {
        for (int i = 0; i < tabs.length; i++) {
            boolean active = i == selected;
            labels[i].setTextColor(activity.getColor(active
                ? R.color.home_accent_amber : R.color.home_text_secondary));
            labels[i].setTypeface(androidx.core.content.res.ResourcesCompat.getFont(activity,
                active ? R.font.jetbrains_mono_bold : R.font.jetbrains_mono_medium));
            if (icons[i] instanceof ImageView) {
                ((ImageView) icons[i]).setColorFilter(activity.getColor(active
                    ? R.color.home_accent_amber : R.color.home_text_secondary));
            } else if (icons[i] instanceof TextView) {
                ((TextView) icons[i]).setTextColor(activity.getColor(active
                    ? R.color.home_accent_amber : R.color.home_text_secondary));
            }
            if (active && direction != 0) pulseIcon(icons[i], direction, true);
            else if (i == (selected - direction + tabs.length) % tabs.length && direction != 0) {
                pulseIcon(icons[i], direction, false);
            }
        }
    }

    private void selectTab(int next) {
        if (next == currentIndex) return;
        int previous = currentIndex;
        int direction = next > previous ? 1 : -1;
        currentIndex = next;
        if (activity instanceof Listener) ((Listener) activity).onNavigationSelected(next);
        targetPos = next;
        pillVel += direction * (3.2f + Math.abs(next - previous) * 1.4f);
        applySelection(next, direction);
        lastFrameNanos = 0L;
        if (!running) {
            running = true;
            Choreographer.getInstance().postFrameCallback(this);
        }
    }

    private void pulseIcon(View icon, int direction, boolean selected) {
        icon.animate().cancel();
        float[] tx, sx, sy;
        long duration;
        PathInterpolator easing;
        if (selected) {
            tx = new float[] { direction * -4f, direction * 3f, 0f, 0f };
            sx = new float[] { .86f, 1.16f, .95f, 1.07f };
            sy = new float[] { 1.12f, .90f, 1.05f, 1.07f };
            duration = 520L;
            easing = new PathInterpolator(.22f, 1.4f, .36f, 1f);
        } else {
            tx = new float[] { 0f, 0f, 0f };
            sx = new float[] { 1.07f, .96f, 1f };
            sy = new float[] { 1.07f, .96f, 1f };
            duration = 320L;
            easing = new PathInterpolator(.22f, 1.2f, .36f, 1f);
        }
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(duration);
        animator.setInterpolator(easing);
        animator.addUpdateListener(a -> {
            float p = (float) a.getAnimatedValue() * (tx.length - 1);
            int segment = Math.min(tx.length - 2, (int) p);
            float f = p - segment;
            icon.setTranslationX(dp(lerp(tx[segment], tx[segment + 1], f)));
            icon.setScaleX(lerp(sx[segment], sx[segment + 1], f));
            icon.setScaleY(lerp(sy[segment], sy[segment + 1], f));
        });
        animator.start();
    }

    private static float lerp(float a, float b, float t) { return a + (b - a) * t; }

    @Override public void doFrame(long frameTimeNanos) {
        if (!running) return;
        float dt = lastFrameNanos == 0L ? 0f
            : Math.min((frameTimeNanos - lastFrameNanos) / 1_000_000_000f, .032f);
        lastFrameNanos = frameTimeNanos;
        float force = (targetPos - pillPos) * 195f;
        float dampForce = -pillVel * 14.5f;
        pillVel += (force + dampForce) * dt;
        float previous = pillPos;
        pillPos += pillVel * dt;
        float instVel = (pillPos - previous) / Math.max(dt, .001f);
        float speedFactor = Math.min(Math.abs(instVel) / 18f, 1f);
        float direction = instVel >= 0f ? 1f : -1f;
        float stretchX = 1f + speedFactor * .44f;
        float squashY = 1f - speedFactor * .22f;
        float skewX = -direction * speedFactor * 6.5f;
        float radius = 4f + speedFactor * 10f;
        float bgAlpha = .12f + speedFactor * .09f;
        float borderAlpha = .45f + speedFactor * .32f;
        int cellWidth = Math.max(0, (itemsContainer.getWidth() - Math.round(dp(8))) / tabs.length);
        pill.setTranslationX(pillPos * cellWidth);
        if (Build.VERSION.SDK_INT >= 29) {
            Matrix deformation = new Matrix();
            float pivotX = pill.getWidth() / 2f;
            float pivotY = pill.getHeight() / 2f;
            deformation.setSkew((float) Math.tan(Math.toRadians(skewX)), 0f, pivotX, pivotY);
            deformation.postScale(stretchX, squashY, pivotX, pivotY);
            pill.setAnimationMatrix(deformation);
        } else {
            pill.setScaleX(stretchX);
            pill.setScaleY(squashY);
            pill.setRotation(skewX);
        }
        pillShape.setCornerRadius(dp(radius));
        pillShape.setColor(Color.argb(Math.round(bgAlpha * 255f), 242, 184, 75));
        pillShape.setStroke(Math.max(1, Math.round(dp(1))),
            Color.argb(Math.round(borderAlpha * 255f), 242, 184, 75));
        boolean settled = Math.abs(targetPos - pillPos) < .0008f
            && Math.abs(pillVel) < .004f && speedFactor < .015f;
        if (!settled) {
            Choreographer.getInstance().postFrameCallback(this);
        } else {
            pillPos = targetPos;
            pillVel = 0f;
            pill.setTranslationX(targetPos * cellWidth);
            if (Build.VERSION.SDK_INT >= 29) {
                pill.setAnimationMatrix(null);
            } else {
                pill.setScaleX(1f);
                pill.setScaleY(1f);
                pill.setRotation(0f);
            }
            pillShape.setCornerRadius(dp(4));
            pillShape.setColor(Color.argb(31, 242, 184, 75));
            pillShape.setStroke(Math.max(1, Math.round(dp(1))), Color.argb(115, 242, 184, 75));
            running = false;
            lastFrameNanos = 0L;
        }
    }
}
