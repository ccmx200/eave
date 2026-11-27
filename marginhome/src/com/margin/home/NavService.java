package com.margin.home;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;

/** 系统导航服务：返回 / 主页 / 最近任务（替代被删掉的当贝/小度手势）。 */
public class NavService extends AccessibilityService {

    private static final String TAG = "NavService";
    private static volatile NavService instance;

    /** 覆盖安装/重启后无障碍授权可能被 ROM 清掉，用 root/系统权限把本服务写回系统设置。 */
    public static void ensureEnabled(final Context c) {
        if (c == null) return;
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    String comp = c.getPackageName() + "/" + NavService.class.getName();
                    String shell = "com.margin.shell/com.margin.shell.ShellNavService";
                    boolean hasShell = false;
                    try {
                        c.getPackageManager().getPackageInfo("com.margin.shell", 0);
                        hasShell = true;
                    } catch (Throwable ignored) { }
                    String cur = android.provider.Settings.Secure.getString(
                            c.getContentResolver(),
                            android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
                    if (cur == null) cur = "";
                    boolean need = !cur.contains(comp) || (hasShell && !cur.contains(shell));
                    if (need) {
                        StringBuilder next = new StringBuilder(cur);
                        if (!cur.contains(comp)) {
                            if (next.length() > 0) next.append(':');
                            next.append(comp);
                        }
                        if (hasShell && !next.toString().contains(shell)) {
                            if (next.length() > 0) next.append(':');
                            next.append(shell);
                        }
                        String value = next.toString();
                        try {
                            android.provider.Settings.Secure.putString(
                                    c.getContentResolver(),
                                    android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                                    value);
                        } catch (Throwable t) {
                            Log.w(TAG, "put ENABLED_ACCESSIBILITY_SERVICES failed", t);
                            // 数据安装/无 WRITE_SECURE_SETTINGS 时走 root shell 兜底
                            try {
                                Shell.exec("settings put secure enabled_accessibility_services '"
                                        + value + "'", true);
                            } catch (Throwable ignored) { }
                        }
                    }
                    try {
                        android.provider.Settings.Secure.putInt(
                                c.getContentResolver(),
                                android.provider.Settings.Secure.ACCESSIBILITY_ENABLED, 1);
                    } catch (Throwable t) {
                        Log.w(TAG, "put ACCESSIBILITY_ENABLED failed", t);
                        try { Shell.exec("settings put secure accessibility_enabled 1", true); }
                        catch (Throwable ignored) { }
                    }
                    Log.i(TAG, "accessibility ensure done");
                } catch (Throwable t) {
                    Log.w(TAG, "ensure accessibility failed", t);
                }
            }
        }, "nav-enable").start();
    }

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        Log.i(TAG, "connected");
    }

    @Override public void onDestroy() {
        instance = null;
        Log.i(TAG, "destroyed");
        super.onDestroy();
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }

    @Override public void onInterrupt() { }

    public static boolean isReady() { return instance != null; }

    public static boolean back() { return perform(GLOBAL_ACTION_BACK); }

    public static boolean home() { return perform(GLOBAL_ACTION_HOME); }

    public static boolean recents() { return perform(GLOBAL_ACTION_RECENTS); }

    private static boolean perform(int action) {
        NavService s = instance;
        if (s == null) return false;
        try {
            return s.performGlobalAction(action);
        } catch (Exception e) {
            return false;
        }
    }
}
