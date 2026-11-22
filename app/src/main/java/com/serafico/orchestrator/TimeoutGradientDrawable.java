package com.serafico.orchestrator;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;\nimport android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/** Reproduces the three CSS timeout-card gradient palettes from the approved HTML reference. */
public final class TimeoutGradientDrawable extends Drawable {
    private static final int BASE = Color.rgb(32, 38, 38);
    private static final float[] LINEAR_STOPS = {0f, 0.58f, 1f};
    private static final float[] RADIAL_STOPS = {0f, 0.24f, 0.48f, 0.76f};

    private static final int[][] PALETTES = {
        // Coral / Terracotta
        {0xF5E8725C, 0xB8C4624F, 0x5C764841, 0x00202626,
         0x47A65648, 0xF5202626, 0xFF202626},
        // Sage / Ice Mint
        {0xEBA4C1BA, 0xAD7E9A94, 0x57745C5A, 0x00202626,
         0x40748E89, 0xF5202626, 0xFF202626},
        // Teal / Turquoise
        {0xF23E948A, 0xB8317A72, 0x5C264C4A, 0x00202626,
         0x422E7069, 0xF5202626, 0xFF202626}
    };

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final int[] colors;

    public TimeoutGradientDrawable(int paletteIndex) {
        int safeIndex = ((paletteIndex % PALETTES.length) + PALETTES.length) % PALETTES.length;\n        colors = PALETTES[safeIndex];
    }

    @Override public void draw(Canvas canvas) {
        android.graphics.Rect b = getBounds();
        if (b.isEmpty()) return;

        float left = b.left;
        float top = b.top;
        float width = b.width();
        float height = b.height();
        float radius = dp(17);
        rect.set(left, top, b.right, b.bottom);

        int save = canvas.save();
        Path clip = new Path();\n        clip.addRoundRect(rect, radius, radius, Path.Direction.CW);\n        canvas.clipPath(clip);

        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(BASE);
        canvas.drawRoundRect(rect, radius, radius, paint);

        // CSS linear-gradient(145deg, ...): preserve its direction and stop positions.
        double angle = Math.toRadians(145.0);
        float dx = (float) Math.sin(angle);
        float dy = (float) -Math.cos(angle);
        float lineLength = Math.abs(width * dx) + Math.abs(height * dy);
        float cx = left + width * 0.5f;
        float cy = top + height * 0.5f;
        float sx = cx - dx * lineLength * 0.5f;
        float sy = cy - dy * lineLength * 0.5f;
        float ex = cx + dx * lineLength * 0.5f;
        float ey = cy + dy * lineLength * 0.5f;
        paint.setShader(new LinearGradient(sx, sy, ex, ey,
            new int[]{colors[4], colors[5], colors[6]}, LINEAR_STOPS, Shader.TileMode.CLAMP));
        canvas.drawRect(rect, paint);

        // CSS radial-gradient(115% 95% at 14% 6%, ...), rendered as an ellipse.
        float radialCx = left + width * 0.14f;
        float radialCy = top + height * 0.06f;
        float radiusX = width * 1.15f;
        float radiusY = height * 0.95f;
        RadialGradient radial = new RadialGradient(0f, 0f, 1f,
            new int[]{colors[0], colors[1], colors[2], colors[3]},
            RADIAL_STOPS, Shader.TileMode.CLAMP);
        Matrix matrix = new Matrix();
        matrix.setScale(1f / radiusX, 1f / radiusY);
        matrix.postTranslate(-radialCx / radiusX, -radialCy / radiusY);
        radial.setLocalMatrix(matrix);
        paint.setShader(radial);
        canvas.drawRect(rect, paint);
        paint.setShader(null);

        // CSS border and subtle inset top highlight.
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1.5f));
        paint.setColor(Color.rgb(60, 66, 68));
        canvas.drawRoundRect(rect, radius, radius, paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1f));
        paint.setColor(0x24FFFFFF);
        rect.inset(dp(0.7f), dp(0.7f));
        canvas.drawLine(left + radius, top + dp(0.7f),
            b.right - radius, top + dp(0.7f), paint);

        canvas.restoreToCount(save);
        rect.set(left, top, b.right, b.bottom);
    }

    private float dp(float value) {
        return value * getBounds().height() / 92f;
    }

    @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter colorFilter) { paint.setColorFilter(colorFilter); invalidateSelf(); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}