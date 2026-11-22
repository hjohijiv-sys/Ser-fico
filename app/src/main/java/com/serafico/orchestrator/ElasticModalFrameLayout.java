package com.serafico.orchestrator;

import android.animation.ValueAnimator;
import android.os.Build;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import androidx.dynamicanimation.animation.FloatPropertyCompat;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;

/**
 * A lightweight, shape-morphing modal surface.
 *
 * The panel is revealed from the control that launched it. A hardware-clipped
 * rounded outline gives the surface its elastic, expanding "liquid" silhouette;
 * no blur, shader, bitmap snapshot, or per-frame software drawing is required.
 */
public final class ElasticModalFrameLayout extends FrameLayout {
    private static final float SCRIM_OPACITY = 142f / 255f;
    private static final FloatPropertyCompat<ElasticModalFrameLayout> PROGRESS =
        new FloatPropertyCompat<ElasticModalFrameLayout>("revealProgress") {
            @Override public float getValue(ElasticModalFrameLayout view) {
                return view.progress;
            }
            @Override public void setValue(ElasticModalFrameLayout view, float value) {
                view.setProgress(value);
            }
        };

    private final Paint scrimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private View panel;
    private float progress = 1f;
    private float originX;
    private float originY;
    private float cornerRadius;
    private SpringAnimation activeAnimation;

    public ElasticModalFrameLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
        setWillNotDraw(false);
        setClipChildren(false);
        setClipToPadding(false);
        cornerRadius = dp(29f);
        originX = -1f;
        originY = -1f;
    }

    @Override protected void onFinishInflate() {
        super.onFinishInflate();
        if (getChildCount() > 0) {
            panel = getChildAt(0);
            panel.setClipToOutline(true);
            panel.setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View view, Outline outline) {
                    float p = Math.max(0f, Math.min(progress, 1.14f));
                    float left = originX * (1f - p);
                    float top = originY * (1f - p);
                    float right = originX + (getWidth() - originX) * p;
                    float bottom = originY + (getHeight() - originY) * p;
                    if (right <= left) right = left + 1f;
                    if (bottom <= top) bottom = top + 1f;
                    float radius = Math.max(0f, cornerRadius * (1f - Math.min(1f, p)));
                    outline.setRoundRect((int) left, (int) top, (int) right, (int) bottom, radius);
                }
            });
        }
    }

    public static boolean isMotionEnabled() {
        return Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled();
    }

    public void enterFromScreenPoint(int screenX, int screenY) {
        int[] location = new int[2];
        getLocationOnScreen(location);
        if (screenX < 0 || screenY < 0) {
            originX = getWidth() * 0.5f;
            originY = getHeight() - dp(70f);
        } else {
            originX = Math.max(1f, Math.min(getWidth() - 1f, screenX - location[0]));
            originY = Math.max(1f, Math.min(getHeight() - 1f, screenY - location[1]));
        }
        if (panel != null) {
            panel.setPivotX(originX);
            panel.setPivotY(originY);
        }
        if (!isMotionEnabled()) {
            setProgress(1f);
            return;
        }
        setProgress(0f);
        animateProgress(1f, 390f, 0.70f, null);
    }

    public void exit(Runnable onFinished) {
        if (!isMotionEnabled()) {
            setProgress(0f);
            onFinished.run();
            return;
        }
        animateProgress(0f, 500f, 0.88f, onFinished);
    }

    private void animateProgress(float target, float stiffness, float damping, Runnable onFinished) {
        if (activeAnimation != null) activeAnimation.cancel();
        SpringAnimation animation = new SpringAnimation(this, PROGRESS);
        animation.setStartValue(progress);
        animation.setSpring(new SpringForce(target)
            .setStiffness(stiffness)
            .setDampingRatio(damping));
        animation.setMinimumVisibleChange(0.001f);
        if (onFinished != null) {
            animation.addEndListener((a, canceled, value, velocity) -> {
                if (!canceled) onFinished.run();
            });
        }
        activeAnimation = animation;
        animation.start();
    }

    private void setProgress(float value) {
        progress = value;
        float overshoot = Math.max(0f, value - 1f);
        if (panel != null) {
            panel.setScaleX(1f + overshoot * 0.035f);
            panel.setScaleY(1f - overshoot * 0.018f);
            panel.invalidateOutline();
        }
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int alpha = Math.round(255f * SCRIM_OPACITY * Math.max(0f, Math.min(1f, progress)));
        if (alpha > 0) {
            scrimPaint.setColor(0xFF000000);
            scrimPaint.setAlpha(alpha);
            canvas.drawRect(0f, 0f, getWidth(), getHeight(), scrimPaint);
        }
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (originX <= 0f) originX = w * 0.5f;
        if (originY <= 0f) originY = h - dp(70f);
        if (panel != null) panel.invalidateOutline();
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }
}
