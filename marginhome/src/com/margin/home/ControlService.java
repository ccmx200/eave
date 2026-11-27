package com.margin.home;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

/**
 * 全局控制中心：常驻一个顶部"热区"，在任何应用里都能下滑拉出控制中心。
 *
 * 结构：
 *   热区（24dp 高、全宽、透明）→ 收到下滑手势 → 显示 ControlCenter 浮层
 *   浮层是 TYPE_APPLICATION_OVERLAY 窗口，点遮罩收起
 */
public class ControlService extends Service {

    private static final String TAG = "ControlService";
    public static final String ACTION_START = "com.margin.home.START_CONTROL";

    private WindowManager wm;
    private View hotEdge;
    private ControlPanel panel;
    private WebControlCenter webPanel;
    private WindowManager.LayoutParams panelLp;
    private float downY, downX;
    private boolean tracking;

    /** 音量弹窗（按音量键时冒出的小 HUD）。 */
    private View hud;
    private View hudFill;
    private View hudRest;
    private TextView hudValue;
    private android.database.ContentObserver volumeObserver;
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private static boolean running;
    /** RenderScript 实例复用：每次开面板都 create/destroy 会留下 native 线程池。 */
    private volatile android.renderscript.RenderScript rs;
    private volatile boolean blurring;

    public static boolean isRunning() { return running; }

    @Override public void onCreate() {
        super.onCreate();
        running = true;
        wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        addHotEdge();
        startForegroundNotice();
        watchVolume();
        main.postDelayed(volumePoll, 600);
        // 提前建好 RenderScript，第一次开控制中心时不用再等 1 秒
        new Thread(new Runnable() {
            @Override public void run() {
                try { ensureRs(); Log.i(TAG, "rs warmed"); }
                catch (Throwable t) { Log.w(TAG, "rs warm failed", t); }
            }
        }, "cc-rs-warm").start();
    }

    private synchronized android.renderscript.RenderScript ensureRs() {
        if (rs == null) rs = android.renderscript.RenderScript.create(getApplicationContext());
        return rs;
    }

    /** 顶部透明热区：只负责感知"下滑"。 */
    private void addHotEdge() {
        try {
            hotEdge = new View(this);
            hotEdge.setBackgroundColor(0x01000000);   // 几乎全透明，但要能接收触摸
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT, dp(18),
                    Build.VERSION.SDK_INT >= 26
                            ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                            : WindowManager.LayoutParams.TYPE_PHONE,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP;
            hotEdge.setOnTouchListener(new View.OnTouchListener() {
                @Override public boolean onTouch(View v, MotionEvent e) {
                    switch (e.getActionMasked()) {
                        case MotionEvent.ACTION_DOWN:
                            downY = e.getRawY();
                            downX = e.getRawX();
                            tracking = true;
                            preloadWebPanel();
                            return true;
                        case MotionEvent.ACTION_MOVE:
                            if (tracking && e.getRawY() - downY > dp(26)
                                    && Math.abs(e.getRawX() - downX) < dp(80)) {
                                tracking = false;
                                showPanel();
                                return true;
                            }
                            return true;
                        case MotionEvent.ACTION_UP:
                        case MotionEvent.ACTION_CANCEL:
                            tracking = false;
                            return true;
                    }
                    return false;
                }
            });
            wm.addView(hotEdge, lp);
            Log.i(TAG, "hot edge added");
        } catch (Throwable t) {
            Log.w(TAG, "hot edge failed", t);
        }
    }

    /** 监听媒体音量变化（硬件音量键、控制中心、任何应用改音量都会触发）。 */
    private void watchVolume() {
        try {
            volumeObserver = new android.database.ContentObserver(main) {
                @Override public void onChange(boolean self) { showVolumeHud(); }
            };
            getContentResolver().registerContentObserver(
                    android.provider.Settings.System.getUriFor("volume_music"),
                    false, volumeObserver);
        } catch (Throwable t) {
            Log.w(TAG, "volume observer failed", t);
        }
    }

