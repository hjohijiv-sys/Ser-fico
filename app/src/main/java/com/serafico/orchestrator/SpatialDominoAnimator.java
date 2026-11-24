package com.serafico.orchestrator;

import android.animation.Animator;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.animation.PathInterpolator;

import java.util.ArrayList;
import java.util.List;

/**
 * Reproduces the nine-step spatial domino choreography from the home-screen
 * reference. Timing, easing, scale, depth and stagger values are kept verbatim.
 */
final class SpatialDominoAnimator {
    private static final int ELEMENT_COUNT = 9;
    private static final long STATE_CHANGE_DELAY_MS = 20L;
    private static final long ENTRANCE_STAGGER_MS = 28L;
    private static final long EXIT_STAGGER_MS = 24L;
    private static final long ENTRANCE_MAX_DURATION_MS = 1240L;
    private static final long EXIT_MAX_DURATION_MS = 660L;
    private static final float INITIAL_SCALE = 1.22f;
    private static final float INITIAL_DEPTH_DP = 65f;
    private static final float PERSPECTIVE_DP = 1200f;

    private static final PathInterpolator ENTRANCE_TRANSFORM =
        new PathInterpolator(0.22f, 1.52f, 0.32f, 1f);
    private static final PathInterpolator ENTRANCE_OPACITY =
        new PathInterpolator(0.16f, 1f, 0.3f, 1f);
    private static final PathInterpolator EXIT_INTERPOLATOR =
        new PathInterpolator(0.7f, 0f, 0.84f, 0f);

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final float density;
    private final List<List<View>> targets = new ArrayList<>(ELEMENT_COUNT);
    private final List<Animator> runningAnimators = new ArrayList<>();
    private Runnable completion;
    private long generation;
    private boolean running;

    SpatialDominoAnimator(Context context, List<List<View>> initialTargets) {
        density = context.getResources().getDisplayMetrics().density;
        setTargets(initialTargets);
    }

    void setTargets(List<List<View>> nextTargets) {
        targets.clear();
        for (int i = 0; i < ELEMENT_COUNT; i++) {
            List<View> group = i < nextTargets.size()
                ? nextTargets.get(i) : new ArrayList<>();
            targets.add(new ArrayList<>(group));
        }
    }

    void prepareInitialState() {
        cancelCurrent();
        for (List<View> group : targets) {
            for (View view : group) {
                if (view == null) continue;
                configurePerspective(view);
                view.setScaleX(initialScaleX(view));
                view.setScaleY(INITIAL_SCALE);
                view.setTranslationZ(INITIAL_DEPTH_DP * density);
                view.setAlpha(0f);
            }
        }
    }

    void playEntrance(Runnable onComplete) {
        cancelCurrent();
        running = true;
        completion = onComplete;
        final long run = generation;

        for (int index = 0; index < ELEMENT_COUNT; index++) {
            final int step = index;
            final long duration = Math.round(
                660d + Math.pow(index / 8d, 1.1d) * (ENTRANCE_MAX_DURATION_MS - 660d));
            final long delay = index * ENTRANCE_STAGGER_MS;
            handler.postDelayed(() -> {
                if (run != generation) return;
                for (View view : targets.get(step)) {
                    if (view != null) animateEntrance(view, duration, delay);
                }
            }, STATE_CHANGE_DELAY_MS);
        }

        handler.postDelayed(() -> finish(run),
            (ELEMENT_COUNT - 1) * ENTRANCE_STAGGER_MS
                + ENTRANCE_MAX_DURATION_MS + 50L);
    }

    void playExit(Runnable onComplete) {
        cancelCurrent();
        running = true;
        completion = onComplete;
        final long run = generation;

        for (int index = 0; index < ELEMENT_COUNT; index++) {
            final int step = ELEMENT_COUNT - 1 - index;
            final long duration = Math.round(400d + (index / 8d) * 260d);
            final long delay = index * EXIT_STAGGER_MS;
            handler.postDelayed(() -> {
                if (run != generation) return;
                for (View view : targets.get(step)) {
                    if (view != null) animateExit(view, duration, delay);
                }
            }, STATE_CHANGE_DELAY_MS);
        }

        handler.postDelayed(() -> finish(run),
            (ELEMENT_COUNT - 1) * EXIT_STAGGER_MS
                + EXIT_MAX_DURATION_MS + 50L);
    }

