package com.margin.home;

import android.content.Context;
import android.content.Intent;

/**
 * 桌面 → Shell 的状态出口。桌面是唯一状态源；Shell 只消费这里的快照。
 */
public final class ShellStateNotifier {

    public static final String ACTION_STATE = "com.margin.home.NIGHT_STATE_CHANGED";
    public static final String TARGET_PACKAGE = "com.margin.shell";

    private static volatile String lastSignature;

    private ShellStateNotifier() { }

    /** 状态真的变了才发，避免主页每分钟 tick 都惊动 Shell 进程。 */
    public static void sendIfChanged(Context c) {
        String sig = signature(c);
        if (sig.equals(lastSignature)) return;
        send(c);
    }

    public static void send(Context c) {
        if (c == null) return;
        Intent i = new Intent(ACTION_STATE);
        i.setPackage(TARGET_PACKAGE);
        i.putExtra("night", NightMode.isNight(c));
        i.putExtra("mode", NightMode.mode(c));
        i.putExtra("bg", NightMode.effectiveBackground(c));
        i.putExtra("start", NightMode.start(c));
        i.putExtra("end", NightMode.end(c));
        i.putExtra("nightvol", Settings.getBool(c, Settings.KEY_MUSIC_NIGHT_VOL, false));
        i.putExtra("autoqueue", Settings.getBool(c, Settings.KEY_MUSIC_AUTO_QUEUE, true));
        i.putExtra("dim", c.getSharedPreferences("margin_home", Context.MODE_PRIVATE)
                .getInt("dim_after_sec", 300) > 0);
        i.putExtra("camwake", Settings.getBool(c, Settings.KEY_MOTION_WAKE, true));
        i.putExtra("accent", MainActivity.currentAccent());
        i.putExtra("source", "home");
        try {
            c.sendBroadcast(i);
            lastSignature = signature(c);
        } catch (Throwable ignored) { }
    }

    /** Shell 重装或首次启动时桌面状态签名变化检测需要重来一次。 */
    public static void invalidate() {
        lastSignature = null;
    }

    private static String signature(Context c) {
        boolean dim = c != null && c.getSharedPreferences("margin_home", Context.MODE_PRIVATE)
                .getInt("dim_after_sec", 300) > 0;
        return NightMode.mode(c) + "|" + NightMode.isNight(c) + "|"
                + NightMode.start(c) + "|" + NightMode.end(c) + "|"
                + Settings.getBool(c, Settings.KEY_MUSIC_NIGHT_VOL, false) + "|"
                + Settings.getBool(c, Settings.KEY_MUSIC_AUTO_QUEUE, true) + "|" + dim + "|"
                + Settings.getBool(c, Settings.KEY_MOTION_WAKE, true);
    }
}