    private void ensureHud() {
        if (hud != null) return;
        Context c = this;
        android.widget.FrameLayout box = new android.widget.FrameLayout(c);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(0xE617181A);
        bg.setCornerRadius(dp(24));
        box.setBackground(bg);
        box.setPadding(dp(18), dp(12), dp(18), dp(12));

        android.widget.LinearLayout row = new android.widget.LinearLayout(c);
        row.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        box.addView(row, new android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT));

        android.widget.ImageView icon = new android.widget.ImageView(c);
        icon.setImageResource(R.drawable.ic_volume);
        icon.setColorFilter(0xFFFFFFFF);
        icon.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
        icon.setPadding(dp(2), dp(6), dp(6), dp(6));
        row.addView(icon, new android.widget.LinearLayout.LayoutParams(dp(30),
                android.view.ViewGroup.LayoutParams.MATCH_PARENT));

        android.widget.LinearLayout bar = new android.widget.LinearLayout(c);
        bar.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        android.graphics.drawable.GradientDrawable trackBg = new android.graphics.drawable.GradientDrawable();
        trackBg.setColor(0x33FFFFFF);
        trackBg.setCornerRadius(dp(5));
        bar.setBackground(trackBg);
        bar.setClipToOutline(true);
        android.widget.LinearLayout.LayoutParams blp = new android.widget.LinearLayout.LayoutParams(dp(190), dp(10));
        blp.leftMargin = dp(10);
        blp.rightMargin = dp(12);
        row.addView(bar, blp);

        hudFill = new View(c);
        android.graphics.drawable.GradientDrawable fg = new android.graphics.drawable.GradientDrawable();
        fg.setColor(0xFFFFFFFF);
        fg.setCornerRadius(dp(5));
        hudFill.setBackground(fg);
        bar.addView(hudFill, new android.widget.LinearLayout.LayoutParams(0, dp(10), 1f));

        hudRest = new View(c);
        bar.addView(hudRest, new android.widget.LinearLayout.LayoutParams(0, dp(10), 1f));

