package com.margin.home;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.util.Log;

import java.util.Calendar;
import java.util.Locale;

/**
 * 每日播报（早报）：到点报天气 + 备忘 + 待响提醒。
 *
 * AlarmManager 不支持「每天同一时刻」的精确重复（API 19+ setRepeating 不准），
 * 所以每次触发后由 receiver 重新排下一天。
 */
public class Briefing {

    private static final String TAG = "Briefing";
    private static final String PREFS = "margin_briefing";
    private static final int RC = 7;

    public static void set(Context ctx, int hour, int minute) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        sp.edit().putInt("hour", hour).putInt("minute", minute).putBoolean("on", true).apply();
        scheduleNext(ctx);
    }

    public static void cancel(Context ctx) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean("on", false).apply();
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am != null) {
            try { am.cancel(pi(ctx)); } catch (Exception ignored) { }
        }
    }

    public static boolean enabled(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("on", false);
    }

    public static String describe(Context ctx) {
        if (!enabled(ctx)) return "";
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return String.format(Locale.CHINA, "%02d:%02d 每日播报",
                sp.getInt("hour", 7), sp.getInt("minute", 0));
    }

    /** 排下一次（今天还没到就今天，否则明天）。 */
    public static void scheduleNext(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!sp.getBoolean("on", false)) return;
        int hour = sp.getInt("hour", 7);
        int minute = sp.getInt("minute", 0);
        Calendar c = Calendar.getInstance(Locale.CHINA);
        c.set(Calendar.HOUR_OF_DAY, hour);
        c.set(Calendar.MINUTE, minute);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        if (c.getTimeInMillis() <= System.currentTimeMillis() + 5000) {
            c.add(Calendar.DAY_OF_YEAR, 1);
        }
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        try {
            am.setExact(AlarmManager.RTC_WAKEUP, c.getTimeInMillis(), pi(ctx));
            Log.i(TAG, "next briefing at " + c.getTime());
        } catch (Exception e) {
            Log.w(TAG, "schedule failed", e);
        }
    }

    private static PendingIntent pi(Context ctx) {
        Intent i = new Intent(ctx, BriefingReceiver.class);
        return PendingIntent.getBroadcast(ctx, RC, i, PendingIntent.FLAG_UPDATE_CURRENT);
    }
}
