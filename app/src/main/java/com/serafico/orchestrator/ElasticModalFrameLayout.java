package com.serafico.orchestrator;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.Build;
import android.util.AttributeSet;
import android.view.Choreographer;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.List;

/**
 * Native reproduction of the full-screen sheet and foreground-to-surface
 * landing animation from the supplied HTML reference.
 *
 * Spring integration, parameters, delays and visual equations intentionally
 * follow the reference rather than Android's different spring solver.
 */
public final class ElasticModalFrameLayout extends FrameLayout
        implements Choreographer.FrameCallback {

    private static final class Spring {
        double stiffness, damping, mass, value, target, velocity;

        Spring(double stiffness, double damping, double mass, double value) {
            this.stiffness = stiffness;
            this.damping = damping;
            this.mass = mass;
            this.value = value;
            this.target = value;
        }

        void setConfig(double stiffness, double damping, double mass) {
            this.stiffness = stiffness;
            this.damping = damping;
            this.mass = mass;
        }

        void step(double dt) {
            final double maxStep = 0.008;
            double remaining = Math.min(dt, 0.05);
            while (remaining > 0) {
                double stepDt = Math.min(remaining, maxStep);
                double force = -stiffness * (value - target);
                double dampingForce = -damping * velocity;
                double acceleration = (force + dampingForce) / mass;
                velocity += acceleration * stepDt;
                value += velocity * stepDt;
                remaining -= stepDt;
            }
        }

        boolean isSettled(double threshold) {
            return Math.abs(value - target) < threshold
                    && Math.abs(velocity) < threshold;
        }
    }

    private static final class LandingNode {
        final View view;
        final double startScale;
        final double startZ = 140.0;
        final double delay;
        final Spring zDepth;
        final Spring scale;
        final Spring opacity;
        final RenderEffect[] blurEffects = new RenderEffect[9];
        int appliedBlurLevel = -1;
        double centerX;
        double centerY;
        boolean activated;

        LandingNode(View view, int index, float density) {
            this.view = view;
            this.view.setOutlineProvider(ViewOutlineProvider.BOUNDS);
            if (Build.VERSION.SDK_INT >= 31) {
                // Prepare a small set of reusable blur levels instead of allocating
                // a new native RenderEffect on every animation frame.
                for (int level = 1; level < blurEffects.length; level++) {
                    float radius = (3.8f * density * level) / 8.0f;
                    blurEffects[level] = RenderEffect.createBlurEffect(
                            radius, radius, Shader.TileMode.CLAMP);
                }
            }
            startScale = 1.24 + index * 0.01;
            double stiffness = 215.0 - index * 4.0;
            double damping = 2.0 * Math.sqrt(stiffness * 1.0) * 0.95;
            zDepth = new Spring(stiffness, damping, 1.0, startZ);
            scale = new Spring(stiffness, damping, 1.0, startScale);
            opacity = new Spring(240.0, 30.0, 1.0, 0.0);
            delay = 0.04 + index * 0.045;
        }
    }

    private final Paint scrimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Spring sheetY = new Spring(250.0, 29.8, 1.0, 920.0);
    private final Spring fabScaleSpring = new Spring(360.0, 26.0, 0.85, 1.0);
    private final List<LandingNode> landingNodes = new ArrayList<>();

    private View panel;
    private float density;
    private double viewportHeight = 880.0;
    private double sheetElapsed;
    private double progress;
    private long lastFrame;
    private boolean started;
    private boolean sheetOpen;
    private boolean running;
    private boolean nodesCaptured;
    private Runnable exitCallback;

    public ElasticModalFrameLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        setWillNotDraw(false);
        setClipChildren(false);
        setClipToPadding(false);
        setBackgroundColor(Color.TRANSPARENT);
    }

    @Override protected void onFinishInflate() {
        super.onFinishInflate();
        if (getChildCount() == 0) return;
        panel = getChildAt(0);
        // The animated landing blocks temporarily exceed the panel bounds.
        // Keep their visuals and touch targets unclipped during the 3D settle.
        panel.setClipToOutline(false);
        if (panel instanceof ViewGroup) {
            ViewGroup panelGroup = (ViewGroup) panel;
            panelGroup.setClipChildren(false);
            panelGroup.setClipToPadding(false);
        }
        panel.setElevation(dp(24.0));
        panel.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                float width = view.getWidth();
                float height = view.getHeight();
                float p = (float) clamp(progress, 0.0, 1.0);
                boolean desktopFramed = getWidth() / density >= 480.0;
                float settledRadius = desktopFramed ? dp(38.0) : 0.0f;
                float radius = settledRadius + (1.0f - p) * dp(28.0);
                if (Build.VERSION.SDK_INT >= 30) {
                    Path path = new Path();
                    path.moveTo(0.0f, radius);
                    path.quadTo(0.0f, 0.0f, radius, 0.0f);
                    path.lineTo(width - radius, 0.0f);
                    path.quadTo(width, 0.0f, width, radius);
                    path.lineTo(width, height);
                    path.lineTo(0.0f, height);
                    path.close();
                    outline.setConvexPath(path);
                } else {
                    outline.setRoundRect(0, 0, (int) width, (int) height, radius);
                }
            }
        });
    }

    public static boolean isMotionEnabled() {
        return Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled();
    }

    /** Kept as the Activity entry point; the sheet now rises from the bottom. */
    public void enterFromScreenPoint(int screenX, int screenY) {
        if (started || panel == null) return;
        started = true;
        sheetOpen = true;
        viewportHeight = getHeight() / (double) density;
        double closedY = viewportHeight + 28.0;

        captureLandingNodes();
        sheetY.setConfig(250.0, 29.8, 1.0);
        sheetY.value = closedY;
        sheetY.target = 0.0;
        sheetY.velocity = 0.0;
        fabScaleSpring.setConfig(360.0, 26.0, 0.85);
        fabScaleSpring.target = 1.0;
        sheetElapsed = 0.0;

        for (LandingNode node : landingNodes) {
            double stiffness = 215.0 - landingNodes.indexOf(node) * 4.0;
            double damping = 2.0 * Math.sqrt(stiffness * 1.0) * 0.95;
            node.activated = false;
            node.zDepth.setConfig(stiffness, damping, 1.0);
            node.scale.setConfig(stiffness, damping, 1.0);
            node.opacity.setConfig(250.0, 30.0, 1.0);

            node.zDepth.value = node.startZ;
            node.zDepth.target = node.startZ;
            node.zDepth.velocity = 0.0;
            node.scale.value = node.startScale;
            node.scale.target = node.startScale;
            node.scale.velocity = 0.0;
            node.opacity.value = 0.0;
            node.opacity.target = 0.0;
            node.opacity.velocity = 0.0;
        }

        panel.setVisibility(View.VISIBLE);
        renderSheetFrame();
        if (!isMotionEnabled()) {
            snapOpen();
            return;
        }
        startLoop();
    }

    public void exit(Runnable onFinished) {
        if (!started || panel == null || !isMotionEnabled()) {
            setUnderlyingProgress(0.0);
            if (onFinished != null) onFinished.run();
            return;
        }
        if (!sheetOpen && exitCallback != null) return;

        sheetOpen = false;
        exitCallback = onFinished;
        sheetElapsed = 0.0;

        sheetY.setConfig(290.0, 32.0, 1.0);
        sheetY.target = viewportHeight + 28.0;

        for (LandingNode node : landingNodes) {
            node.activated = true;
            node.zDepth.setConfig(270.0, 31.0, 1.0);
            node.scale.setConfig(270.0, 31.0, 1.0);
            node.opacity.setConfig(320.0, 34.0, 1.0);
            node.zDepth.target = 28.0;
            node.scale.target = 1.04;
            node.opacity.target = 0.0;
        }
        fabScaleSpring.target = 1.0;
        startLoop();
    }

    private void captureLandingNodes() {
        if (nodesCaptured || panel == null) return;
        nodesCaptured = true;
        ArrayList<View> found = new ArrayList<>();
        collectLandingNodes(panel, found);
        int[] panelLocation = new int[2];
        panel.getLocationOnScreen(panelLocation);
        for (int i = 0; i < found.size(); i++) {
            View view = found.get(i);
            LandingNode node = new LandingNode(view, i, density);
            int[] location = new int[2];
            view.getLocationOnScreen(location);
            node.centerX = (location[0] - panelLocation[0]) / density
                    + view.getWidth() / (2.0 * density);
            node.centerY = (location[1] - panelLocation[1]) / density
                    + view.getHeight() / (2.0 * density);
            landingNodes.add(node);
        }
    }

    private void collectLandingNodes(View view, List<View> out) {
        if ("sheet_landing".equals(view.getTag())) {
            out.add(view);
            return;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                collectLandingNodes(group.getChildAt(i), out);
            }
        }
    }

    private void startLoop() {
        if (running) return;
        running = true;
        lastFrame = 0L;
        Choreographer.getInstance().postFrameCallback(this);
    }

    @Override public void doFrame(long frameTimeNanos) {
        if (!running || panel == null) return;
        if (lastFrame == 0L) lastFrame = frameTimeNanos;
        double dt = (frameTimeNanos - lastFrame) / 1_000_000_000.0;
        lastFrame = frameTimeNanos;
        sheetElapsed += dt;

        if (sheetOpen) {
            for (LandingNode node : landingNodes) {
                if (!node.activated && sheetElapsed >= node.delay) {
                    node.activated = true;
                    node.zDepth.target = 0.0;
                    node.scale.target = 1.0;
                    node.opacity.target = 1.0;
                }
            }
        }

        sheetY.step(dt);
        fabScaleSpring.step(dt);
        boolean allBlocksSettled = true;
        for (LandingNode node : landingNodes) {
            node.zDepth.step(dt);
            node.scale.step(dt);
            node.opacity.step(dt);
            if (!node.zDepth.isSettled(0.05)
                    || !node.scale.isSettled(0.0006)
                    || !node.opacity.isSettled(0.002)) {
                allBlocksSettled = false;
            }
        }

        renderSheetFrame();
        boolean sheetSettled = sheetY.isSettled(0.06)
                && fabScaleSpring.isSettled(0.001)
                && allBlocksSettled;

        if (!sheetSettled) {
            Choreographer.getInstance().postFrameCallback(this);
            return;
        }

        running = false;
        lastFrame = 0L;
        if (sheetOpen) {
            snapOpen();
        } else {
            snapClosed();
            Runnable callback = exitCallback;
            exitCallback = null;
            if (callback != null) callback.run();
        }
    }

    private void renderSheetFrame() {
        if (panel == null) return;
        double y = Math.max(0.0, sheetY.value);
        double closedY = viewportHeight + 28.0;
        double p = clamp(1.0 - y / closedY, 0.0, 1.0);
        progress = p;

        panel.setTranslationY((float) (y * density));
        panel.invalidateOutline();

        renderLandingNodes();
        setUnderlyingProgress(p);
        invalidate();
    }

    private void renderLandingNodes() {
        double perspective = 760.0;
        double originX = panel.getWidth() / (2.0 * density);
        double originY = panel.getHeight() / density * 0.42;

        for (LandingNode node : landingNodes) {
            double z = node.zDepth.value;
            double s = node.scale.value;
            double op = clamp(node.opacity.value, 0.0, 1.0);
            double altitudeRatio = clamp(z / node.startZ, 0.0, 1.0);
            double blurPx = altitudeRatio > 0.015 ? altitudeRatio * 3.8 : 0.0;

            // CSS perspective(760px) + translateZ(z), preserving the same projection.
            double perspectiveScale = perspective / (perspective - z);
            node.view.setScaleX((float) (s * perspectiveScale));
            node.view.setScaleY((float) (s * perspectiveScale));
            node.view.setTranslationX((float) (
                    (node.centerX - originX) * (perspectiveScale - 1.0) * density));
            node.view.setTranslationY((float) (
                    (node.centerY - originY) * (perspectiveScale - 1.0) * density));
            node.view.setAlpha((float) op);

            if (Build.VERSION.SDK_INT >= 31) {
                int blurLevel = blurPx <= 0.05 ? 0
                        : (int) Math.min(8.0, Math.max(1.0,
                                Math.round((blurPx / 3.8) * 8.0)));
                if (blurLevel != node.appliedBlurLevel) {
                    node.view.setRenderEffect(blurLevel == 0
                            ? null : node.blurEffects[blurLevel]);
                    node.appliedBlurLevel = blurLevel;
                }
            }
            if (Build.VERSION.SDK_INT >= 28) {
                int shadowAlpha = (int) Math.round(255.0 * altitudeRatio * 0.42);
                int shadowColor = Color.argb(shadowAlpha, 0, 0, 0);
                node.view.setOutlineAmbientShadowColor(shadowColor);
                node.view.setOutlineSpotShadowColor(shadowColor);
                node.view.setElevation(dp(altitudeRatio * 26.0));
                node.view.setTranslationZ(dp(altitudeRatio * 14.0));
            }
        }
    }

    private void snapOpen() {
        sheetY.value = 0.0;
        sheetY.velocity = 0.0;
        for (LandingNode node : landingNodes) {
            node.zDepth.value = 0.0;
            node.scale.value = 1.0;
            node.opacity.value = 1.0;
            if (Build.VERSION.SDK_INT >= 31) {
                node.view.setRenderEffect(null);
                node.appliedBlurLevel = 0;
            }
            node.view.setElevation(0.0f);
            node.view.setTranslationZ(0.0f);
        }
        renderSheetFrame();
    }

    private void snapClosed() {
        sheetY.value = viewportHeight + 28.0;
        sheetY.velocity = 0.0;
        for (LandingNode node : landingNodes) {
            node.zDepth.value = node.startZ;
            node.scale.value = node.startScale;
            node.opacity.value = 0.0;
            if (Build.VERSION.SDK_INT >= 31) {
                node.view.setRenderEffect(null);
                node.appliedBlurLevel = 0;
            }
            node.view.setElevation(0.0f);
            node.view.setTranslationZ(0.0f);
        }
        renderSheetFrame();
        panel.setVisibility(View.INVISIBLE);
        setUnderlyingProgress(0.0);
    }

    private void setUnderlyingProgress(double p) {
        MainActivity.setUnderlyingSheetProgress((float) p);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int alpha = (int) Math.round(255.0 * clamp(progress * 0.64, 0.0, 1.0));
        if (alpha > 0) {
            scrimPaint.setColor(Color.BLACK);
            scrimPaint.setAlpha(alpha);
            canvas.drawRect(0.0f, 0.0f, getWidth(), getHeight(), scrimPaint);
        }
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (!started && panel != null) {
            viewportHeight = h / (double) density;
            sheetY.value = viewportHeight + 28.0;
            sheetY.target = sheetY.value;
            panel.setTranslationY((float) (sheetY.value * density));
            panel.invalidateOutline();
        }
    }

    private float dp(double value) {
        return (float) (value * density);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
