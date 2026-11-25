package com.serafico.orchestrator;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/** Flat configured-timeout chip matching the technical log-console reference. */
public final class TimeoutGradientDrawable extends Drawable {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final float density;

    public TimeoutGradientDrawable(int paletteIndex, float density) {
        this.density = density;
    }

    @Override public void draw(Canvas canvas) {
        android.graphics.Rect bounds = getBounds();
        if (bounds.isEmpty()) return;
        rect.set(bounds.left, bounds.top, bounds.right, bounds.bottom);
        float radius = 3f * density;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF171A20);
        canvas.drawRoundRect(rect, radius, radius, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(density);
        paint.setColor(0xFF323846);
        canvas.drawRoundRect(rect, radius, radius, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFF2B84B);
        canvas.drawRect(bounds.left, bounds.top, bounds.left + 2f * density, bounds.bottom, paint);
    }

    @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}