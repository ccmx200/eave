package com.margin.shell;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Toast;

import java.nio.ByteBuffer;

/**
 * B1 原型 Shell：左右边缘返回、底部 Home/Recents、顶部下拉控制中心。
 * 普通 App + 悬浮窗 + 无障碍，不改 system。
 */
public class ShellService extends Service {

    public static final String TAG = "MarginShell";
    private static volatile boolean running;
    private static volatile boolean hasProjection;
    private static volatile ShellService instance;
    private static volatile ShellState state = ShellState.defaults();
    private boolean stateReceiverRegistered;
    private final BroadcastReceiver stateReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent intent) {
            ShellState next = ShellState.fromIntent(intent);
            state = next;
            ControlCenter p = panel;
            if (p != null) p.applyTheme(next);
        }
    };
    private static int pendingCode;
    private static Intent pendingData;

    private WindowManager wm;
    private final Handler main = new Handler(Looper.getMainLooper());
    private View leftEdge, rightEdge, topEdge, bottomEdge;
    private EdgeIndicatorView indicator;
    private ControlCenter panel;
    private boolean overlaysAdded;
    private final Runnable ensureRunnable = new Runnable() {
        @Override public void run() { ensureOverlays(); }
    };
    private MediaProjection projection;
    private ImageReader shotReader;
    private VirtualDisplay shotDisplay;
    private HandlerThread shotThread;
    private Bitmap lastBackdrop;

    public static boolean isRunning() { return running; }
    public static boolean hasProjection() { return hasProjection; }
    public static ShellState currentState() { return state; }

    public static void attachProjection(int resultCode, Intent data) {
        ShellService s = instance;
        if (s != null) {
            s.startProjection(resultCode, data);
        } else {
            pendingCode = resultCode;
            pendingData = data;
        }
    }

    @Override public void onCreate() {
        super.onCreate();
        running = true;
        instance = this;
        startForeground(1001, notification());
        wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        try {
            registerReceiver(stateReceiver,
                    new IntentFilter("com.margin.home.NIGHT_STATE_CHANGED"));
            stateReceiverRegistered = true;
        } catch (Throwable ignored) { }
        Bridge.queryState(getApplicationContext());
        ensureOverlays();
    }

    /**
     * 覆盖安装/重装后 appops 会回到 default，悬浮窗会加不上。
     * 这里不直接 stopSelf，而是持续重试；用户授权或首页脚本补上 appops 后自动恢复。
     */
    private void ensureOverlays() {
        if (overlaysAdded || wm == null) return;
        if (!Settings.canDrawOverlays(this)) {
            main.removeCallbacks(ensureRunnable);
            main.postDelayed(ensureRunnable, 1500);
            return;
        }
        try {
            if (leftEdge == null) leftEdge = edge(EdgeIndicatorView.SIDE_LEFT);
            if (rightEdge == null) rightEdge = edge(EdgeIndicatorView.SIDE_RIGHT);
            if (topEdge == null) topEdge = edge(EdgeIndicatorView.SIDE_TOP);
            if (bottomEdge == null) bottomEdge = edge(EdgeIndicatorView.SIDE_BOTTOM);
            if (indicator == null) {
                indicator = new EdgeIndicatorView(this);
                WindowManager.LayoutParams ilp = baseLp(
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                        Gravity.TOP | Gravity.LEFT);
                wm.addView(indicator, ilp);
            }
            overlaysAdded = true;
            if (pendingData != null) {
                int code = pendingCode;
                Intent data = pendingData;
                pendingData = null;
                startProjection(code, data);
            }
        } catch (Throwable t) {
            overlaysAdded = false;
            main.removeCallbacks(ensureRunnable);
            main.postDelayed(ensureRunnable, 2500);
        }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        ensureOverlays();
        return START_STICKY;
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onDestroy() {
        running = false;
        instance = null;
        if (stateReceiverRegistered) {
            try { unregisterReceiver(stateReceiver); } catch (Throwable ignored) { }
            stateReceiverRegistered = false;
        }
        main.removeCallbacks(ensureRunnable);
        stopProjection();
        try { if (panel != null) wm.removeView(panel); } catch (Throwable ignored) { }
        panel = null;
        for (View v : new View[]{leftEdge, rightEdge, topEdge, bottomEdge, indicator}) {
            try { if (v != null) wm.removeView(v); } catch (Throwable ignored) { }
        }
        super.onDestroy();
    }

    private View edge(int side) {
        View v = new View(this);
        v.setBackgroundColor(0x01000000);
        v.setOnTouchListener(new EdgeTouch(side));
        WindowManager.LayoutParams lp;
        if (side == EdgeIndicatorView.SIDE_LEFT || side == EdgeIndicatorView.SIDE_RIGHT) {
            lp = baseLp(dp(22), WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    (side == EdgeIndicatorView.SIDE_LEFT
                            ? Gravity.LEFT : Gravity.RIGHT) | Gravity.TOP);
        } else if (side == EdgeIndicatorView.SIDE_TOP) {
            lp = baseLp(WindowManager.LayoutParams.MATCH_PARENT, dp(20),
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    Gravity.TOP | Gravity.LEFT);
        } else {
            lp = baseLp(WindowManager.LayoutParams.MATCH_PARENT, dp(26),
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    Gravity.BOTTOM | Gravity.LEFT);
        }
        wm.addView(v, lp);
        return v;
    }

    private WindowManager.LayoutParams baseLp(int w, int h, int type, int flags, int gravity) {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(w, h, type, flags,
                PixelFormat.TRANSLUCENT);
        lp.gravity = gravity;
        lp.x = 0;
        lp.y = 0;
        return lp;
    }

    private final class EdgeTouch implements View.OnTouchListener {
        private final int side;
        private boolean active;
        private float startX, startY;
        private long downAt;

        EdgeTouch(int side) { this.side = side; }

        @Override public boolean onTouch(View v, MotionEvent e) {
            float x = e.getRawX(), y = e.getRawY();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    active = true;
                    startX = x;
                    startY = y;
                    downAt = System.currentTimeMillis();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (!active) return true;
                    float inward = 0f;
                    if (side == EdgeIndicatorView.SIDE_LEFT) inward = x - startX;
                    else if (side == EdgeIndicatorView.SIDE_RIGHT) inward = startX - x;
                    else if (side == EdgeIndicatorView.SIDE_TOP) inward = y - startY;
                    else inward = startY - y;
                    if (inward > dp(10)) {
                        float max = side == EdgeIndicatorView.SIDE_LEFT
                                || side == EdgeIndicatorView.SIDE_RIGHT
                                ? dp(260) : dp(180);
                        indicator.update(side, Math.min(1f, inward / max));
                    } else {
                        indicator.update(side, 0f);
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    if (!active) return true;
                    active = false;
                    indicator.update(side, 0f);
                    float dx = x - startX, dy = y - startY;
                    if (side == EdgeIndicatorView.SIDE_LEFT
                            || side == EdgeIndicatorView.SIDE_RIGHT) {
                        float inward2 = side == EdgeIndicatorView.SIDE_LEFT ? dx : -dx;
                        if (inward2 > dp(60) && Math.abs(dx) > Math.abs(dy)) {
                            doNav(0);
                        }
                    } else if (side == EdgeIndicatorView.SIDE_TOP) {
                        if (dy > dp(24) || Math.abs(dx) < dp(12) && Math.abs(dy) < dp(12)) {
                            openPanel();
                        }
                    } else {
                        if (-dy > dp(55)) {
                            long dur = System.currentTimeMillis() - downAt;
                            doNav(dur > 320 ? 2 : 1);
                        }
                    }
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    active = false;
                    indicator.update(side, 0f);
                    return true;
            }
            return false;
        }
    }

    private void doNav(int action) {
        boolean ok;
        if (action == 0) ok = ShellNavService.back();
        else if (action == 1) ok = ShellNavService.home();
        else ok = ShellNavService.recents();
        // 无障碍没开时，Home 仍可显式拉起；back/recents 必须有无障碍
        if (!ok && action == 1) {
            try {
                Intent i = new Intent(Intent.ACTION_MAIN);
                i.setClassName("com.margin.home", "com.margin.home.MainActivity");
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                ok = true;
            } catch (Throwable ignored) { }
        }
        if (!ok) toast("请先在系统设置里开启「檐下 Shell」无障碍");
        if (indicator != null) {
            try { indicator.performHapticFeedback(
                    android.view.HapticFeedbackConstants.VIRTUAL_KEY); } catch (Throwable ignored) { }
        }
    }

    private void startProjection(int resultCode, Intent data) {
        if (data == null || resultCode != android.app.Activity.RESULT_OK) return;
        try {
            stopProjection();
            MediaProjectionManager mgr =
                    (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            MediaProjection p = mgr.getMediaProjection(resultCode, data);
            if (p == null) return;
            projection = p;
            DisplayMetrics dm = new DisplayMetrics();
            wm.getDefaultDisplay().getRealMetrics(dm);
            final int w = dm.widthPixels;
            final int h = dm.heightPixels;
            shotReader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2);
            shotThread = new HandlerThread("shell-shot");
            shotThread.start();
            shotReader.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
                private long lastAt;
                @Override public void onImageAvailable(ImageReader reader) {
                    Image img = null;
                    try {
                        img = reader.acquireLatestImage();
                        if (img == null) return;
                        if (panel != null) return;
                        long now = System.currentTimeMillis();
                        if (now - lastAt < 550) return;
                        lastAt = now;
                        Bitmap bm = imageToBitmap(img);
                        if (bm != null) lastBackdrop = blur(bm);
                    } catch (Throwable ignored) {
                    } finally {
                        if (img != null) try { img.close(); } catch (Throwable ignored) { }
                    }
                }
            }, new Handler(shotThread.getLooper()));
            shotDisplay = projection.createVirtualDisplay("margin-shell",
                    w, h, dm.densityDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    shotReader.getSurface(), null, null);
            hasProjection = true;
        } catch (Throwable t) {
            hasProjection = false;
            stopProjection();
        }
    }

    private Bitmap imageToBitmap(Image img) {
        try {
            Image.Plane plane = img.getPlanes()[0];
            ByteBuffer buf = plane.getBuffer();
            int pixelStride = plane.getPixelStride();
            int rowStride = plane.getRowStride();
            int w = img.getWidth(), h = img.getHeight();
            int rowPadding = rowStride - pixelStride * w;
            Bitmap raw = Bitmap.createBitmap(w + rowPadding / pixelStride, h,
                    Bitmap.Config.ARGB_8888);
            buf.rewind();
            raw.copyPixelsFromBuffer(buf);
            Bitmap out = Bitmap.createBitmap(raw, 0, 0, w, h);
            if (out != raw) raw.recycle();
            return out;
        } catch (Throwable t) {
            return null;
        }
    }

    private Bitmap blur(Bitmap src) {
        try {
            int w = src.getWidth(), h = src.getHeight();
            int sw = Math.max(24, w / 18), sh = Math.max(24, h / 18);
            Bitmap small = Bitmap.createScaledBitmap(src, sw, sh, true);
            Bitmap big = Bitmap.createScaledBitmap(small, w, h, true);
            if (small != big) small.recycle();
            src.recycle();
            return big;
        } catch (Throwable t) {
            return src;
        }
    }

    private void stopProjection() {
        hasProjection = false;
        try { if (shotDisplay != null) shotDisplay.release(); } catch (Throwable ignored) { }
        shotDisplay = null;
        try { if (shotReader != null) shotReader.close(); } catch (Throwable ignored) { }
        shotReader = null;
        try { if (projection != null) projection.stop(); } catch (Throwable ignored) { }
        projection = null;
        if (shotThread != null) {
            try { shotThread.quitSafely(); } catch (Throwable ignored) { }
            shotThread = null;
        }
        lastBackdrop = null;
    }

    private void openPanel() {
        if (panel != null) return;
        panel = new ControlCenter(this, state);
        panel.setOnHide(new ControlPanel.OnHide() {
            @Override public void onHide() {
                try { if (panel != null) wm.removeView(panel); } catch (Throwable ignored) { }
                panel = null;
            }
        });
        WindowManager.LayoutParams lp = baseLp(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                Gravity.TOP | Gravity.LEFT);
        try {
            wm.addView(panel, lp);
            if (lastBackdrop != null) panel.setBackdrop(lastBackdrop.copy(
                    Bitmap.Config.ARGB_8888, false));
            panel.show();
        } catch (Throwable t) {
            panel = null;
            toast("控制中心打开失败");
        }
    }

    private void closePanel() {
        if (panel == null) return;
        panel.hide();
    }

    private Notification notification() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            NotificationChannel ch = new NotificationChannel("shell",
                    "檐下 Shell", NotificationManager.IMPORTANCE_MIN);
            nm.createNotificationChannel(ch);
            return new Notification.Builder(this, "shell")
                    .setContentTitle("檐下 Shell")
                    .setContentText("边缘手势与控制中心运行中")
                    .setSmallIcon(android.R.drawable.ic_menu_compass)
                    .build();
        }
        return new Notification.Builder(this)
                .setContentTitle("檐下 Shell")
                .setSmallIcon(android.R.drawable.ic_menu_compass)
                .build();
    }

    private void toast(String s) {
        try { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); } catch (Throwable ignored) { }
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
