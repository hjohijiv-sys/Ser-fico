package com.serafico.orchestrator;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.BlurMaskFilter;
import android.util.AttributeSet;
import android.view.View;

/** Draws the two CSS box-shadow layers used by the floating navigation dock. */
public final class NavDockShadowView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF dock = new RectF();
    private final float density;

    public NavDockShadowView(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float side = 16f * density;
        float top = 24f * density;
        float bottom = 88f * density;
        float radius = 6f * density;
        dock.set(side, top, getWidth() - side, bottom);

        // CSS: 0 18px 40px rgba(0,0,0,.96) and 0 6px 16px rgba(0,0,0,.9).
        paint.setColor(0xF5000000);
        paint.setStyle(Paint.Style.FILL);
        paint.setMaskFilter(new BlurMaskFilter(20f * density, BlurMaskFilter.Blur.NORMAL));
        canvas.save();
        canvas.translate(0f, 18f * density);
        canvas.drawRoundRect(dock, radius, radius, paint);
        canvas.restore();

        paint.setColor(0xE6000000);
        paint.setMaskFilter(new BlurMaskFilter(8f * density, BlurMaskFilter.Blur.NORMAL));
        canvas.save();
        canvas.translate(0f, 6f * density);
        canvas.drawRoundRect(dock, radius, radius, paint);
        canvas.restore();
        paint.setMaskFilter(null);

        paint.setColor(0xFF0C0D10);
        canvas.drawRoundRect(dock, radius, radius, paint);
        paint.setColor(0xFF323846);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1f * density);
        canvas.drawRoundRect(dock, radius, radius, paint);
        paint.setStyle(Paint.Style.FILL);
    }
}