package com.margin.home;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * 小布背后的彩色光晕：直接用 ColorOS 助手 APK 里抠出来的渐变图（GlowButton-828.coz 里的 540px 图），
 * 旋转 + 呼吸，再套一层径向 alpha 蒙版做柔边。
 */
public class HaloView extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mask = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Bitmap sheet;
    private BitmapShader shader;
    private float phase = 0f;
    private float breath = 1f;
    private float strength = 0.55f;
    private ValueAnimator spin;
    private ValueAnimator breathe;
    private long lastPaintAt;
    /** 光晕是大面积渐变，限制到约 24fps，避免和价值 60fps 的动画抢合成。 */
    private void paintThrottled() {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastPaintAt < 42) return;
        lastPaintAt = now;
        invalidate();
    }

    public HaloView(Context c) { this(c, null); }

    public HaloView(Context c, AttributeSet a) {
        super(c, a);
        // 大面积渐变 + saveLayer 必须走硬件层；软件层在 MT8167 上会吃掉一到两个核。
        setLayerType(View.LAYER_TYPE_HARDWARE, null);
        try {
            sheet = BitmapFactory.decodeStream(c.getAssets().open("glow_sheet.png"));
        } catch (Throwable ignored) { }
        if (sheet != null) {
            shader = new BitmapShader(sheet, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        }
    }

    public void setStrength(float s) {
        strength = s;
        invalidate();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (spin == null) {
            spin = ValueAnimator.ofFloat(0f, 1f);
            spin.setDuration(16000);
            spin.setRepeatCount(ValueAnimator.INFINITE);
            spin.setInterpolator(new LinearInterpolator());
            spin.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(ValueAnimator a) {
                    phase = (Float) a.getAnimatedValue();
                    paintThrottled();
                }
            });
        }
        if (!spin.isStarted()) spin.start();
        if (breathe == null) {
            breathe = ValueAnimator.ofFloat(0.92f, 1.06f, 0.92f);
            breathe.setDuration(2800);
            breathe.setRepeatCount(ValueAnimator.INFINITE);
            breathe.setInterpolator(new LinearInterpolator());
            breathe.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(ValueAnimator a) {
                    breath = (Float) a.getAnimatedValue();
                    paintThrottled();
                }
            });
        }
        if (!breathe.isStarted()) breathe.start();
    }

    @Override protected void onDetachedFromWindow() {
        if (spin != null) spin.cancel();
        if (breathe != null) breathe.cancel();
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float cx = w / 2f, cy = h / 2f;
        float r = Math.min(w, h) * 0.44f * breath;

        int save = canvas.saveLayer(0, 0, w, h, null, Canvas.ALL_SAVE_FLAG);

        if (shader != null) {
            // 把渐变图按旋转铺进来
            android.graphics.Matrix m = new android.graphics.Matrix();
            float sx = (r * 2.6f) / sheet.getWidth();
            m.postScale(sx, sx);
            m.postTranslate(cx - sheet.getWidth() * sx / 2f, cy - sheet.getHeight() * sx / 2f);
            m.postRotate(phase * 360f, cx, cy);
            shader.setLocalMatrix(m);
            paint.setShader(shader);
            paint.setAlpha((int) (255 * strength));
        } else {
            paint.setShader(new RadialGradient(cx, cy, r,
                    new int[]{0x99FF6FB5, 0x667C6BFF, 0x004FD8FF},
                    new float[]{0f, 0.6f, 1f}, Shader.TileMode.CLAMP));
        }
        canvas.drawCircle(cx, cy, r, paint);
        paint.setShader(null);

        // 径向蒙版：中心实、边缘透明
        mask.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        mask.setShader(new RadialGradient(cx, cy, r,
                new int[]{0xFF000000, 0xDD000000, 0x00000000},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy, r, mask);
        mask.setShader(null);
        mask.setXfermode(null);

        canvas.restoreToCount(save);
    }
}
