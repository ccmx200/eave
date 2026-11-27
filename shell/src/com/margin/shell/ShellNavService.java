package com.margin.shell;

import android.accessibilityservice.AccessibilityService;
import android.view.accessibility.AccessibilityEvent;

/** 仅用于取全局 BACK / HOME / RECENTS，不读窗口内容。 */
public class ShellNavService extends AccessibilityService {

    private static volatile ShellNavService instance;

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
    }

    @Override public void onDestroy() {
        instance = null;
        super.onDestroy();
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }

    @Override public void onInterrupt() { }

    public static boolean isReady() { return instance != null; }

    public static boolean back() { return perform(GLOBAL_ACTION_BACK); }
    public static boolean home() { return perform(GLOBAL_ACTION_HOME); }
    public static boolean recents() { return perform(GLOBAL_ACTION_RECENTS); }

    private static boolean perform(int action) {
        ShellNavService s = instance;
        if (s == null) return false;
        try { return s.performGlobalAction(action); }
        catch (Throwable t) { return false; }
    }
}
