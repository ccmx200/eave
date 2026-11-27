package com.margin.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

/** 封面背后的光晕，随播放脉动。 */
public class GlowView extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int accent = 0xFF3A7BD5;
    private float pulse = 1f;

    public GlowView(Context c) { this(c, null); }

    public GlowView(Context c, AttributeSet a) { super(c, a); }

    public void setAccent(int color) {
        accent = color;
        invalidate();
    }

    public void setPulse(float p) {
        pulse = p;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        float r = Math.min(cx, cy) * (0.95f + 0.12f * pulse);
        int inner = PaletteUtil.withAlpha(accent, 0.55f * pulse);
        int outer = PaletteUtil.withAlpha(accent, 0f);
        paint.setShader(new RadialGradient(cx, cy, r, inner, outer, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy, r, paint);
    }
}
