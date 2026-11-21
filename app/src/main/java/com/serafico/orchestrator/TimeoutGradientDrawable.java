package com.serafico.orchestrator;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * Two precisely positioned, overlapping corner fades based on the supplied
 * AbsentMotion reference: teal below coral, both fading to transparency.
 */
public final class TimeoutGradientDrawable extends Drawable {
    private static final int BASE = Color.rgb(30, 33, 33);       // #1E2121
    private static final int TEAL = Color.rgb(42, 157, 143);     // #2A9D8F
    private static final int CORAL = Color.rgb(231, 111, 81);    // #E76F51
    private static final int OUTLINE = Color.rgb(83, 108, 108);  // #536C6C

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint overlay = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final float radius;
    private final float strokeWidth;
    private LinearGradient tealGradient;
    private LinearGradient coralGradient;

    public TimeoutGradientDrawable(float density) {
        radius = 12f * density;
        strokeWidth = 1f * density;
        fill.setColor(BASE);
        stroke.setColor(OUTLINE);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(strokeWidth);
    }

    @Override protected void onBoundsChange(Rect bounds) {
        super.onBoundsChange(bounds);
        float left = bounds.left;
        float top = bounds.top;
        float endX = left + bounds.width() * 0.35307324f;
        float endY = top + bounds.height() * 0.48795015f;
        tealGradient = new LinearGradient(left, top, endX, endY,
            TEAL, 0x00FFFFFF, Shader.TileMode.CLAMP);
        coralGradient = new LinearGradient(left, top, endX, endY,
            CORAL, 0x00FFFFFF, Shader.TileMode.CLAMP);
    }

    @Override public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        rect.set(bounds.left + strokeWidth / 2f, bounds.top + strokeWidth / 2f,
            bounds.right - strokeWidth / 2f, bounds.bottom - strokeWidth / 2f);

        int save = canvas.save();
        canvas.clipRect(bounds);
        fill.setShader(null);
        canvas.drawRoundRect(rect, radius, radius, fill);

        overlay.setShader(tealGradient);
        canvas.drawRoundRect(rect, radius, radius, overlay);

        // The coral pass intentionally sits above the teal pass, matching the XML layer order.
        overlay.setShader(coralGradient);
        canvas.drawRoundRect(rect, radius, radius, overlay);
        overlay.setShader(null);

        canvas.drawRoundRect(rect, radius, radius, stroke);
        canvas.restoreToCount(save);
    }

    @Override public void setAlpha(int alpha) {
        fill.setAlpha(alpha);
        overlay.setAlpha(alpha);
        stroke.setAlpha(alpha);
        invalidateSelf();
    }

    @Override public void setColorFilter(android.graphics.ColorFilter colorFilter) {
        fill.setColorFilter(colorFilter);
        overlay.setColorFilter(colorFilter);
        stroke.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}