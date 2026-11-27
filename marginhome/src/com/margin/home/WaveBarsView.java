package com.margin.home;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

/** 聆听波形：五根圆角竖条，相位错开上下跳（对齐 ColorOS 小布聆听时的动效）。 */
public class WaveBarsView extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float phase = 0f;
    private ValueAnimator anim;
    private long lastPaintAt;
    private int color = Colors.primary();
    private boolean colorOverridden = false;   // 外部显式设色时不再跟随夜间模式
    /** 有真实麦克风电平时优先跟随它，否则退化成匀速波浪。 */
    private boolean useMic = false;
    private float mic = 0f;

    public WaveBarsView(Context c) { this(c, null); }

    public WaveBarsView(Context c, AttributeSet a) {
        super(c, a);
        paint.setColor(color);
    }

    public void setUseMic(boolean b) { useMic = b; }

    public void setBarColor(int c) {
        color = c;
        colorOverridden = true;
        paint.setColor(c);
        invalidate();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (anim == null) {
            anim = ValueAnimator.ofFloat(0f, (float) (Math.PI * 2));
            anim.setDuration(900);
            anim.setRepeatCount(ValueAnimator.INFINITE);
            anim.setInterpolator(new LinearInterpolator());
            anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(ValueAnimator a) {
                    phase = (Float) a.getAnimatedValue();
                    long now = android.os.SystemClock.uptimeMillis();
                    if (now - lastPaintAt >= 33) { lastPaintAt = now; invalidate(); }
                }
            });
        }
        if (!anim.isStarted()) anim.start();
    }

    @Override protected void onDetachedFromWindow() {
        if (anim != null) anim.cancel();
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        // 未显式设色时每帧跟随语义色，夜航切换后下一帧自动生效。
        if (!colorOverridden) paint.setColor(Colors.primary());
        int bars = 5;
        float gap = w / (float) bars;
        float barW = Math.max(2f, gap * 0.34f);
        float amp = useMic ? Assistant.micLevel : 0f;
        for (int i = 0; i < bars; i++) {
            float s = (float) Math.sin(phase + i * 0.9);
            float wave = 0.30f + 0.70f * (s * 0.5f + 0.5f);
            // 交替条跟随麦克风、其余保持波浪，看起来更像"有声音在进来"
            float factor;
            if (useMic && amp > 0.02f) {
                float local = amp * (i % 2 == 0 ? 1.0f : 0.72f);
                factor = Math.min(1f, 0.28f + local * 1.25f + wave * 0.22f);
            } else {
                factor = wave;
            }
            float bh = h * factor;
            float cx = gap * (i + 0.5f);
            float top = (h - bh) / 2f;
            canvas.drawRoundRect(cx - barW / 2f, top, cx + barW / 2f, top + bh,
                    barW / 2f, barW / 2f, paint);
        }
    }
}
