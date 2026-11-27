package com.margin.home;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * 本地记账：只存这块屏幕里，不上传。
 *
 * 数据：margin_ledger → [{"t":时间戳,"a":金额,"c":分类,"n":备注}]
 */
public final class Ledger {

    private static final String PREFS = "margin_ledger";
    private static final String KEY = "items";

    public static class Entry {
        public long time;
        public double amount;
        public String category = "";
        public String note = "";
    }

    private Ledger() { }

    public static void add(Context ctx, double amount, String category, String note) {
        try {
            JSONArray arr = load(ctx);
            JSONObject o = new JSONObject();
            o.put("t", System.currentTimeMillis());
            o.put("a", amount);
            o.put("c", category == null ? "" : category);
            o.put("n", note == null ? "" : note);
            arr.put(o);
            // 只保留最近 500 条
            JSONArray out = new JSONArray();
            int from = Math.max(0, arr.length() - 500);
            for (int i = from; i < arr.length(); i++) out.put(arr.getJSONObject(i));
            save(ctx, out);
        } catch (Throwable ignored) { }
    }

    public static List<Entry> all(Context ctx) {
        List<Entry> list = new ArrayList<Entry>();
        JSONArray arr = load(ctx);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Entry e = new Entry();
            e.time = o.optLong("t", 0);
            e.amount = o.optDouble("a", 0);
            e.category = o.optString("c", "");
            e.note = o.optString("n", "");
            list.add(e);
        }
        return list;
    }

    /** 本月统计：总额 + 分类合计 + 笔数。 */
    public static JSONObject monthSummary(Context ctx) {
        Calendar now = Calendar.getInstance();
        int year = now.get(Calendar.YEAR);
        int month = now.get(Calendar.MONTH);
        double total = 0;
        int count = 0;
        java.util.LinkedHashMap<String, Double> byCat = new java.util.LinkedHashMap<String, Double>();
        for (Entry e : all(ctx)) {
            Calendar c = Calendar.getInstance();
            c.setTimeInMillis(e.time);
            if (c.get(Calendar.YEAR) != year || c.get(Calendar.MONTH) != month) continue;
            total += e.amount;
            count++;
            String cat = e.category == null || e.category.isEmpty() ? "其他" : e.category;
            Double v = byCat.get(cat);
            byCat.put(cat, (v == null ? 0 : v) + e.amount);
        }
        JSONObject o = new JSONObject();
        try {
            o.put("total", total);
            o.put("count", count);
            JSONArray cats = new JSONArray();
            for (java.util.Map.Entry<String, Double> en : byCat.entrySet()) {
                JSONObject c = new JSONObject();
                c.put("name", en.getKey());
                c.put("amount", en.getValue());
                cats.put(c);
            }
            o.put("categories", cats);
        } catch (Throwable ignored) { }
        return o;
    }

    public static String fmt(double v) {
        if (v == Math.floor(v)) return String.format(Locale.US, "%.0f", v);
        return String.format(Locale.US, "%.2f", v);
    }

    private static JSONArray load(Context ctx) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            return new JSONArray(sp.getString(KEY, "[]"));
        } catch (Throwable t) {
            return new JSONArray();
        }
    }

    private static void save(Context ctx, JSONArray arr) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY, arr.toString()).apply();
    }
}
