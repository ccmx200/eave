package com.margin.home;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.util.Log;

import java.util.Calendar;
import java.util.Locale;

/**
 * 定时开关机（熄屏 / 亮屏）。
 *
 * 真正的"关机"是熄屏 + 暂停音乐；"开机"是亮屏并拉起首页。
 * 时间存在 margin_power，闹钟用 AlarmManager（RTC_WAKEUP），重启后自动重排。
 */
public final class PowerSchedule {

    private static final String TAG = "PowerSchedule";
    private static final String PREFS = "margin_power";

    private PowerSchedule() { }

    public static boolean enabled(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("enabled", false);
    }

    public static String describe(Context c) {
        if (!enabled(c)) return "定时开关机：未开启";
        SharedPreferences sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return "定时开关机：" + fmt(sp.getInt("off_h", 23), sp.getInt("off_m", 0))
                + " 熄屏，" + fmt(sp.getInt("on_h", 7), sp.getInt("on_m", 0)) + " 亮屏";
    }

    public static void save(Context c, int offH, int offM, int onH, int onM, boolean on) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putInt("off_h", offH)
                .putInt("off_m", offM)
                .putInt("on_h", onH)
                .putInt("on_m", onM)
                .putBoolean("enabled", on)
                .apply();
        apply(c);
    }

    /** 重新排两个闹钟（每次触发后也会调一次，排到下一天）。 */
    public static void apply(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent off = pending(c, ScheduleReceiver.ACTION_POWER_OFF, 1001);
        PendingIntent on = pending(c, ScheduleReceiver.ACTION_POWER_ON, 1002);
        am.cancel(off);
        am.cancel(on);
        if (!enabled(c)) return;

        SharedPreferences sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long offAt = next(sp.getInt("off_h", 23), sp.getInt("off_m", 0));
        long onAt = next(sp.getInt("on_h", 7), sp.getInt("on_m", 0));
        set(am, offAt, off, "off");
        set(am, onAt, on, "on");
    }

    private static void set(AlarmManager am, long at, PendingIntent pi, String what) {
        try {
            if (Build.VERSION.SDK_INT >= 23) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            } else {
                am.setExact(AlarmManager.RTC_WAKEUP, at, pi);
            }
            Log.i(TAG, "scheduled " + what + " at " + at);
        } catch (Throwable t) {
            Log.w(TAG, "schedule " + what + " failed", t);
        }
    }

    private static PendingIntent pending(Context c, String action, int req) {
        Intent i = new Intent(c, ScheduleReceiver.class);
        i.setAction(action);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(c, req, i, flags);
    }

    private static long next(int h, int m) {
        Calendar now = Calendar.getInstance();
        Calendar t = Calendar.getInstance();
        t.set(Calendar.HOUR_OF_DAY, h);
        t.set(Calendar.MINUTE, m);
        t.set(Calendar.SECOND, 0);
        t.set(Calendar.MILLISECOND, 0);
        if (t.getTimeInMillis() <= now.getTimeInMillis() + 30_000L) {
            t.add(Calendar.DAY_OF_YEAR, 1);
        }
        return t.getTimeInMillis();
    }

    public static String fmt(int h, int m) {
        return String.format(Locale.US, "%02d:%02d", h, m);
    }
}