        hudValue = new android.widget.TextView(c);
        hudValue.setTextSize(14);
        hudValue.setSingleLine(true);
        hudValue.setMinWidth(dp(38));
        hudValue.setGravity(Gravity.CENTER_VERTICAL);
        hudValue.setTextColor(0xFFFFFFFF);
        hudValue.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        row.addView(hudValue, new android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT));

        hud = box;
    }

    private void showVolumeHud() {
        main.post(new Runnable() {
            @Override public void run() {
                try {
                    // 控制中心自己带音量条，开着面板时别再弹 HUD 叠在磁贴上
                    if (panel != null && panel.getParent() != null) return;
                    ensureHud();
                    android.media.AudioManager am =
                            (android.media.AudioManager) getSystemService(Context.AUDIO_SERVICE);
                    if (am == null) return;
                    int max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC);
                    int cur = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC);
                    int pct = max <= 0 ? 0 : Math.round(cur * 100f / max);
                    hudValue.setText(pct + "%");
                    android.widget.LinearLayout.LayoutParams fp =
                            (android.widget.LinearLayout.LayoutParams) hudFill.getLayoutParams();
                    android.widget.LinearLayout.LayoutParams rp =
                            (android.widget.LinearLayout.LayoutParams) hudRest.getLayoutParams();
                    fp.weight = Math.max(0.001f, cur);
                    rp.weight = Math.max(0.001f, max - cur);
                    hudFill.setLayoutParams(fp);
                    hudRest.setLayoutParams(rp);

                    WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                            WindowManager.LayoutParams.WRAP_CONTENT,
                            WindowManager.LayoutParams.WRAP_CONTENT,
                            Build.VERSION.SDK_INT >= 26
                                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                                    : WindowManager.LayoutParams.TYPE_PHONE,
                            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                    | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                            PixelFormat.TRANSLUCENT);
                    lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
                    lp.y = dp(150);

                    if (hud.getParent() == null) {
                        wm.addView(hud, lp);
                    } else {
                        wm.updateViewLayout(hud, lp);
                    }
                    hud.setAlpha(0f);
                    hud.animate().alpha(1f).setDuration(140).start();
                    main.removeCallbacks(hideHudRunnable);
                    main.postDelayed(hideHudRunnable, 1500);
                } catch (Throwable t) {
                    Log.w(TAG, "volume hud failed", t);
                }
            }
        });
    }

    /** 有些 ROM 的音量键不走 Settings.System，补一个轻量轮询（1s，几乎不耗电）。 */
    private int lastVolume = -1;
    private final Runnable volumePoll = new Runnable() {
        @Override public void run() {
            try {
                android.media.AudioManager am =
                        (android.media.AudioManager) getSystemService(Context.AUDIO_SERVICE);
                if (am != null) {
                    int v = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC);
                    if (lastVolume >= 0 && v != lastVolume) showVolumeHud();
                    lastVolume = v;
                }
            } catch (Throwable ignored) { }
            main.postDelayed(this, 1000);
        }
    };

    private final Runnable hideHudRunnable = new Runnable() {
        @Override public void run() {
            if (hud == null) return;
            hud.animate().alpha(0f).setDuration(220).withEndAction(new Runnable() {
                @Override public void run() {
                    try { if (hud != null && hud.getParent() != null) wm.removeView(hud); }
                    catch (Throwable ignored) { }
                }
            }).start();
        }
    };

    private void showPanel() {
        if (panel != null && panel.getParent() != null) return;
        // 面板一出来就收掉可能正在显示的 HUD
        main.removeCallbacks(hideHudRunnable);
        try { if (hud != null && hud.getParent() != null) wm.removeView(hud); }
        catch (Throwable ignored) { }
        try {
            ControlPanel p = obtainPanel();
            panel = p;
            if (panelLp == null) {
                panelLp = new WindowManager.LayoutParams(
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.MATCH_PARENT,
                        Build.VERSION.SDK_INT >= 26
                                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                                : WindowManager.LayoutParams.TYPE_PHONE,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                        PixelFormat.TRANSLUCENT);
                panelLp.gravity = Gravity.TOP;
            }
            wm.addView(panel, panelLp);
            panel.setOnHide(new ControlPanel.OnHide() {
                @Override public void onHide() { removePanel(); }
            });
            boolean capturing = captureAndBlur(panel);
            if (!capturing) {
                // 上一次截屏还没结束：先复用旧底图，稍后直接开面板
                main.postDelayed(new Runnable() {
                    @Override public void run() {
                        if (panel != null && panel.getParent() != null) panel.show();
                    }
                }, 350);
            }
            scheduleWebRecycle();
        } catch (Throwable t) {
            Log.w(TAG, "show panel failed", t);
        }
    }

    /** Web 版面板缓存复用；原生版每次新建（构造时读系统音量/亮度）。 */
    private ControlPanel obtainPanel() {
        boolean web = WEB_PANEL_ENABLED
                && !"native".equals(Settings.getString(this, "cc.engine", "native"));
        if (web) {
            try {
                if (webPanel == null) {
                    webPanel = new WebControlCenter(this);
                    Log.i(TAG, "web panel created");
                }
                return webPanel;
            } catch (Throwable t) {
                Log.w(TAG, "web panel failed, fallback native", t);
                webPanel = null;
            }
        }
        return new ControlCenter(this);
    }

    /** 面板关闭 5 分钟后回收 WebView（Chromium 常驻内存不小）。 */
    private void scheduleWebRecycle() {
        main.removeCallbacks(recycleWeb);
        main.postDelayed(recycleWeb, 5 * 60 * 1000L);
    }

    private final Runnable recycleWeb = new Runnable() {
        @Override public void run() {
            if (webPanel == null) return;
            if (panel != null && panel.getParent() != null) {
                main.postDelayed(this, 60 * 1000L);
                return;
            }
            try {
                if (webPanel.getParent() != null) wm.removeView(webPanel);
            } catch (Throwable ignored) { }
            webPanel.destroyPanel();
            webPanel = null;
            Log.i(TAG, "web panel recycled");
        }
    };

    /** Web 版暂时停用（实测首次打开有 ~1.3s 主线程卡顿、常驻多 70MB），保留代码方便以后开。 */
    private static final boolean WEB_PANEL_ENABLED = false;

    /** 手指刚碰到顶部就开始建 WebView / 加载页面，等滑下来时页面通常已就绪。 */
    private void preloadWebPanel() {
        if (!WEB_PANEL_ENABLED) return;
        if (webPanel != null) return;
        if ("native".equals(Settings.getString(this, "cc.engine", "web"))) return;
        try {
            webPanel = new WebControlCenter(this);
            webPanel.setOnHide(new ControlPanel.OnHide() {
                @Override public void onHide() { removePanel(); }
            });
            scheduleWebRecycle();
            Log.i(TAG, "web panel preloaded");
        } catch (Throwable t) {
            Log.w(TAG, "web preload failed", t);
            webPanel = null;
        }
    }

    /** 截屏 → 缩小 → RenderScript 高斯模糊 → 当面板底图（API 27 也能跑）。 */
    private boolean captureAndBlur(final ControlPanel p) {
        if (blurring) return false;
        blurring = true;
        new Thread(new Runnable() {
            @Override public void run() {
                Bitmap small = null;
                try {
                    java.io.File f = new java.io.File(getCacheDir(), "cc_bg.raw");
                    // 面板在截屏完成前一直是 GONE，截到的是底下的桌面；等窗口树稳定一下
                    Thread.sleep(40);
                    Process pr = Runtime.getRuntime().exec(new String[]{"su", "-c",
                            "screencap " + f.getAbsolutePath()});
                    // 等 su/screencap 退出，最多 4 秒：卡住就杀掉，别把一个线程永久挂住
                    if (!waitFor(pr, 4000)) {
                        Log.w(TAG, "screencap timeout");
                        return;
                    }
                    // 原始 RGBA 比 PNG 快很多（实测 0.4s vs 1.2s），按 1/4 采样直接解出 320×200
                    Bitmap raw = decodeRawThumb(f, 4);
                    try { f.delete(); } catch (Throwable ignored) { }
                    if (raw == null) return;
                    small = raw;
                    try {
                        android.renderscript.RenderScript rs = ensureRs();
                        android.renderscript.Allocation in = android.renderscript.Allocation.createFromBitmap(
                                rs, small);
                        android.renderscript.Allocation out = android.renderscript.Allocation.createTyped(
                                rs, in.getType());
                        android.renderscript.ScriptIntrinsicBlur blur =
                                android.renderscript.ScriptIntrinsicBlur.create(rs,
                                        android.renderscript.Element.U8_4(rs));
                        blur.setRadius(24f);
                        blur.setInput(in);
                        blur.forEach(out);
                        out.copyTo(small);
                        // 不 destroy：实例复用，避免每次开面板重建 native 线程池
                        Log.i(TAG, "blur ok");
                    } catch (Throwable t) {
                        Log.w(TAG, "blur failed", t);
                    }
                    p.setBackdrop(small);
                } catch (Throwable t) {
                    Log.w(TAG, "capture failed", t);
                } finally {
                    blurring = false;
                    main.post(new Runnable() {
                        @Override public void run() {
                            p.setVisibility(View.VISIBLE);
                            if (panel == p && p.getParent() != null) p.show();
                        }
                    });
                }
            }
        }, "cc-blur").start();
        return true;
    }

    /** 解析 screencap 原始帧（12 字节头 + RGBA8888），按 step 采样成缩略图。 */
    private Bitmap decodeRawThumb(java.io.File f, int step) {
        java.io.FileInputStream in = null;
        try {
            in = new java.io.FileInputStream(f);
            byte[] head = new byte[12];
            if (!readFully(in, head, 12)) return null;
            int w = le32(head, 0);
            int h = le32(head, 4);
            if (w <= 0 || h <= 0 || w > 4096 || h > 4096) return null;
            int tw = Math.max(1, w / step);
            int th = Math.max(1, h / step);
            int rowBytes = w * 4;
            byte[] row = new byte[rowBytes];
            int[] px = new int[tw * th];
            int out = 0;
            for (int ty = 0; ty < th; ty++) {
                if (!readFully(in, row, rowBytes)) return null;
                for (int tx = 0; tx < tw; tx++) {
                    int i = (tx * step) * 4;
                    int r = row[i] & 0xff;
                    int g = row[i + 1] & 0xff;
                    int b = row[i + 2] & 0xff;
                    int a = row[i + 3] & 0xff;
                    px[out++] = (a << 24) | (r << 16) | (g << 8) | b;
                }
                if (ty < th - 1) {
                    long skip = (long) (step - 1) * rowBytes;
                    while (skip > 0) {
                        long s = in.skip(skip);
                        if (s <= 0) break;
                        skip -= s;
                    }
                }
            }
            return Bitmap.createBitmap(px, tw, th, Bitmap.Config.ARGB_8888);
        } catch (Throwable t) {
            Log.w(TAG, "raw decode failed", t);
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) { }
        }
    }

    private static int le32(byte[] b, int o) {
        return (b[o] & 0xff) | ((b[o + 1] & 0xff) << 8)
                | ((b[o + 2] & 0xff) << 16) | ((b[o + 3] & 0xff) << 24);
    }

    private static boolean readFully(java.io.InputStream in, byte[] buf, int len) {
        int off = 0;
        try {
            while (off < len) {
                int n = in.read(buf, off, len - off);
                if (n < 0) return false;
                off += n;
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 等待子进程退出；超时就 destroy，避免线程永久阻塞。 */
    private boolean waitFor(Process p, long timeoutMs) {
        long end = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < end) {
            try {
                p.exitValue();
                return true;
            } catch (IllegalThreadStateException e) {
                try { Thread.sleep(40); } catch (InterruptedException ie) { return false; }
            }
        }
        try { p.destroy(); } catch (Throwable ignored) { }
        return false;
    }

    private void removePanel() {
        try {
            if (panel != null) wm.removeView(panel);
        } catch (Throwable ignored) { }
        panel = null;
    }

    private void startForegroundNotice() {
        try {
            String ch = "control";
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationManager nm =
                        (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null) {
                    NotificationChannel c = new NotificationChannel(ch, "控制中心",
                            NotificationManager.IMPORTANCE_MIN);
                    c.setShowBadge(false);
                    nm.createNotificationChannel(c);
                }
            }
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(this, ch) : new Notification.Builder(this);
            b.setContentTitle("桌面软件控制中心")
                    .setContentText("顶部下滑可随时打开")
                    .setSmallIcon(android.R.drawable.ic_menu_more)
                    .setOngoing(true);
            startForeground(8801, b.build());
        } catch (Throwable t) {
            Log.w(TAG, "foreground failed", t);
        }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override public void onDestroy() {
        running = false;
        main.removeCallbacks(volumePoll);
        main.removeCallbacks(hideHudRunnable);
        try {
            if (volumeObserver != null) getContentResolver().unregisterContentObserver(volumeObserver);
        } catch (Throwable ignored) { }
        removePanel();
        main.removeCallbacks(recycleWeb);
        if (webPanel != null) {
            try { if (webPanel.getParent() != null) wm.removeView(webPanel); } catch (Throwable ignored) { }
            webPanel.destroyPanel();
            webPanel = null;
        }
        try { if (hud != null && hud.getParent() != null) wm.removeView(hud); } catch (Throwable ignored) { }
        hud = null;
        try { if (hotEdge != null) wm.removeView(hotEdge); } catch (Throwable ignored) { }
        hotEdge = null;
        try { if (rs != null) { rs.destroy(); rs = null; } } catch (Throwable ignored) { }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
