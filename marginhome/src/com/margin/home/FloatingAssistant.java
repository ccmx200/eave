package com.margin.home;

import android.content.Context;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.WindowManager;

/**
 * 悬浮版小布面板：在任意 App 上弹出，不再把「檐下」拉到前台。
 *
 * 需要 SYSTEM_ALERT_WINDOW（开机脚本里 appops 授权）。
 * 拿不到权限时返回 false，调用方回退到「拉起首页 + 内置面板」的老路径。
 */
public final class FloatingAssistant {

    private static final Handler handler = new Handler(Looper.getMainLooper());
    private static WindowManager wm;
    private static WakePanel panel;
    /** 等 TTS 播完再自动收（悬浮窗同样不能半句话消失）。 */
    private static final Runnable autoHideWhenTtsDone = new Runnable() {
        @Override public void run() {
            try {
                if (CloudTts.isBusy()) {
                    handler.postDelayed(this, 300);
                    return;
                }
            } catch (Throwable ignored) { }
            handler.postDelayed(autoHide, 900);
        }
    };

    private static final Runnable autoHide = new Runnable() {
        @Override public void run() { hide(); }
    };

    private FloatingAssistant() { }

    public static boolean isVisible() { return panel != null; }

    public static boolean canShow(Context ctx) {
        if (Build.VERSION.SDK_INT >= 23) {
            try { return Settings.canDrawOverlays(ctx); } catch (Throwable t) { return false; }
        }
        return true;
    }

    /** 弹面板；成功返回 true。 */
    public static boolean show(final Context ctx) {
        if (panel != null) return true;
        if (!canShow(ctx)) return false;
        try {
            wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
            if (wm == null) return false;
            final WakePanel p = new WakePanel(ctx);
            p.setOnClickListener(new android.view.View.OnClickListener() {
                @Override public void onClick(android.view.View v) {
                    hide();
                    Assistant.cancel();
                }
            });
            int type = Build.VERSION.SDK_INT >= 26
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE;
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.START;
            wm.addView(p, lp);
            panel = p;
            p.show();
            handler.removeCallbacks(autoHide);
            handler.postDelayed(autoHide, 60000);
            return true;
        } catch (Throwable t) {
            panel = null;
            return false;
        }
    }

    /** 状态更新（和 Activity 里那套一样）。 */
    public static void update(final String state, final String text) {
        handler.post(new Runnable() {
            @Override public void run() { apply(state, text); }
        });
    }

    private static void apply(String state, String text) {
        final WakePanel p = panel;
        if (p == null) return;
        handler.removeCallbacks(autoHide);
        p.setState(state);
        if ("user".equals(state)) p.setUser(text);
        else if ("reply".equals(state)) p.typeReply(text);
        else if ("tool".equals(state)) p.setTool(text);
        else if ("done".equals(state)) {
            p.setTool("");
            p.clearChatLater(2600);
            handler.postDelayed(autoHideWhenTtsDone, 400);
            return;
        }
        handler.postDelayed(autoHide, 60000);
    }

    public static void hide() {
        handler.removeCallbacks(autoHide);
        handler.removeCallbacks(autoHideWhenTtsDone);
        final WakePanel p = panel;
        panel = null;
        if (p == null || wm == null) return;
        try {
            p.dismiss(new Runnable() {
                @Override public void run() {
                    try { wm.removeView(p); } catch (Throwable ignored) { }
                }
            });
        } catch (Throwable t) {
            try { wm.removeView(p); } catch (Throwable ignored) { }
        }
    }
}
