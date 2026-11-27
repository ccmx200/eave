package com.margin.shell;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** 控制中心里的横向滑条，轨道/填充/百分比都自绘。 */
public class HSlider extends View {

    public interface OnChange { void onChange(int value); }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final String label;
    private int value = 50;
    private int accent = 0xFF0080FF;
    private OnChange onChange;

    public HSlider(Context c, String label) {
        super(c);
        this.label = label;
        setClickable(true);
    }

    public void setValue(int v) {
        value = Math.max(0, Math.min(100, v));
        invalidate();
    }

    public void setAccent(int color) { accent = color; invalidate(); }

    public void setOnChange(OnChange c) { onChange = c; }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), (int) dp(46));
    }

    @Override protected void onDraw(Canvas c) {
        float pad = dp(2);
        float trackH = dp(14);
        float cy = getHeight() / 2f;
        rect.set(pad, cy - trackH / 2f, getWidth() - pad, cy + trackH / 2f);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFE8EAED);
        c.drawRoundRect(rect, trackH / 2f, trackH / 2f, paint);

        float w = (getWidth() - pad * 2) * (value / 100f);
        rect.set(pad, cy - trackH / 2f, pad + w, cy + trackH / 2f);
        paint.setColor(accent);
        c.drawRoundRect(rect, trackH / 2f, trackH / 2f, paint);

        paint.setTextSize(dp(12));
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setColor(0xFF4B5563);
        c.drawText(label, dp(12), dp(16), paint);

        String pct = value + "%";
        paint.setTextAlign(Paint.Align.RIGHT);
        paint.setColor(0xFF17181A);
        c.drawText(pct, getWidth() - dp(12), dp(16), paint);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_MOVE:
                float frac = Math.max(0f, Math.min(1f, e.getX() / Math.max(1, getWidth())));
                int v = Math.round(frac * 100f);
                if (v != value) {
                    value = v;
                    invalidate();
                    if (onChange != null) onChange.onChange(v);
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                return true;
        }
        return super.onTouchEvent(e);
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }
}
