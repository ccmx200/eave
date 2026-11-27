package com.margin.home;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

/** 播放中的三根音律条，颜色跟随强调色。 */
public class EqualizerView extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final float[] phases = {0f, 2.1f, 4.2f};
    private float phase = 0f;
    private boolean active = false;
    private int accent = 0xFF00AEEC;
    private ValueAnimator animator;

    public EqualizerView(Context c) { this(c, null); }

    public EqualizerView(Context c, AttributeSet a) {
        super(c, a);
        animator = ValueAnimator.ofFloat(0f, (float) (Math.PI * 2));
        animator.setDuration(1400);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            private long last = 0L;
            @Override public void onAnimationUpdate(ValueAnimator a) {
                phase = (float) a.getAnimatedValue();
                if (active) {
                long now = android.os.SystemClock.uptimeMillis();
                if (now - last < 50) return;
                last = now;
                invalidate();
            }
            }
        });
        animator.start();
    }

    public void setActive(boolean a) {
        if (active != a) { active = a; invalidate(); }
    }

    public void setAccent(int color) { accent = color; invalidate(); }

    @Override
    protected void onDetachedFromWindow() {
        if (animator != null) animator.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!active) return;
        float w = getWidth(), h = getHeight();
        float barW = w / 5f;
        paint.setColor(accent);
        for (int i = 0; i < 3; i++) {
            float level = 0.35f + 0.65f * (0.5f + 0.5f * (float) Math.sin(phase * 1.6f + phases[i]));
            float bh = h * level;
            float left = i * barW * 1.6f;
            rect.set(left, h - bh, left + barW, h);
            canvas.drawRoundRect(rect, barW / 2f, barW / 2f, paint);
        }
    }
}
