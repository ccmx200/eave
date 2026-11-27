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

    public TempBarView(Context c) { this(c, null); }

    public TempBarView(Context c, AttributeSet a) {
        super(c, a);
    }

    public void setRange(float dayMin, float dayMax, float allMin, float allMax) {
        this.dayMin = dayMin;
        this.dayMax = dayMax;
        this.allMin = allMin;
        this.allMax = allMax;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth(), h = getHeight();
        float r = h / 2f;
        boolean night = Colors.isNight();
        paint.setShader(null);
        paint.setColor(night ? 0x22FFFFFF : 0x14000000);
        rect.set(0, 0, w, h);
        canvas.drawRoundRect(rect, r, r, paint);

        float span = Math.max(1f, allMax - allMin);
        float start = Math.max(0f, (dayMin - allMin) / span);
        float end = Math.min(1f, (dayMax - allMin) / span);
        float left = start * w;
        float right = Math.max(left + h, end * w);
        paint.setShader(new LinearGradient(left, 0, right, 0,
                night ? 0xFF8FA8C8 : 0xFFA8BDD6,
                night ? 0xFFB6C6DA : 0xFF6E8CB8, Shader.TileMode.CLAMP));
        rect.set(left, 0, right, h);
        canvas.drawRoundRect(rect, r, r, paint);
    }
}
