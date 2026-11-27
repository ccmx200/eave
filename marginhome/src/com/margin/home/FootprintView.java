package com.margin.home;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import java.util.Calendar;
import java.util.Locale;

/**
 * 足迹：用系统「使用情况」里的每日亮屏时长做底图。
 *
 * - 年视图：26 周 × 7 天热力图（与 GitHub 贡献图同构），今天那格描边呼吸
 * - 月视图：最近 30 天做成柱状图，宽卡片里比稀疏热力图更好读
 * 数据为空（没授权）时画面留白，由卡片上的提示文案兜底。
 */
public class FootprintView extends View {

    private int mode = 0;                 // 0 = 年（热力图），1 = 月（柱状）
    private int[] yearDays = new int[0];
    private int[] monthDays = new int[0];
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private float reveal = 1f;
    private float pulse = 1f;
    private ValueAnimator pulseAnimator;

    public FootprintView(Context c) { this(c, null); }

    public FootprintView(Context c, AttributeSet a) {
        super(c, a);
        labelPaint.setColor(0xFF9A9CA2);
        labelPaint.setTextSize(dp(9));
        labelPaint.setTypeface(android.graphics.Typeface.MONOSPACE);
    }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }

    /** yearDays: 182 天，monthDays: 30 天，均从旧到新。 */
    public void setData(int[] yearDays, int[] monthDays) {
        this.yearDays = yearDays == null ? new int[0] : yearDays;
        this.monthDays = monthDays == null ? new int[0] : monthDays;
        startReveal();
    }

    public void setMode(boolean month) {
        mode = month ? 1 : 0;
        startReveal();
    }

    private void startReveal() {
        reveal = 0f;
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        a.setDuration(mode == 0 ? 900 : 620);
        a.setInterpolator(new DecelerateInterpolator());
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator anim) {
                reveal = (float) anim.getAnimatedValue();
                invalidate();
            }
        });
        a.start();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        startReveal();
        pulseAnimator = null;
        if (pulseAnimator == null) return;
        pulseAnimator = ValueAnimator.ofFloat(0.3f, 1f);
        pulseAnimator.setDuration(1500);
        pulseAnimator.setRepeatMode(ValueAnimator.REVERSE);
        pulseAnimator.setRepeatCount(ValueAnimator.INFINITE);
        pulseAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            private long last = 0L;
            @Override public void onAnimationUpdate(ValueAnimator a) {
                pulse = (float) a.getAnimatedValue();
                // 热力图 182 个圆角块，描边呼吸 12fps 就够
                long now = android.os.SystemClock.uptimeMillis();
                if (now - last < 800) return;
                last = now;
                invalidate();
            }
        });
        pulseAnimator.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (pulseAnimator != null) pulseAnimator.cancel();
        pulseAnimator = null;
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (mode == 0) drawHeatmap(canvas);
        else drawBars(canvas);
    }

    // ---------------- 年视图：热力图 ----------------

    private void drawHeatmap(Canvas canvas) {
        int cols = 26, rows = 7;
        float padLeft = dp(22), padTop = dp(16);
        float areaW = getWidth() - padLeft;
        float areaH = getHeight() - padTop;
        if (areaW <= 0 || areaH <= 0) return;
        float gapX = dp(3);
        float cell = (areaW - gapX * (cols - 1)) / cols;
        float gapY = Math.min(dp(8), Math.max(gapX, (areaH - cell * rows) / (rows - 1)));
        float gridW = cell * cols + gapX * (cols - 1);
        float gridH = cell * rows + gapY * (rows - 1);
        float ox = padLeft + (areaW - gridW) / 2f;
        float oy = padTop + (areaH - gridH) / 2f;
        float r = cell * 0.3f;

        drawHeatLabels(canvas, ox, oy, cell, gapX, gapY);

        int todayIndex = yearDays.length - 1;
        float colEdge = reveal * (cols + 2);
        for (int col = 0; col < cols; col++) {
            float colAlpha = Math.max(0f, Math.min(1f, colEdge - col));
            if (colAlpha <= 0f) continue;
            for (int row = 0; row < rows; row++) {
                int idx = col * rows + row;
                int minutes = idx < yearDays.length ? yearDays[idx] : 0;
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(levelColor(minutes));
                paint.setAlpha((int) (255 * colAlpha));
                float left = ox + col * (cell + gapX);
                float top = oy + row * (cell + gapY);
                rect.set(left, top, left + cell, top + cell);
                canvas.drawRoundRect(rect, r, r, paint);

                if (idx == todayIndex) {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(dp(1.4f));
                    paint.setColor(Colors.primary());
                    paint.setAlpha((int) (255 * colAlpha * pulse));
                    canvas.drawRoundRect(rect, r, r, paint);
                }
            }
        }
    }

    private void drawHeatLabels(Canvas canvas, float ox, float oy, float cell,
                                float gapX, float gapY) {
        for (int m = 0; m < 26; m += 5) {
            Calendar c = Calendar.getInstance(Locale.CHINA);
            c.add(Calendar.DAY_OF_YEAR, -(25 - m) * 7);
            String text = (c.get(Calendar.MONTH) + 1) + "月";
            float x = ox + m * (cell + gapX);
            float tw = labelPaint.measureText(text);
            x = Math.min(x, getWidth() - tw - dp(1));
            canvas.drawText(text, Math.max(dp(2), x), Math.max(dp(11), oy - dp(6)), labelPaint);
        }
        String[] days = {"一", "三", "五"};
        int[] rowMarks = {0, 2, 4};
        for (int i = 0; i < rowMarks.length; i++) {
            float y = oy + rowMarks[i] * (cell + gapY) + cell * 0.8f;
            canvas.drawText(days[i], Math.max(dp(2), ox - dp(15)), y, labelPaint);
        }
    }

    // ---------------- 月视图：柱状 ----------------

    private void drawBars(Canvas canvas) {
        int n = monthDays.length;
        if (n == 0) return;
        float padLeft = dp(22), padRight = dp(6), padTop = dp(18), padBottom = dp(14);
        float areaW = getWidth() - padLeft - padRight;
        float areaH = getHeight() - padTop - padBottom;
        if (areaW <= 0 || areaH <= 0) return;

        int max = 1;
        for (int v : monthDays) max = Math.max(max, v);
        float gap = dp(3);
        float barW = (areaW - gap * (n - 1)) / n;
        float baseY = padTop + areaH;
        float radius = Math.min(barW / 2f, dp(4));

        // 基线
        labelPaint.setColor(0x14000000);
        canvas.drawRect(padLeft, baseY, padLeft + areaW, baseY + dp(1), labelPaint);
        labelPaint.setColor(0xFF9A9CA2);

        int todayIndex = n - 1;
        for (int i = 0; i < n; i++) {
            int v = monthDays[i];
            float frac = v / (float) max;
            float h = Math.max(dp(2), areaH * frac * Math.min(1f, reveal));
            float left = padLeft + i * (barW + gap);
            float top = baseY - h;
            paint.setStyle(Paint.Style.FILL);
            if (i == todayIndex) {
                paint.setShader(new LinearGradient(0, top, 0, baseY,
                        0xFF00AEEC, 0xFF7BD8F5, Shader.TileMode.CLAMP));
            } else {
                int alpha = v <= 0 ? 30 : 90 + (int) (120 * frac);
                paint.setShader(null);
                paint.setColor(0xFF00AEEC);
                paint.setAlpha(alpha);
            }
            rect.set(left, top, left + barW, baseY);
            canvas.drawRoundRect(rect, radius, radius, paint);
            paint.setShader(null);
            paint.setAlpha(255);

            if (i == todayIndex) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(1.2f));
                paint.setColor(Colors.primary());
                paint.setAlpha((int) (255 * pulse));
                canvas.drawRoundRect(rect, radius, radius, paint);
                paint.setAlpha(255);
            }
        }

        // 首尾日期
        Calendar cal = Calendar.getInstance(Locale.CHINA);
        cal.add(Calendar.DAY_OF_YEAR, -(n - 1));
        String start = (cal.get(Calendar.MONTH) + 1) + "/" + cal.get(Calendar.DAY_OF_MONTH);
        cal.add(Calendar.DAY_OF_YEAR, n - 1);
        String end = (cal.get(Calendar.MONTH) + 1) + "/" + cal.get(Calendar.DAY_OF_MONTH);
        canvas.drawText(start, padLeft, padTop - dp(6), labelPaint);
        float ew = labelPaint.measureText(end);
        canvas.drawText(end, padLeft + areaW - ew, padTop - dp(6), labelPaint);
    }

    private static int levelColor(int minutes) {
        if (minutes <= 0) return 0xFFE8E5DE;
        if (minutes < 30) return 0xFFE3F5FC;
        if (minutes < 90) return 0xFFB7E7F8;
        if (minutes < 180) return 0xFF6FCDEF;
        return 0xFF00AEEC;
    }
}