    boolean isRunning() {
        return running;
    }

    void cancel() {
        cancelCurrent();
    }

    private float initialScaleX(View view) {
        // Keep the full-width timeout divider inside the physical screen edges.
        return view.getId() == R.id.timeout_section ? 1f : INITIAL_SCALE;
    }

    private void configurePerspective(View view) {
        view.setCameraDistance(PERSPECTIVE_DP * density);
        view.setPivotX(view.getWidth() * 0.5f);
        view.setPivotY(view.getHeight() * 0.5f);
    }

    private void animateEntrance(View view, long duration, long delay) {
        configurePerspective(view);
        float initialScaleX = initialScaleX(view);
        ObjectAnimator scaleX = ObjectAnimator.ofFloat(view, View.SCALE_X, initialScaleX, 1f);
        ObjectAnimator scaleY = ObjectAnimator.ofFloat(view, View.SCALE_Y, INITIAL_SCALE, 1f);
        ObjectAnimator depth = ObjectAnimator.ofFloat(
            view, View.TRANSLATION_Z, INITIAL_DEPTH_DP * density, 0f);
        ObjectAnimator alpha = ObjectAnimator.ofFloat(view, View.ALPHA, 0f, 1f);

        scaleX.setDuration(duration);
        scaleY.setDuration(duration);
        depth.setDuration(duration);
        alpha.setDuration(Math.round(duration * 0.48d));
        scaleX.setInterpolator(ENTRANCE_TRANSFORM);
        scaleY.setInterpolator(ENTRANCE_TRANSFORM);
        depth.setInterpolator(ENTRANCE_TRANSFORM);
        alpha.setInterpolator(ENTRANCE_OPACITY);

        AnimatorSet set = new AnimatorSet();
        set.playTogether(scaleX, scaleY, depth, alpha);
        set.setStartDelay(delay);
        trackAndStart(set);
    }

    private void animateExit(View view, long duration, long delay) {
        configurePerspective(view);
        ObjectAnimator scaleX = ObjectAnimator.ofFloat(
            view, View.SCALE_X, view.getScaleX(), INITIAL_SCALE);
        ObjectAnimator scaleY = ObjectAnimator.ofFloat(
            view, View.SCALE_Y, view.getScaleY(), INITIAL_SCALE);
        ObjectAnimator depth = ObjectAnimator.ofFloat(
            view, View.TRANSLATION_Z, view.getTranslationZ(), INITIAL_DEPTH_DP * density);
        ObjectAnimator alpha = ObjectAnimator.ofFloat(view, View.ALPHA, view.getAlpha(), 0f);

        scaleX.setDuration(duration);
        scaleY.setDuration(duration);
        depth.setDuration(duration);
        alpha.setDuration(duration);
        scaleX.setInterpolator(EXIT_INTERPOLATOR);
        scaleY.setInterpolator(EXIT_INTERPOLATOR);
        depth.setInterpolator(EXIT_INTERPOLATOR);
        alpha.setInterpolator(EXIT_INTERPOLATOR);

        AnimatorSet set = new AnimatorSet();
        set.playTogether(scaleX, scaleY, depth, alpha);
        set.setStartDelay(delay);
        trackAndStart(set);
    }

    private void trackAndStart(Animator animator) {
        runningAnimators.add(animator);
        animator.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                runningAnimators.remove(animation);
            }
            @Override public void onAnimationCancel(Animator animation) {
                runningAnimators.remove(animation);
            }
        });
        animator.start();
    }

    private void finish(long run) {
        if (run != generation) return;
        running = false;
        Runnable callback = completion;
        completion = null;
        if (callback != null) callback.run();
    }

    private void cancelCurrent() {
        generation++;
        handler.removeCallbacksAndMessages(null);
        for (Animator animator : new ArrayList<>(runningAnimators)) animator.cancel();
        runningAnimators.clear();
        completion = null;
        running = false;
    }
}
