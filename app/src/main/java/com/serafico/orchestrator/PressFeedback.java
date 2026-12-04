package com.serafico.orchestrator;

import android.view.MotionEvent;
import android.view.View;
import android.view.animation.PathInterpolator;

/** Lightweight 140 ms press feedback matching the Obsidian Slate button token. */
public final class PressFeedback {
    private PressFeedback() {}

    public static void attach(View view) {
        if (view == null) return;
        view.setOnTouchListener((target, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                target.animate().cancel();
                target.animate().scaleX(0.95f).scaleY(0.95f)
                    .setDuration(140L)
                    .setInterpolator(new PathInterpolator(.16f, 1f, .3f, 1f))
                    .start();
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                target.animate().cancel();
                target.animate().scaleX(1f).scaleY(1f)
                    .setDuration(140L)
                    .setInterpolator(new PathInterpolator(.16f, 1f, .3f, 1f))
                    .start();
            }
            return false;
        });
    }
}
