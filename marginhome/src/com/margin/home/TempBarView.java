package com.margin.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

/** 三天预报里的温度区间条：低对比轨道 + 柔和蓝灰区间。 */
public class TempBarView extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private float dayMin = 0, dayMax = 0, allMin = -10, allMax = 10;
    private boolean available = true;

    public TempBarView(Context c) { this(c, null); }

    public TempBarView(Context c, AttributeSet a) {
        super(c, a);
    }

    public void setRange(float dayMin, float dayMax, float allMin, float allMax) {
        available = !Float.isNaN(dayMin) && !Float.isInfinite(dayMin)
                && !Float.isNaN(dayMax) && !Float.isInfinite(dayMax)
                && !Float.isNaN(allMin) && !Float.isInfinite(allMin)
                && !Float.isNaN(allMax) && !Float.isInfinite(allMax);
        if (available) {
            this.dayMin = Math.min(dayMin, dayMax);
            this.dayMax = Math.max(dayMin, dayMax);
            this.allMin = Math.min(allMin, allMax);
            this.allMax = Math.max(allMin, allMax);
        }
        invalidate();
    }

    public void setAvailable(boolean available) {
        this.available = available;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float r = h / 2f;
        float inset = h * 0.20f;
        boolean night = Colors.isNight();

        paint.setShader(null);
        paint.setColor(night ? 0x28FFFFFF : 0x1A6E7580);
        rect.set(inset, 0, w - inset, h);
        canvas.drawRoundRect(rect, r, r, paint);

        if (!available) return;

        float span = Math.max(6f, allMax - allMin);
        float min = allMin;
        float start = Math.max(0f, Math.min(1f, (dayMin - min) / span));
        float end = Math.max(start, Math.min(1f, (dayMax - min) / span));
        float usable = w - inset * 2f;
        float left = inset + start * usable;
        float right = inset + end * usable;

        float minWidth = Math.max(h * 1.2f, w * 0.12f);
        boolean samePoint = Math.abs(dayMax - dayMin) < 0.01f;
        if (samePoint) {
            float center = (left + right) * 0.5f;
            left = center - h * 0.75f;
            right = center + h * 0.75f;
        } else if (right - left < minWidth) {
            if (right + (minWidth - (right - left)) <= w - inset) {
                right = left + minWidth;
            } else {
                left = right - minWidth;
            }
        }

        paint.setShader(new LinearGradient(left, 0, right, 0,
                night ? 0xFF769DC0 : 0xFF6B98C2,
                night ? 0xFFE0E8F2 : 0xFF3F709F, Shader.TileMode.CLAMP));
        rect.set(left, 0, right, h);
        canvas.drawRoundRect(rect, r, r, paint);

        paint.setShader(null);
        paint.setColor(night ? 0xFFF0F5FA : 0xFF35739F);
        if (samePoint) {
            canvas.drawCircle((left + right) * 0.5f, h * 0.5f,
                    Math.max(2.2f, h * 0.36f), paint);
        } else {
            float dot = Math.max(2.0f, h * 0.30f);
            canvas.drawCircle(left, h * 0.5f, dot, paint);
            canvas.drawCircle(right, h * 0.5f, dot, paint);
        }
    }
}
