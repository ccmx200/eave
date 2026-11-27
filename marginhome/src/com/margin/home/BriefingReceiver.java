package com.margin.home;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/** 每日播报到点：排下一天，然后拉起首页做播报。 */
public class BriefingReceiver extends BroadcastReceiver {

    private static final String TAG = "Briefing";

    @Override public void onReceive(Context context, Intent intent) {
        Log.i(TAG, "briefing fired");
        try { Briefing.scheduleNext(context); } catch (Exception ignored) { }
        try {
            Intent open = new Intent(context, MainActivity.class);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            open.putExtra("briefing", true);
            context.startActivity(open);
        } catch (Exception e) {
            Log.w(TAG, "start activity failed", e);
        }
    }
}
