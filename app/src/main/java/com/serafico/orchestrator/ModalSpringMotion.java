package com.serafico.orchestrator;

import android.view.View;
import android.animation.ValueAnimator;
import android.os.Build;
import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.SpringAnimation;

/** Lightweight spring motion for the script-properties screen. */
final class ModalSpringMotion {
    private ModalSpringMotion() {}

    static boolean isEnabled() {
        return Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled();
    }

    static void enter(View view) {
        if (view == null || !isEnabled()) return;

        view.setPivotX(view.getWidth() * 0.5f);
        view.setPivotY(view.getHeight() * 0.5f);
        view.setAlpha(0f);
        view.setScaleX(0.985f);
        view.setScaleY(0.972f);
        view.setTranslationY(dp(view, 16));

        spring(view, DynamicAnimation.ALPHA, 1f, 0f, 520f, 1f);
        spring(view, DynamicAnimation.SCALE_X, 1f, 0.985f, 430f, 0.84f);
        spring(view, DynamicAnimation.SCALE_Y, 1f, 0.972f, 430f, 0.84f);
        spring(view, DynamicAnimation.TRANSLATION_Y, 0f, dp(view, 16), 460f, 0.88f);
    }

    static void exit(View view, Runnable onFinished) {
        if (view == null || !isEnabled()) {
            onFinished.run();
            return;
        }

        spring(view, DynamicAnimation.SCALE_X, 0.992f, view.getScaleX(), 560f, 0.95f);
        spring(view, DynamicAnimation.SCALE_Y, 0.985f, view.getScaleY(), 560f, 0.95f);
        spring(view, DynamicAnimation.TRANSLATION_Y, dp(view, 9), view.getTranslationY(), 560f, 0.95f);

        SpringAnimation alpha = new SpringAnimation(view, DynamicAnimation.ALPHA, 0f);
        alpha.setStartValue(view.getAlpha());
        alpha.getSpring().setStiffness(600f).setDampingRatio(0.92f);
        alpha.addEndListener((animation, canceled, value, velocity) -> {
            if (!canceled) onFinished.run();
        });
        alpha.start();
    }

    private static void spring(View view, DynamicAnimation.ViewProperty property,
                               float target, float start, float stiffness, float damping) {
        SpringAnimation animation = new SpringAnimation(view, property, target);
        animation.setStartValue(start);
        animation.getSpring().setStiffness(stiffness).setDampingRatio(damping);
        animation.start();
    }

    private static float dp(View view, float value) {
        return value * view.getResources().getDisplayMetrics().density;
    }
}
