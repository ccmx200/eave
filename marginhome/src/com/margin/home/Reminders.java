package com.margin.home;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 提醒 / 闹钟 / 倒计时：AlarmManager + BroadcastReceiver。
 *
 * 到点后拉起檐下首页并显示提醒卡片（顺带 TTS 播报），列表存在 SharedPreferences。
 */
public class Reminders {

    private static final String TAG = "Reminders";
    private static final String PREFS = "margin_reminders";
    private static final String KEY = "items";

    public static class Item {
        public long at;
        public String text;
        public int requestCode;
    }

    /** 设置一个提醒；[atMs] 是绝对时间戳。 */
    public static boolean add(Context ctx, long atMs, String text) {
        if (atMs <= System.currentTimeMillis()) return false;
        int code = (int) (atMs % 100000) * 10 + (int) (text.hashCode() & 0xF);
        Intent i = new Intent(ctx, ReminderReceiver.class);
        i.putExtra("text", text);
        i.putExtra("at", atMs);
        PendingIntent pi = PendingIntent.getBroadcast(ctx, code, i,
                PendingIntent.FLAG_UPDATE_CURRENT);
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return false;
        try {
            am.setExact(AlarmManager.RTC_WAKEUP, atMs, pi);
        } catch (Exception e) {
            Log.w(TAG, "setExact failed", e);
            return false;
        }
        saveItem(ctx, atMs, text);
        Log.i(TAG, "reminder at " + atMs + " text=" + text);
        return true;
    }

    /** 取消所有未触发的提醒。 */
    public static int cancelAll(Context ctx) {
        List<Item> items = load(ctx);
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        int n = 0;
        for (Item it : items) {
            if (it.at <= System.currentTimeMillis()) continue;
            Intent i = new Intent(ctx, ReminderReceiver.class);
            PendingIntent pi = PendingIntent.getBroadcast(ctx, it.requestCode, i,
                    PendingIntent.FLAG_UPDATE_CURRENT);
            if (am != null) {
                try { am.cancel(pi); n++; } catch (Exception ignored) { }
            }
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY).apply();
        return n;
    }

    public static void markFired(Context ctx, long at) {
        List<Item> items = load(ctx);
        JSONArray arr = new JSONArray();
        for (Item it : items) {
            if (it.at == at) continue;
            try {
                arr.put(new JSONObject().put("at", it.at).put("text", it.text)
                        .put("code", it.requestCode));
            } catch (Exception ignored) { }
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY, arr.toString()).apply();
    }

    private static void saveItem(Context ctx, long at, String text) {
        List<Item> items = load(ctx);
        JSONArray arr = new JSONArray();
        for (Item it : items) {
            if (it.at <= System.currentTimeMillis()) continue;
            try {
                arr.put(new JSONObject().put("at", it.at).put("text", it.text)
                        .put("code", it.requestCode));
            } catch (Exception ignored) { }
        }
        try {
            arr.put(new JSONObject().put("at", at).put("text", text)
                    .put("code", (int) (at % 100000) * 10 + (text.hashCode() & 0xF)));
        } catch (Exception ignored) { }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY, arr.toString()).apply();
    }

    public static List<Item> load(Context ctx) {
        List<Item> out = new ArrayList<Item>();
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        try {
            JSONArray arr = new JSONArray(sp.getString(KEY, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Item it = new Item();
                it.at = o.optLong("at", 0);
                it.text = o.optString("text", "");
                it.requestCode = o.optInt("code", 0);
                out.add(it);
            }
        } catch (Exception ignored) { }
        return out;
    }

    /** 按内容/时间取消匹配的提醒；[q] 为空则全部取消。 */
    public static int cancelMatching(Context ctx, String q) {
        List<Item> items = load(ctx);
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        SimpleDateFormat f = new SimpleDateFormat("HH:mm", Locale.CHINA);
        String query = q == null ? "" : q.trim();
        JSONArray keep = new JSONArray();
        int n = 0;
        for (Item it : items) {
            boolean match = query.isEmpty()
                    || it.text.contains(query)
                    || f.format(new Date(it.at)).equals(query);
            if (match) {
                Intent i = new Intent(ctx, ReminderReceiver.class);
                PendingIntent pi = PendingIntent.getBroadcast(ctx, it.requestCode, i,
                        PendingIntent.FLAG_UPDATE_CURRENT);
                if (am != null) { try { am.cancel(pi); } catch (Exception ignored) { } }
                n++;
            } else {
                try {
                    keep.put(new JSONObject().put("at", it.at).put("text", it.text)
                            .put("code", it.requestCode));
                } catch (Exception ignored) { }
            }
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY, keep.toString()).apply();
        return n;
    }

    /** 取消某个时刻的提醒（勾选完成时用）。 */
    public static boolean cancelAt(Context ctx, long at) {
        List<Item> items = load(ctx);
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        JSONArray keep = new JSONArray();
        boolean hit = false;
        for (Item it : items) {
            if (it.at == at) {
                Intent i = new Intent(ctx, ReminderReceiver.class);
                PendingIntent pi = PendingIntent.getBroadcast(ctx, it.requestCode, i,
                        PendingIntent.FLAG_UPDATE_CURRENT);
                if (am != null) { try { am.cancel(pi); } catch (Exception ignored) { } }
                hit = true;
            } else {
                try {
                    keep.put(new JSONObject().put("at", it.at).put("text", it.text)
                            .put("code", it.requestCode));
                } catch (Exception ignored) { }
            }
        }
        if (hit) {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putString(KEY, keep.toString()).apply();
        }
        return hit;
    }

    /** 给模型/日志用的一行摘要。 */
    public static String describe(Context ctx) {
        List<Item> items = load(ctx);
        long now = System.currentTimeMillis();
        StringBuilder sb = new StringBuilder();
        SimpleDateFormat f = new SimpleDateFormat("HH:mm", Locale.CHINA);
        int n = 0;
        for (Item it : items) {
            if (it.at <= now) continue;
            if (n > 0) sb.append("；");
            sb.append(f.format(new Date(it.at))).append(" ").append(it.text);
            n++;
        }
        return n == 0 ? "" : sb.toString();
    }
}
