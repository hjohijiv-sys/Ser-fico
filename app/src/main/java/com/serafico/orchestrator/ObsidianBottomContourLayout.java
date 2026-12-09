package com.serafico.orchestrator;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.widget.LinearLayout;

/** Obsidian header surface with a contour restricted to its lower curved edge. */
public final class ObsidianBottomContourLayout extends LinearLayout {
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path surfacePath = new Path();
    private final Path contourPath = new Path();
    private final float density;

    public ObsidianBottomContourLayout(Context context) {
        this(context, null);
    }

    public ObsidianBottomContourLayout(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public ObsidianBottomContourLayout(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        density = getResources().getDisplayMetrics().density;
        setWillNotDraw(false);
        setBackground(null);
        fillPaint.setColor(0xFF0B0B0B);
        fillPaint.setStyle(Paint.Style.FILL);
        strokePaint.setColor(0x14FFFFFF);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(Math.max(1f, density));
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float width = getWidth();
        float height = getHeight();
        if (width <= 0f || height <= 0f) return;
        float radius = Math.min(16f * density, Math.min(width * 0.25f, height * 0.5f));
        float inset = strokePaint.getStrokeWidth() * 0.5f;

        surfacePath.reset();
        surfacePath.moveTo(0f, 0f);
        surfacePath.lineTo(width, 0f);
        surfacePath.lineTo(width, height - radius);
        surfacePath.quadTo(width, height, width - radius, height);
        surfacePath.lineTo(radius, height);
        surfacePath.quadTo(0f, height, 0f, height - radius);
        surfacePath.close();
        canvas.drawPath(surfacePath, fillPaint);

        contourPath.reset();
        contourPath.moveTo(inset, height - radius);
        contourPath.quadTo(inset, height - inset, radius, height - inset);
        contourPath.lineTo(width - radius, height - inset);
        contourPath.quadTo(width - inset, height - inset, width - inset, height - radius);
        canvas.drawPath(contourPath, strokePaint);
    }
}
