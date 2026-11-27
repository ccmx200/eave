package com.margin.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

/**
 * 主页背景：暖雾 / 暖纸汇流 / 关闭。
 *
 * 暖雾：静态暖纸底 + 三团缓慢漂移的暖光 + 纸纹，15fps。
 * 汇流：48 条点线从两侧汇向屏幕中心偏下，粒子沿曲线移动，24fps。
 * 所有内容先画在一半分辨率的画布上，再放大铺满，MT8167 上功耗和绘制都更稳。
 *
 * 不再用每帧全屏 shader / 大半径径向渐变；静态层全部烘成位图。
 */
public class AuroraView extends View {

    public static final String MODE_FOG = "fog";
    public static final String MODE_FLOW = "flow";
    public static final String MODE_AURORA = "aurora";
    public static final String MODE_DUST = "dust";
    public static final String MODE_STARS = "stars";
    public static final String MODE_REDFLOW = "redflow";
    public static final String MODE_OFF = "off";

    private int w, h;
    private String mode = MODE_FOG;
    private float intensity = 1f;
    private float phase = 0f;
    // 默认暂停：主页在 onResume 里显式恢复；WakePanel/SpacePanel 里的装饰背景保持静态，避免叠加动画。
    private boolean paused = true;
    private boolean attached;
    private boolean tickerRunning;
    private long lastTick;
    private Bitmap staticBg;
    private Bitmap nightBg;
    private Bitmap blobWarm, blobOlive, blobRose;
    private Bitmap grain;
    private Bitmap flowLines;
    private Bitmap flowBase;
    private Canvas flowLineCanvas;
    private Bitmap ribbon;
    private Bitmap ribbonRed;
    private Dust[] dust;
    private Star[] stars;
    private final java.util.ArrayList<Wave> waves = new java.util.ArrayList<Wave>();
    private final Paint starPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wavePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint flowBitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint basePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint blobPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint grainPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint vignettePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint flowLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint flowDotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF dst = new RectF();
    private final Path flowPath = new Path();
    private Flow[] flows;

    private static final class Flow {
        boolean left;
        float startY;
        float t;
        float speed;
    }

    private static final class Dust {
        float x, y, speed, drift, size;
    }

    private static final class Star {
        float x, y, size, phase, speed;
    }

    private static final class Wave {
        float x, y, life;
    }

    public AuroraView(Context c) { this(c, null); }

    public AuroraView(Context c, AttributeSet a) {
        super(c, a);
        setLayerType(View.LAYER_TYPE_HARDWARE, null);
        flowLinePaint.setStyle(Paint.Style.STROKE);
        flowLinePaint.setStrokeWidth(1.6f);
        flowLinePaint.setColor(0xFF2B241B);
        flowLinePaint.setPathEffect(new DashPathEffect(new float[]{3f, 7f}, 0f));
        flowDotPaint.setColor(0xFF2B241B);
    }

    public void setMode(String m) {
        String next;
        if (MODE_FLOW.equals(m)) next = MODE_FLOW;
        else if (MODE_AURORA.equals(m)) next = MODE_AURORA;
        else if (MODE_DUST.equals(m)) next = MODE_DUST;
        else if (MODE_STARS.equals(m)) next = MODE_STARS;
        else if (MODE_REDFLOW.equals(m)) next = MODE_REDFLOW;
        else if (MODE_OFF.equals(m)) next = MODE_OFF;
        else next = MODE_FOG;
        if (next.equals(mode)) return;
        mode = next;
        if (MODE_FLOW.equals(mode)) ensureFlows();
        if (MODE_DUST.equals(mode)) ensureDust();
        if (MODE_STARS.equals(mode)) ensureStars();
        lastTick = 0;
        invalidate();
        if (paused || !attached) return;
        ensureTicker();
    }

    public void setIntensity(float v) {
        v = Math.max(0f, Math.min(1f, v));
        if (Math.abs(v - intensity) < 0.001f) return;
        intensity = v;
        if (MODE_FLOW.equals(mode)) {
            recycleFlow();
            ensureFlows();
        }
        invalidate();
    }

    public String getMode() { return mode; }

