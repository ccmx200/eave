package com.margin.home;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/** 提醒到点：拉起檐下首页并展示提醒卡片。 */
public class ReminderReceiver extends BroadcastReceiver {

    private static final String TAG = "Reminder";

    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String text = intent.getStringExtra("text");
        long at = intent.getLongExtra("at", 0L);
        Log.i(TAG, "fired at=" + at + " text=" + text);
        if (text == null || text.isEmpty()) text = "时间到了";
        Reminders.markFired(context, at);
        try {
            Intent open = new Intent(context, MainActivity.class);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            open.putExtra("reminder", text);
            context.startActivity(open);
        } catch (Exception e) {
            Log.w(TAG, "start activity failed", e);
        }
    }
}
