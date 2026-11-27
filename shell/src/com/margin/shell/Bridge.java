package com.margin.shell;

import android.content.Context;
import android.content.Intent;

/** 独立进程与桌面 App 的桥：设置/小布/打开首页都发给 com.margin.home。 */
public final class Bridge {

    private Bridge() { }

    private static void send(Context c, String action) {
        try {
            Intent i = new Intent(action);
            i.setPackage("com.margin.home");
            c.sendBroadcast(i);
        } catch (Throwable ignored) { }
    }

    public static void setNightVolume(Context c, boolean on) {
        try {
            Intent i = new Intent("com.margin.shell.SET_NIGHT_VOL");
            i.setPackage("com.margin.home");
            i.putExtra("value", on);
            c.sendBroadcast(i);
        } catch (Throwable ignored) { }
    }

    public static void setAutoQueue(Context c, boolean on) {
        try {
            Intent i = new Intent("com.margin.shell.SET_AUTO_QUEUE");
            i.setPackage("com.margin.home");
            i.putExtra("value", on);
            c.sendBroadcast(i);
        } catch (Throwable ignored) { }
    }

    public static void setDim(Context c, boolean on) {
        try {
            Intent i = new Intent("com.margin.shell.SET_DIM");
            i.setPackage("com.margin.home");
            i.putExtra("value", on);
            c.sendBroadcast(i);
        } catch (Throwable ignored) { }
    }

    public static void startAssistant(Context c) {
        send(c, "com.margin.shell.START_ASSISTANT");
    }

    public static void openHome(Context c, boolean apps, boolean about) {
        try {
            Intent i = new Intent("com.margin.shell.OPEN_HOME");
            i.setPackage("com.margin.home");
            i.putExtra("apps", apps);
            i.putExtra("about", about);
            c.sendBroadcast(i);
        } catch (Throwable ignored) { }
    }

    public static boolean wakeRunning(Context c) {
        // 首页的 WakeService 默认常驻；独立进程拿不到对方静态状态，按“运行中”显示以保持与原面板一致。
        return true;
    }
}
