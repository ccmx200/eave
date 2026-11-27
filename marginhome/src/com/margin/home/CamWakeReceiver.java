package com.margin.home;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * 接收画面唤醒（com.local.camwake）的对外事件。
 *
 * <p>两端签名不同，不能靠权限共享；CamWake 用 setPackage 定向发到这里。
 * 桌面是唯一状态持有者，所以这里只把事件翻译成桌面的待机/显示动作，
 * 不直接改 CamWake 的任何状态。</p>
 */
public class CamWakeReceiver extends BroadcastReceiver {

    public static final String ACTION_EVENT = "com.local.camwake.action.EVENT";
    public static final String ACTION_QUERY_STATUS = "com.local.camwake.action.QUERY_STATUS";
    public static final String ACTION_REQUEST_MONITOR = "com.local.camwake.action.REQUEST_MONITOR";
    public static final String TARGET_PACKAGE = "com.local.camwake";
    private static final String TAG = "CamWakeReceiver";

    private static volatile boolean lastRunning = false;
    private static volatile boolean lastPaused = false;
    private static volatile long lastStatusAt = 0L;

    @Override public void onReceive(Context c, Intent i) {
        if (i == null || i.getAction() == null) return;
        if (!ACTION_EVENT.equals(i.getAction())) return;
        String event = i.getStringExtra("event");
        if (event == null) return;
        String detail = i.getStringExtra("detail");
        Log.i(TAG, "event=" + event + " detail=" + detail);

        if ("STATUS".equals(event)) {
            lastRunning = i.getBooleanExtra("running", false);
            lastPaused = i.getBooleanExtra("paused", false);
            lastStatusAt = System.currentTimeMillis();
            return;
        }

        try {
            if ("WAKE".equals(event)) {
                MainActivity.onCamWakeEvent("WAKE");
            } else if ("SLEEP_REQUESTED".equals(event)) {
                MainActivity.onCamWakeEvent("SLEEP_REQUESTED");
            }
        } catch (Throwable t) {
            Log.w(TAG, "handle failed", t);
        }
    }

    public static void query(Context c) {
        Intent i = new Intent(ACTION_QUERY_STATUS);
        i.setPackage(TARGET_PACKAGE);
        c.sendBroadcast(i);
    }

    public static void requestMonitor(Context c, boolean enable, long durationMs) {
        Intent i = new Intent(ACTION_REQUEST_MONITOR);
        i.setPackage(TARGET_PACKAGE);
        i.putExtra("enable", enable);
        i.putExtra("duration_ms", durationMs);
        c.sendBroadcast(i);
    }

    /** 临时暂停（不关服务），用于定时熄屏等“这次熄屏别唤醒”的仲裁场景。 */
    public static void pause(Context c) {
        Intent i = new Intent("com.local.camwake.PAUSE");
        i.setPackage(TARGET_PACKAGE);
        i.putExtra("enabled", false);
        c.sendBroadcast(i);
    }

    /** 恢复被 PAUSE 临时暂停的监测。 */
    public static void resume(Context c) {
        Intent i = new Intent("com.local.camwake.RESUME");
        i.setPackage(TARGET_PACKAGE);
        c.sendBroadcast(i);
    }

    /** 总开关：off 会停掉服务，且重启设备后也不会自启。 */
    public static void setEnabled(Context c, boolean enabled) {
        Intent i = new Intent("com.local.camwake.SET_ENABLED");
        i.setPackage(TARGET_PACKAGE);
        i.putExtra("enabled", enabled);
        c.sendBroadcast(i);
    }

    /** 外部监测默认 60 分钟封顶，超时由 CamWake 自动回收；待机期间重新进入会续期。 */
    public static final long EXTERNAL_MONITOR_DURATION_MS = 60L * 60L * 1000L;

    public static String statusText() {
        long age = System.currentTimeMillis() - lastStatusAt;
        if (lastStatusAt == 0L || age > 60_000L) {
            return "画面唤醒状态未知（超过 60 秒未收到状态回报）";
        }
        if (lastPaused) return "画面唤醒已暂停";
        return lastRunning ? "画面唤醒正在监测" : "画面唤醒已关闭";
    }
}