    private boolean reduceMotion() {
        try {
            return android.provider.Settings.Global.getFloat(getContext().getContentResolver(),
                    android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f;
        } catch (Throwable t) {
            return false;
        }
    }

    @Override
    protected void onSizeChanged(int nw, int nh, int ow, int oh) {
        super.onSizeChanged(nw, nh, ow, oh);
        w = nw;
        h = nh;
        buildLayers();
        if (MODE_FLOW.equals(mode)) ensureFlows();
        if (MODE_STARS.equals(mode)) ensureStars();
    }

    /** 把静态底和光晕都烘成位图（半分辨率，肉眼无差）。 */
    private void buildLayers() {
        if (w <= 0 || h <= 0) return;
        recycle();
        int bw = Math.max(2, w / 2);
        int bh = Math.max(2, h / 2);

        staticBg = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(staticBg);
        c.scale(0.5f, 0.5f);
        basePaint.setShader(new LinearGradient(0, 0, w * 0.8f, h,
                new int[]{0xFFFAF5EC, 0xFFF4EBDD, 0xFFEFE2D0},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, basePaint);

        buildGrain();
        grainPaint.setShader(new BitmapShader(grain, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
        c.drawRect(0, 0, w, h, grainPaint);

        vignettePaint.setShader(new RadialGradient(w * 0.5f, h * 0.35f, Math.max(w, h) * 0.85f,
                new int[]{0x00FFFFFF, 0x14FFFFFF}, new float[]{0.45f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, vignettePaint);

        blobWarm = makeBlob(Math.max(w, h) * 0.40f, 0x22D9A98D);
        blobOlive = makeBlob(Math.max(w, h) * 0.36f, 0x18B7C4A9);
        blobRose = makeBlob(Math.max(w, h) * 0.26f, 0x18E0BB98);
        buildRibbon();
        buildRibbonRed();
        buildNightBg(bw, bh);
    }

    private void buildNightBg(int bw, int bh) {
        nightBg = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(nightBg);
        c.scale(0.5f, 0.5f);
        basePaint.setShader(new LinearGradient(0, 0, w * 0.8f, h,
                new int[]{0xFF191512, 0xFF100E0B, 0xFF080706},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, basePaint);
        if (grain != null) c.drawRect(0, 0, w, h, grainPaint);
        vignettePaint.setShader(new RadialGradient(w * 0.5f, h * 0.35f, Math.max(w, h) * 0.85f,
                new int[]{0x00101010, 0x44000000}, new float[]{0.3f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, vignettePaint);
    }

    private Bitmap makeBlob(float radius, int color) {
        int size = Math.max(2, Math.round(radius));
        Bitmap bm = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bm);
        c.scale(size / (radius * 2f), size / (radius * 2f));
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new RadialGradient(radius, radius, radius, color, 0x00000000,
                Shader.TileMode.CLAMP));
        c.drawCircle(radius, radius, radius, p);
        return bm;
    }

    private void recycle() {
        if (staticBg != null) { staticBg.recycle(); staticBg = null; }
        if (nightBg != null) { nightBg.recycle(); nightBg = null; }
        if (blobWarm != null) { blobWarm.recycle(); blobWarm = null; }
        if (blobOlive != null) { blobOlive.recycle(); blobOlive = null; }
        if (blobRose != null) { blobRose.recycle(); blobRose = null; }
        if (flowLines != null) { flowLines.recycle(); flowLines = null; flowLineCanvas = null; }
        if (flowBase != null) { flowBase.recycle(); flowBase = null; }
        if (ribbon != null) { ribbon.recycle(); ribbon = null; }
        if (ribbonRed != null) { ribbonRed.recycle(); ribbonRed = null; }
        flows = null;
        dust = null;
        stars = null;
        waves.clear();
    }

    private void buildRibbon() {
        if (w <= 0 || h <= 0) return;
        if (ribbon != null) ribbon.recycle();
        int rw = Math.max(80, w / 3);
        int rh = Math.max(120, h);
        ribbon = Bitmap.createBitmap(rw, rh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(ribbon);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0, 0, rw, 0,
                new int[]{0x00D9B48C, 0x5AD9B48C, 0x00D9B48C},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, rw, rh, p);
    }

    private void buildRibbonRed() {
        if (w <= 0 || h <= 0) return;
        if (ribbonRed != null) ribbonRed.recycle();
        int rw = Math.max(80, w / 3);
        int rh = Math.max(120, h);
        ribbonRed = Bitmap.createBitmap(rw, rh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(ribbonRed);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0, 0, rw, 0,
                new int[]{0x008E2A24, 0x8AA8342A, 0x008E2A24},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, rw, rh, p);
    }

    private void ensureStars() {
        if (stars != null || w <= 0 || h <= 0) return;
        java.util.Random rnd = new java.util.Random(20261127L);
        stars = new Star[82];
        for (int i = 0; i < stars.length; i++) {
            Star s = new Star();
            s.x = rnd.nextFloat() * w;
            s.y = rnd.nextFloat() * h * 0.92f;
            s.size = 0.7f + rnd.nextFloat() * 1.6f;
            s.phase = rnd.nextFloat() * 6.28f;
            s.speed = 0.7f + rnd.nextFloat() * 1.8f;
            stars[i] = s;
        }
    }

    /** 空白处点击：一圈很轻的扩散环。 */
    public void explode(float x, float y) {
        if (w <= 0 || h <= 0) return;
        Wave wv = new Wave();
        wv.x = x;
        wv.y = y;
        wv.life = 1f;
        waves.add(wv);
        if (waves.size() > 4) waves.remove(0);
        invalidate();
    }

    /** 细颗粒纸纹，透明度 2–5%。 */
    private void buildGrain() {
        if (grain != null) return;
        int size = 160;
        grain = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        int[] px = new int[size * size];
        java.util.Random rnd = new java.util.Random(20261121L);
        for (int i = 0; i < px.length; i++) {
            int a = rnd.nextInt(9);
            px[i] = (a << 24) | 0x6E6E6E;
        }
        grain.setPixels(px, 0, size, 0, 0, size, size);
    }

    private void ensureFlows() {
        if (flows != null || w <= 0 || h <= 0 || staticBg == null) return;
        flows = new Flow[48];
        for (int i = 0; i < flows.length; i++) {
            Flow f = new Flow();
            f.left = i % 2 == 0;
            f.startY = (i / (float) flows.length) * h * 1.4f - h * 0.2f;
            f.t = (i * 0.173f) % 1f;
            f.speed = 0.012f + (i % 7) * 0.0025f;
            flows[i] = f;
        }
        // 曲线本身不动，只烘一次；每帧只画移动粒子，避免重复 48 次 drawPath。
        flowLines = Bitmap.createBitmap(Math.max(2, w / 2), Math.max(2, h / 2),
                Bitmap.Config.ARGB_8888);
        flowLineCanvas = new Canvas(flowLines);
        flowLineCanvas.save();
        flowLineCanvas.scale(0.5f, 0.5f);
        float focusX = w * 0.5f;
        float focusY = h * 0.58f;
        flowLinePaint.setAlpha((int) (255 * 0.55f * intensity));
        for (Flow f : flows) {
            float p0x = f.left ? 0 : w;
            float p1x = f.left ? focusX * 0.5f : w - (w - focusX) * 0.5f;
            float p2x = f.left ? focusX * 0.8f : w - (w - focusX) * 0.8f;
            flowPath.reset();
            flowPath.moveTo(p0x, f.startY);
            flowPath.cubicTo(p1x, f.startY, p2x, focusY, focusX, focusY);
            flowLineCanvas.drawPath(flowPath, flowLinePaint);
        }
        flowLineCanvas.restore();
        // 底 + 点线合成一张，每帧只做一次全屏贴图。
        flowBase = Bitmap.createBitmap(staticBg.getWidth(), staticBg.getHeight(),
                Bitmap.Config.ARGB_8888);
        Canvas fb = new Canvas(flowBase);
        fb.drawBitmap(staticBg, 0, 0, null);
        fb.drawBitmap(flowLines, 0, 0, null);
    }

    private void recycleFlow() {
        if (flowLines != null) { flowLines.recycle(); flowLines = null; }
        if (flowBase != null) { flowBase.recycle(); flowBase = null; }
        flowLineCanvas = null;
        flows = null;
    }

    private void ensureDust() {
        if (dust != null || w <= 0 || h <= 0) return;
        // 固定种子：每次进入同一布局，纸尘位置稳定。
        java.util.Random rnd = new java.util.Random(20261127L);
        dust = new Dust[50];
        for (int i = 0; i < dust.length; i++) {
            Dust d = new Dust();
            d.x = rnd.nextFloat() * w;
            d.y = rnd.nextFloat() * h;
            d.speed = 1.5f + rnd.nextFloat() * 4.5f;
            d.drift = (rnd.nextFloat() - 0.5f) * 8f;
            d.size = 0.6f + rnd.nextFloat() * 1.2f;
            dust[i] = d;
        }
    }

    /** 各模式的目标重绘间隔（毫秒）。与 vsync 回调配合，内部按此节流。 */
    private long frameInterval() {
        if (MODE_FLOW.equals(mode)) return 42;
        if (MODE_STARS.equals(mode)) return 120;   // 星空慢移即可；180ms≈5fps 会肉眼卡顿
        if (MODE_AURORA.equals(mode) || MODE_REDFLOW.equals(mode)) return 100;
        return 66;
    }

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            tickerRunning = false;
            if (paused || !attached || !isShown() || MODE_OFF.equals(mode) || reduceMotion()) return;
            long now = SystemClock.uptimeMillis();
            if (lastTick == 0) lastTick = now;
            long interval = frameInterval();
            if (now - lastTick >= interval) {
                phase += Math.min(0.10f, (now - lastTick) / 1000f);
                lastTick = now;
                if (!waves.isEmpty()) {
                    for (int i = waves.size() - 1; i >= 0; i--) {
                        Wave wv = waves.get(i);
                        wv.life -= 0.08f;
                        if (wv.life <= 0f) waves.remove(i);
                    }
                }
                invalidate();
            }
            tickerRunning = true;
            // 跟随 vsync 回调，由上面的 interval 节流重绘；
            // 若用 postDelayed(this, interval) 会与节流叠加，实际帧率掉一半。
            postOnAnimation(this);
        }
    };

    private void ensureTicker() {
        if (tickerRunning || paused || !attached || MODE_OFF.equals(mode) || reduceMotion()) return;
        tickerRunning = true;
        lastTick = 0;
        postOnAnimation(ticker);
    }

    /** 待机变暗 / Activity 不可见时停掉背景动画，省下整屏重绘。 */
    public void setPaused(boolean p) {
        if (paused == p) {
            if (!p) ensureTicker();
            return;
        }
        paused = p;
        if (p) {
            removeCallbacks(ticker);
            tickerRunning = false;
        } else {
            ensureTicker();
            invalidate();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        if (staticBg == null && w > 0 && h > 0) buildLayers();
        if (!paused) ensureTicker();
    }

    @Override
    protected void onDetachedFromWindow() {
        attached = false;
        removeCallbacks(ticker);
        tickerRunning = false;
        recycle();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE && !paused) ensureTicker();
    }

    @Override
    protected void onDraw(Canvas c) {
        if (staticBg == null) {
            c.drawColor(0xFFF5EBDD);
            return;
        }
        float t = phase * 0.16f;
        float dx = (float) Math.sin(t) * w * 0.006f;
        float dy = (float) Math.cos(t * 0.8f) * h * 0.006f;
        dst.set(-dp(6) + dx, -dp(6) + dy, w + dp(6) + dx, h + dp(6) + dy);
        Bitmap base;
        if (MODE_STARS.equals(mode) || MODE_REDFLOW.equals(mode)) {
            base = nightBg != null ? nightBg : staticBg;
        } else if (MODE_FLOW.equals(mode) && flowBase != null) {
            base = flowBase;
        } else {
            base = staticBg;
        }
        c.drawBitmap(base, null, dst, paint);

        if (MODE_FLOW.equals(mode)) {
            drawFlowParticles(c);
        } else if (MODE_FOG.equals(mode)) {
            blobPaint.setAlpha((int) (255 * intensity));
            drawBlob(c, blobWarm, w * (0.18f + 0.06f * (float) Math.sin(t)),
                    h * (0.22f + 0.05f * (float) Math.cos(t * 0.8f)), Math.max(w, h) * 0.40f);
            drawBlob(c, blobOlive, w * (0.82f + 0.05f * (float) Math.cos(t * 1.1f)),
                    h * (0.78f + 0.06f * (float) Math.sin(t * 0.9f)), Math.max(w, h) * 0.36f);
            drawBlob(c, blobRose, w * (0.54f + 0.07f * (float) Math.sin(t * 0.6f + 1.7f)),
                    h * (0.12f + 0.05f * (float) Math.cos(t * 1.2f)), Math.max(w, h) * 0.26f);
        } else if (MODE_AURORA.equals(mode)) {
            drawAurora(c);
        } else if (MODE_DUST.equals(mode)) {
            drawDust(c);
        } else if (MODE_STARS.equals(mode)) {
            drawStars(c);
        } else if (MODE_REDFLOW.equals(mode)) {
            drawRedFlow(c);
        }
        drawWaves(c);
    }

    private void drawStars(Canvas c) {
        ensureStars();
        if (stars == null) return;
        for (Star s : stars) {
            float tw = 0.5f + 0.5f * (float) Math.sin(phase * s.speed + s.phase);
            int a = (int) ((0.22f + 0.55f * tw) * 255 * intensity);
            starPaint.setColor((a << 24) | 0xFFF4E8D0);
            float sx = s.x + (float) Math.sin(phase * 0.06f + s.phase) * 2.2f;
            float sy = s.y + (float) Math.cos(phase * 0.045f + s.phase) * 1.5f;
            c.drawCircle(sx, sy, s.size, starPaint);
        }
    }

    private void drawRedFlow(Canvas c) {
        if (ribbonRed == null) buildRibbonRed();
        if (ribbonRed == null) return;
        float t = phase * 0.09f;
        paint.setAlpha((int) (255 * 0.95f * intensity));
        for (int i = 0; i < 3; i++) {
            float cx = w * (0.20f + i * 0.33f + 0.04f * (float) Math.sin(t + i * 1.5f));
            float top = -h * 0.18f + h * 0.07f * (float) Math.cos(t * 0.7f + i);
            c.save();
            c.rotate(-18f + i * 5f, cx, h * 0.5f);
            dst.set(cx - w * 0.18f, top, cx + w * 0.18f, h * 1.18f);
            c.drawBitmap(ribbonRed, null, dst, paint);
            c.restore();
        }
        paint.setAlpha(255);
    }

    private void drawWaves(Canvas c) {
        if (waves.isEmpty()) return;
        wavePaint.setStyle(Paint.Style.STROKE);
        wavePaint.setStrokeWidth(1.4f);
        for (Wave wv : waves) {
            if (wv.life <= 0f) continue;
            float radius = (1f - wv.life) * Math.max(w, h) * 0.18f;
            int a = (int) (255 * 0.28f * wv.life * intensity);
            wavePaint.setColor((a << 24) | 0xFFF4E8D0);
            c.drawCircle(wv.x, wv.y, radius, wavePaint);
        }
    }

    private void drawAurora(Canvas c) {        if (ribbon == null) buildRibbon();
        if (ribbon == null) return;
        float t = phase * 0.10f;
        paint.setAlpha((int) (255 * 0.90f * intensity));
        for (int i = 0; i < 3; i++) {
            float cx = w * (0.18f + i * 0.32f + 0.05f * (float) Math.sin(t + i * 1.7f));
            float top = -h * 0.15f + h * 0.08f * (float) Math.cos(t * 0.7f + i);
            c.save();
            c.rotate(-15f + i * 4f, cx, h * 0.5f);
            dst.set(cx - w * 0.18f, top, cx + w * 0.18f, h * 1.15f);
            c.drawBitmap(ribbon, null, dst, paint);
            c.restore();
        }
        paint.setAlpha(255);
    }

    private void drawDust(Canvas c) {
        ensureDust();
        if (dust == null) return;
        flowDotPaint.setAlpha((int) (255 * 0.32f * intensity));
        for (Dust d : dust) {
            float y = d.y - phase * d.speed;
            y = ((y % h) + h) % h;
            float x = d.x + (float) Math.sin(phase * 0.15f + d.drift) * 3f;
            c.drawCircle(x, y, d.size, flowDotPaint);
        }
    }

    private void drawFlowParticles(Canvas c) {
        ensureFlows();
        if (flows == null) return;
        float focusX = w * 0.5f;
        float focusY = h * 0.58f;
        flowDotPaint.setAlpha((int) (255 * 0.80f * intensity));
        for (Flow f : flows) {
            float p0x = f.left ? 0 : w;
            float p1x = f.left ? focusX * 0.5f : w - (w - focusX) * 0.5f;
            float p2x = f.left ? focusX * 0.8f : w - (w - focusX) * 0.8f;
            float pt = (f.t + phase * f.speed) % 1f;
            if (pt < 0) pt += 1f;
            float u = 1f - pt;
            float x = u * u * u * p0x + 3f * u * u * pt * p1x
                    + 3f * u * pt * pt * p2x + pt * pt * pt * focusX;
            float y = u * u * u * f.startY + 3f * u * u * pt * f.startY
                    + 3f * u * pt * pt * focusY + pt * pt * pt * focusY;
            c.drawCircle(x, y, 2.1f, flowDotPaint);
        }
    }

    private void drawBlob(Canvas c, Bitmap bm, float cx, float cy, float radius) {
        if (bm == null) return;
        dst.set(cx - radius, cy - radius, cx + radius, cy + radius);
        c.drawBitmap(bm, null, dst, blobPaint);
    }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }
}
