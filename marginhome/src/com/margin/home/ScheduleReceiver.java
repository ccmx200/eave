package com.margin.home;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/** 到点熄屏 / 亮屏，并把下一次排上。 */
public class ScheduleReceiver extends BroadcastReceiver {

    public static final String ACTION_POWER_OFF = "com.margin.home.POWER_OFF";
    public static final String ACTION_POWER_ON = "com.margin.home.POWER_ON";
    private static final String TAG = "ScheduleReceiver";

    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        String action = intent.getAction();
        try {
            if (ACTION_POWER_OFF.equals(action)) {
                Log.i(TAG, "power off schedule");
                // 仲裁：这是“计划熄屏”，先暂停画面唤醒，避免刚熄屏就被画面波动点亮。
                try {
                    CamWakeReceiver.pause(context);
                } catch (Throwable t) {
                    Log.w(TAG, "camwake pause failed", t);
                }
                // 先停音乐，再熄屏
                try {
                    context.getContentResolver().query(android.net.Uri.parse(
                            "content://com.md3music.md3music.tv.skill/control?action=pause"),
                            null, null, null, null);
                } catch (Throwable ignored) { }
                Shell.exec("input keyevent 223", true);   // KEYCODE_SLEEP
            } else if (ACTION_POWER_ON.equals(action)) {
                Log.i(TAG, "power on schedule");
                Shell.exec("input keyevent 224", true);   // KEYCODE_WAKEUP
                // 定时亮屏后恢复画面唤醒（若用户关了总开关，CamWake 会按自身配置忽略/报错）
                try {
                    CamWakeReceiver.resume(context);
                } catch (Throwable t) {
                    Log.w(TAG, "camwake resume failed", t);
                }
                Intent open = new Intent(context, MainActivity.class);
                open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                context.startActivity(open);
            }
        } catch (Throwable t) {
            Log.w(TAG, "handle failed", t);
        }
        // 排下一天
        PowerSchedule.apply(context);
    }
}
