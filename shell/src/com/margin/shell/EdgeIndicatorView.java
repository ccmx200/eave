package com.margin.shell;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** 全屏但不接收触摸，只画边缘手势的跟手箭头/光带。 */
public class EdgeIndicatorView extends View {

    public static final int SIDE_LEFT = 0, SIDE_RIGHT = 1, SIDE_BOTTOM = 2, SIDE_TOP = 3;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private int side = SIDE_LEFT;
    private float progress = 0f;

    public EdgeIndicatorView(Context c) {
        super(c);
        setClickable(false);
        setFocusable(false);
    }

    public void update(int side, float progress) {
        this.side = side;
        this.progress = Math.max(0f, Math.min(1f, progress));
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        if (progress <= 0.01f) return;
        float w = getWidth(), h = getHeight();
        float a = Math.min(0.9f, 0.12f + progress * 0.75f);
        int col = ((int) (a * 255) << 24) | 0x00AEEC;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(col);
        float bar = dp(5);
        float length = dp(150) + dp(170) * progress;

        if (side == SIDE_LEFT || side == SIDE_RIGHT) {
            boolean left = side == SIDE_LEFT;
            float x = left ? dp(2) : w - dp(2) - bar;
            float cy = h / 2f;
            c.drawRoundRect(x, cy - length / 2f, x + bar, cy + length / 2f,
                    bar / 2f, bar / 2f, paint);
            // 箭头
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2.4f));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(0xFF00AEEC);
            float cx = left ? dp(18) : w - dp(18);
            float r = dp(11);
            path.reset();
            if (left) {
                path.moveTo(cx + r * 0.45f, cy - r);
                path.lineTo(cx - r * 0.45f, cy);
                path.lineTo(cx + r * 0.45f, cy + r);
            } else {
                path.moveTo(cx - r * 0.45f, cy - r);
                path.lineTo(cx + r * 0.45f, cy);
                path.lineTo(cx - r * 0.45f, cy + r);
            }
            c.drawPath(path, paint);
        } else {
            boolean bottom = side == SIDE_BOTTOM;
            float y = bottom ? h - dp(2) - bar : dp(2);
            float cx = w / 2f;
            c.drawRoundRect(cx - length / 2f, y, cx + length / 2f, y + bar,
                    bar / 2f, bar / 2f, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2.4f));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(0xFF00AEEC);
            float cy = bottom ? h - dp(18) : dp(18);
            float r = dp(11);
            path.reset();
            if (bottom) {
                path.moveTo(cx - r, cy + r * 0.45f);
                path.lineTo(cx, cy - r * 0.45f);
                path.lineTo(cx + r, cy + r * 0.45f);
            } else {
                path.moveTo(cx - r, cy - r * 0.45f);
                path.lineTo(cx, cy + r * 0.45f);
                path.lineTo(cx + r, cy - r * 0.45f);
            }
            c.drawPath(path, paint);
        }
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }
}
