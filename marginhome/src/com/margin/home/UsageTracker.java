package com.margin.home;

import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Process;
import android.util.Log;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * 「足迹」的真实数据源：系统使用情况里的前台时长（≈ 亮屏使用时长）。
 *
 * API 27 上 `queryUsageStats` 只按整段区间聚合，拿不到「每天」的桶，
 * 所以改用 `queryEvents` 里的 MOVE_TO_FOREGROUND / MOVE_TO_BACKGROUND 配对累加，
 * 跨天按午夜切分。
 *
 * 开销控制：全量扫 182 天每天最多一次，其余时间只增量扫最近 2 天。
 * 没有 GET_USAGE_STATS 权限时返回空表，首页显示引导文案（不造假数据）。
 */
public final class UsageTracker {

    private static final String TAG = "UsageTracker";
    private static final String PREFS = "margin_usage";
    private static final String KEY_DAYS = "days_json";
    private static final String KEY_TS = "refreshed_at";
    private static final int DAYS = 182;
    private static final long FULL_REFRESH_INTERVAL = 24 * 3600 * 1000L;
    private static final long INCREMENTAL_INTERVAL = 10 * 60 * 1000L;
    private static final long CHUNK = 31L * 86400000L;

    private UsageTracker() { }

    public static boolean hasPermission(Context c) {
        try {
            AppOpsManager ops = (AppOpsManager) c.getSystemService(Context.APP_OPS_SERVICE);
            if (ops == null) return false;
            int mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(), c.getPackageName());
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 读缓存；按需全量或增量刷新。 */
    public static TreeMap<String, Integer> load(Context c) {
        SharedPreferences sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long ts = sp.getLong(KEY_TS, 0L);
        TreeMap<String, Integer> map = parse(sp.getString(KEY_DAYS, ""));
        long age = System.currentTimeMillis() - ts;
        if (map.isEmpty() || age > FULL_REFRESH_INTERVAL) {
            TreeMap<String, Integer> full = scan(c, DAYS);
            if (!full.isEmpty()) return full;
            return map;
        }
        if (age > INCREMENTAL_INTERVAL) {
            TreeMap<String, Integer> recent = scan(c, 2);
            for (Map.Entry<String, Integer> en : recent.entrySet()) {
                map.put(en.getKey(), en.getValue());
            }
            save(c, map);
        }
        return map;
    }

    /** 扫描最近 [days] 天的前台时长（分钟/天）。 */
    public static TreeMap<String, Integer> scan(Context c, int days) {
        TreeMap<String, Integer> out = new TreeMap<String, Integer>();
        if (!hasPermission(c)) return out;
        try {
            UsageStatsManager usm =
                    (UsageStatsManager) c.getSystemService(Context.USAGE_STATS_SERVICE);
            if (usm == null) return out;
            long now = System.currentTimeMillis();
            long start = now - days * 86400000L;
            SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            long from = start;
            int guard = 0;
            while (from < now && guard++ < 12) {
                long to = Math.min(now, from + CHUNK);
                scanRange(usm, fmt, from, to, out);
                from = to;
            }
            save(c, out);
            Log.i(TAG, "scan days=" + out.size() + " window=" + days);
        } catch (Throwable t) {
            Log.w(TAG, "scan failed", t);
        }
        return out;
    }

    private static void scanRange(UsageStatsManager usm, SimpleDateFormat fmt,
                                  long from, long to, TreeMap<String, Integer> out) {
        UsageEvents events = usm.queryEvents(from, to);
        if (events == null) return;
        UsageEvents.Event e = new UsageEvents.Event();
        long fgSince = -1L;
        while (events.hasNextEvent()) {
            events.getNextEvent(e);
            int type = e.getEventType();
            long ts = e.getTimeStamp();
            if (type == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                if (fgSince > 0 && ts > fgSince) addSpan(out, fmt, fgSince, ts);
                fgSince = ts;
            } else if (type == UsageEvents.Event.MOVE_TO_BACKGROUND) {
                if (fgSince > 0 && ts > fgSince) addSpan(out, fmt, fgSince, ts);
                fgSince = -1L;
            }
        }
        if (fgSince > 0 && to > fgSince) addSpan(out, fmt, fgSince, to);
    }

    /** 把一段前台时间按天（本地午夜）切分累加。 */
    private static void addSpan(TreeMap<String, Integer> out, SimpleDateFormat fmt,
                                long from, long to) {
        long cur = from;
        int guard = 0;
        while (cur < to && guard++ < 400) {
            Calendar cal = Calendar.getInstance(Locale.CHINA);
            cal.setTimeInMillis(cur);
            cal.set(Calendar.HOUR_OF_DAY, 0);
            cal.set(Calendar.MINUTE, 0);
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);
            long dayEnd = cal.getTimeInMillis() + 86400000L;
            long segEnd = Math.min(to, dayEnd);
            String key = fmt.format(new Date(cur));
            int minutes = (int) Math.max(0, (segEnd - cur) / 60000L);
            Integer old = out.get(key);
            out.put(key, (old == null ? 0 : old) + minutes);
            cur = segEnd;
        }
    }

    private static void save(Context c, TreeMap<String, Integer> map) {
        try {
            JSONObject o = new JSONObject();
            for (Map.Entry<String, Integer> en : map.entrySet()) {
                o.put(en.getKey(), en.getValue());
            }
            c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putString(KEY_DAYS, o.toString())
                    .putLong(KEY_TS, System.currentTimeMillis())
                    .apply();
        } catch (Throwable ignored) { }
    }

    private static TreeMap<String, Integer> parse(String json) {
        TreeMap<String, Integer> map = new TreeMap<String, Integer>();
        if (json == null || json.isEmpty()) return map;
        try {
            JSONObject o = new JSONObject(json);
            Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String k = it.next();
                map.put(k, o.optInt(k, 0));
            }
        } catch (Throwable ignored) { }
        return map;
    }

    /** 最近 [days] 天（含今天）的分钟数组，从旧到新。 */
    public static int[] recentMinutes(TreeMap<String, Integer> map, int days) {
        int[] out = new int[days];
        Calendar cal = Calendar.getInstance(Locale.CHINA);
        cal.add(Calendar.DAY_OF_YEAR, -(days - 1));
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        for (int i = 0; i < days; i++) {
            String key = fmt.format(cal.getTime());
            Integer v = map.get(key);
            out[i] = v == null ? 0 : v;
            cal.add(Calendar.DAY_OF_YEAR, 1);
        }
        return out;
    }

    public static int today(TreeMap<String, Integer> map) {
        String key = new SimpleDateFormat("yyyy-MM-dd", Locale.US)
                .format(new Date(System.currentTimeMillis()));
        Integer v = map.get(key);
        return v == null ? 0 : v;
    }

    public static int last7(TreeMap<String, Integer> map) {
        int[] days = recentMinutes(map, 7);
        int sum = 0;
        for (int d : days) sum += d;
        return sum;
    }

    /** 连续使用天数（今天没记录就从昨天往回数）。 */
    public static int streak(TreeMap<String, Integer> map) {
        int[] days = recentMinutes(map, 60);
        int idx = days.length - 1;
        if (days[idx] <= 0) idx--;
        int n = 0;
        for (int i = idx; i >= 0; i--) {
            if (days[i] <= 0) break;
            n++;
        }
        return n;
    }

    public static String formatDuration(int minutes) {
        if (minutes <= 0) return "0m";
        int h = minutes / 60;
        int m = minutes % 60;
        if (h <= 0) return m + "m";
        return h + "h" + (m > 0 ? m + "m" : "");
    }
}
