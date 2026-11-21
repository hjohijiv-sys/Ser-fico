package com.serafico.orchestrator;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

/**
 * Lightweight native equalizer animation. Drawn directly on Canvas so it
 * does not depend on parsing an external Lottie composition at runtime.
 */
public final class EqualizerBarsView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bar = new RectF();
    private final ValueAnimator animator;
    private float phase;

    public EqualizerBarsView(Context context) {
        this(context, null);
    }

    public EqualizerBarsView(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public EqualizerBarsView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        paint.setColor(ContextCompat.getColor(context, R.color.state_running));
        paint.setStyle(Paint.Style.FILL);
        paint.setAlpha(190);
        animator = ValueAnimator.ofFloat(0f, (float) (Math.PI * 2));
        animator.setDuration(1200L);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(value -> {
            phase = (float) value.getAnimatedValue();
            invalidate();
        });
    }

    public void startAnimating() {
        if (!animator.isStarted()) animator.start();
        if (getVisibility() != VISIBLE) setVisibility(VISIBLE);
    }

    public void stopAnimating() {
        if (animator.isStarted()) animator.cancel();
        phase = 0f;
        invalidate();
        if (getVisibility() != GONE) setVisibility(GONE);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float width = getWidth();
        float height = getHeight();
        if (width <= 0f || height <= 0f) return;

        final int count = 3;
        float barWidth = Math.min(dp(2f), width / 7f);
        float gap = (width - count * barWidth) / (count - 1);
        float radius = barWidth / 2f;
        for (int i = 0; i < count; i++) {
            // Offset each bar in phase so the movement reads as a flowing equalizer.
            float wave = (float) ((Math.sin(phase + i * 1.15f) + 1d) * 0.5d);
            float barHeight = height * (0.30f + 0.48f * wave);
            float left = i * (barWidth + gap);
            float top = (height - barHeight) / 2f;
            bar.set(left, top, left + barWidth, top + barHeight);
            canvas.drawRoundRect(bar, radius, radius, paint);
        }
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }

    @Override protected void onDetachedFromWindow() {
        if (animator.isStarted()) animator.cancel();
        super.onDetachedFromWindow();
    }
}