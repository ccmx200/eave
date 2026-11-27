package com.margin.home;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

/** ColorOS 风格的流体波纹：三层正弦水波，颜色跟随封面主色。 */
public class WaveView extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private float phase = 0f;
    private float amplitude = 1f;
    private int accent = 0xFF3A7BD5;
    private ValueAnimator animator;
    private long lastPaintAt;

    public WaveView(Context c) { this(c, null); }

    public WaveView(Context c, AttributeSet a) {
        super(c, a);
        start();
    }

    public void setAccent(int color) {
        accent = color;
        invalidate();
    }

    public void setEnergy(float v) {
        amplitude = Math.max(0.15f, Math.min(1.6f, v));
    }

    private void start() {
        animator = ValueAnimator.ofFloat(0f, (float) (Math.PI * 2));
        animator.setDuration(7000);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) {
                phase = (float) a.getAnimatedValue();
                long now = android.os.SystemClock.uptimeMillis();
                if (now - lastPaintAt >= 33) { lastPaintAt = now; invalidate(); }
            }
        });
        animator.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (animator != null) animator.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        for (int layer = 0; layer < 3; layer++) {
            float freq = 1.1f + layer * 0.55f;
            float amp = h * (0.045f + layer * 0.02f) * amplitude;
            float base = h * (0.55f + layer * 0.12f);
            float alpha = 0.35f - layer * 0.08f;
            int c1 = PaletteUtil.withAlpha(accent, alpha);
            int c2 = PaletteUtil.withAlpha(accent, 0f);
            paint.setShader(new LinearGradient(0, base - amp * 2, 0, h, c1, c2, Shader.TileMode.CLAMP));
            path.reset();
            path.moveTo(0, h);
            path.lineTo(0, base);
            for (float x = 0; x <= w; x += 6) {
                double y = base + Math.sin((x / w) * Math.PI * 2 * freq + phase + layer * 1.7) * amp
                        + Math.sin((x / w) * Math.PI * 2 * (freq * 0.5f) - phase * 0.7) * amp * 0.45;
                path.lineTo(x, (float) y);
            }
            path.lineTo(w, h);
            path.close();
            canvas.drawPath(path, paint);
        }
    }
}
