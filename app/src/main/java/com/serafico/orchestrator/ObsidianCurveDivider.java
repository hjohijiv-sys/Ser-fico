package com.serafico.orchestrator;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

/** Subtle downward-curved section boundary for the Obsidian Slate surfaces. */
public final class ObsidianCurveDivider extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final float density;

    public ObsidianCurveDivider(Context context) {
        this(context, null);
    }

    public ObsidianCurveDivider(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public ObsidianCurveDivider(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        density = getResources().getDisplayMetrics().density;
        paint.setColor(0x14FFFFFF);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, density));
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float width = getWidth();
        float height = getHeight();
        if (width <= 0f || height <= 0f) return;
        float inset = paint.getStrokeWidth() * 0.5f;
        float edgeY = Math.max(inset, height * 0.12f);
        path.reset();
        path.moveTo(inset, edgeY);
        path.quadTo(width * 0.5f, height * 1.42f, width - inset, edgeY);
        canvas.drawPath(path, paint);
    }
}
