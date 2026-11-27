package com.margin.shell;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

/**
 * 滑条（横 / 竖）。
 *
 * 竖向用于控制中心：
 *   ┌──────────┐
 *   │   54%    │  ← 数值在轨道上方（不压在轨道里）
 *   │  ┃┃┃┃┃   │  ← 56dp 宽圆角轨道，右侧对齐面板内边距
 *   │  ┃┃┃┃┃   │
 *   │    ☀     │  ← 图标在轨道下方，不受填充高度影响
 *   └──────────┘
 * 拖动时只有白色圆钮在动，轨道本身保持克制。
 */
public class PillSlider extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private int max = 100;
    private int value = 50;
    private String icon = "";
    private int iconType = 0;
    private String suffix = "";
    private boolean showValue = true;
    private int accent = 0xFF0080FF;
    private int trackColor = 0x14000000;
    private int valueColor = 0xFF6B7280;
    private int trackDp = 22;
    private int thumbDp = 12;
    private boolean showIcon = true;
    private boolean vertical = false;

    public interface OnChange { void onChange(int value, boolean fromUser); }

    private OnChange onChange;

    public PillSlider(Context c) { this(c, null); }

    public PillSlider(Context c, AttributeSet a) {
        super(c, a);
        setClickable(true);
    }

    public void setMax(int m) { max = Math.max(1, m); invalidate(); }

    public int getMax() { return max; }

    public void setValue(int v) {
        value = Math.max(0, Math.min(max, v));
        invalidate();
    }

    public int getValue() { return value; }

    public static final int ICON_NONE = 0;
    public static final int ICON_SUN = 1;
    public static final int ICON_VOLUME = 2;

    public void setIcon(String s) { icon = s == null ? "" : s; invalidate(); }

    /** 用矢量图标代替字符图标：1=太阳，2=喇叭。 */
    public void setIconType(int t) { iconType = t; invalidate(); }

    public void setSuffix(String s) { suffix = s == null ? "" : s; invalidate(); }

    public void setShowValue(boolean b) { showValue = b; invalidate(); }

    public void setAccent(int color) { accent = color; invalidate(); }

    /** 轨道粗细 / 圆钮半径（dp）。 */
    public void setThickness(int trackDp, int thumbDp) {
        this.trackDp = trackDp;
        this.thumbDp = thumbDp;
        invalidate();
    }

    public void setShowIcon(boolean b) { showIcon = b; invalidate(); }

    public void setTrackColor(int color) { trackColor = color; invalidate(); }

    public void setValueColor(int color) { valueColor = color; invalidate(); }

    public void setVertical(boolean v) { vertical = v; requestLayout(); invalidate(); }

    public void setOnChange(OnChange l) { onChange = l; }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        int h = MeasureSpec.getSize(hSpec);
        boolean exactW = MeasureSpec.getMode(wSpec) == MeasureSpec.EXACTLY;
        boolean exactH = MeasureSpec.getMode(hSpec) == MeasureSpec.EXACTLY;
        if (vertical) {
            setMeasuredDimension(exactW ? w : dp(trackDp + 40), exactH ? h : dp(260));
        } else {
            setMeasuredDimension(exactW ? w : dp(220), exactH ? h : dp(trackDp + 28));
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        if (vertical) { drawVertical(canvas); return; }
        drawHorizontal(canvas);
    }

    private void drawHorizontal(Canvas c) {
        float w = getWidth();
        float h = getHeight();
        float trackH = dp(trackDp);
        float top = (h - trackH) / 2f;
        float r = trackH / 2f;

        rect.set(0, top, w, top + trackH);
        paint.setColor(trackColor);
        c.drawRoundRect(rect, r, r, paint);

        float p = max <= 0 ? 0 : (float) value / max;
        float fillW = Math.max(trackH, w * p);
        rect.set(0, top, fillW, top + trackH);
        paint.setColor(accent);
        c.drawRoundRect(rect, r, r, paint);

        float cx = Math.min(w - r, Math.max(r, fillW));
        paint.setColor(0xFFFFFFFF);
        c.drawCircle(cx, h / 2f, dp(thumbDp), paint);

        paint.setColor(0xFFFFFFFF);
        paint.setTextSize(dp(15));
        paint.setFakeBoldText(true);
        if (showIcon && !icon.isEmpty()) {
            paint.setTextAlign(Paint.Align.LEFT);
            c.drawText(icon, dp(16), h / 2f + dp(5), paint);
        }
        if (showValue) {
            paint.setTextAlign(Paint.Align.RIGHT);
            paint.setTextSize(dp(13));
            paint.setFakeBoldText(false);
            paint.setColor(valueColor);
            c.drawText(value + suffix, w - dp(14), h / 2f + dp(4), paint);
        }
        paint.setFakeBoldText(false);
    }

    /** 竖向：数值写在轨道上部，矢量图标放进轨道底部；轨道是圆角矩形。 */
    private void drawVertical(Canvas c) {
        float w = getWidth();
        float h = getHeight();
        float trackW = dp(trackDp);
        float cx = w / 2f;
        float half = trackW / 2f;
        float r = dp(24);
        float top = dp(8);
        float bottom = h - dp(10);
        boolean light = accentLight();

        rect.set(cx - half, top, cx + half, bottom);
        paint.setColor(trackColor);
        c.drawRoundRect(rect, r, r, paint);

        float p = max <= 0 ? 0 : (float) value / max;
        float fillTop = bottom - (bottom - top) * p;
        if (p > 0.001f) {
            rect.set(cx - half, fillTop, cx + half, bottom);
            paint.setColor(accent);
            c.drawRoundRect(rect, r, r, paint);
        }

        // 百分比写在轨道上部：深色填充盖住时白字，白色填充/未盖住时深灰
        if (showValue) {
            boolean overFill = fillTop <= top + dp(10);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setColor(overFill && !light ? 0xFFFFFFFF : 0xFF4B5563);
            paint.setTextSize(dp(13));
            paint.setFakeBoldText(true);
            c.drawText(value + suffix, cx, top + dp(18), paint);
        }

        // 图标直接放进轨道底部
        if (iconType != ICON_NONE) {
            float iy = bottom - dp(18);
            float size = dp(18);
            boolean covered = p > 0.09f;
            int col = covered ? (light ? 0xFF4B5563 : 0xFFFFFFFF) : 0xFF6B7280;
            if (iconType == ICON_SUN) drawSun(c, cx, iy, size, col);
            else if (iconType == ICON_VOLUME) drawSpeaker(c, cx, iy, size, col);
        } else if (showIcon && !icon.isEmpty()) {
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(dp(15));
            paint.setFakeBoldText(true);
            paint.setColor(0xFF6B7280);
            c.drawText(icon, cx, bottom - dp(10), paint);
        }
        paint.setFakeBoldText(false);
    }

    private boolean accentLight() {
        int r = (accent >> 16) & 0xff;
        int g = (accent >> 8) & 0xff;
        int b = accent & 0xff;
        return (r * 299 + g * 587 + b * 114) / 1000 > 186;
    }

    private void drawSun(Canvas c, float cx, float cy, float size, int color) {
        Paint p = paint;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(1.6f));
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(color);
        float r = size * 0.27f;
        c.drawCircle(cx, cy, r, p);
        for (int i = 0; i < 8; i++) {
            double a = i * Math.PI / 4.0;
            float co = (float) Math.cos(a);
            float si = (float) Math.sin(a);
            c.drawLine(cx + co * (r + dp(2)), cy + si * (r + dp(2)),
                    cx + co * (r + dp(4.2f)), cy + si * (r + dp(4.2f)), p);
        }
        p.setStyle(Paint.Style.FILL);
        p.setStrokeCap(Paint.Cap.BUTT);
    }

    private void drawSpeaker(Canvas c, float cx, float cy, float size, int color) {
        Paint p = paint;
        p.setColor(color);
        float s = size / 2f;
        Path path = new Path();
        path.moveTo(cx - s * 0.85f, cy - s * 0.22f);
        path.lineTo(cx - s * 0.38f, cy - s * 0.22f);
        path.lineTo(cx - s * 0.02f, cy - s * 0.58f);
        path.lineTo(cx - s * 0.02f, cy + s * 0.58f);
        path.lineTo(cx - s * 0.38f, cy + s * 0.22f);
        path.lineTo(cx - s * 0.85f, cy + s * 0.22f);
        path.close();
        c.drawPath(path, p);

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(1.5f));
        p.setStrokeCap(Paint.Cap.ROUND);
        RectF arc = new RectF(cx - s * 0.08f, cy - s * 0.38f,
                cx + s * 0.66f, cy + s * 0.38f);
        c.drawArc(arc, -52f, 104f, false, p);
        RectF arc2 = new RectF(cx - s * 0.02f, cy - s * 0.62f,
                cx + s * 0.90f, cy + s * 0.62f);
        c.drawArc(arc2, -46f, 92f, false, p);
        p.setStyle(Paint.Style.FILL);
        p.setStrokeCap(Paint.Cap.BUTT);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_MOVE:
                float x = Math.max(0, Math.min(getWidth(), e.getX()));
                float y = Math.max(0, Math.min(getHeight(), e.getY()));
                int v;
                if (vertical) {
                    float top = dp(8);
                    float bottom = getHeight() - dp(10);
                    float frac = 1f - (y - top) / Math.max(1f, bottom - top);
                    v = Math.round(max * Math.max(0f, Math.min(1f, frac)));
                } else {
                    v = Math.round(max * (x / Math.max(1, getWidth())));
                }
                if (v != value) {
                    value = v;
                    invalidate();
                    if (onChange != null) onChange.onChange(value, true);
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (onChange != null) onChange.onChange(value, false);
                return true;
        }
        return super.onTouchEvent(e);
    }
}
