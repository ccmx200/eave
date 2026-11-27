package com.margin.home;

import android.content.Context;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 主动建议：从天气 + 时段推几条「恰到好处」的卡片。
 * 借鉴 ColorOS 小布建议的思路，但用规则而不是模型——这块屏幕没有端侧算力。
 */
public final class Suggestions {

    public static final class Item {
        public String id;     // 规则 id，用于「忽略今天」记忆
        public String title;
        public String sub;
        public int color;
        public int icon;      // 0 太阳 1 云 2 雨 3 雪 4 风 5 空气 6 月亮
        public String speak;  // 点开/播报时说的话
    }

    private static final String PREFS = "margin_sugg";

    /** 忽略某条建议（今天内不再出现）。 */
    public static void ignore(Context ctx, String id) {
        if (id == null || id.isEmpty()) return;
        String day = new java.text.SimpleDateFormat("yyyyMMdd", Locale.US)
                .format(new java.util.Date());
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(id, day).apply();
    }

    private static boolean ignoredToday(Context ctx, String id) {
        String day = new java.text.SimpleDateFormat("yyyyMMdd", Locale.US)
                .format(new java.util.Date());
        return day.equals(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(id, ""));
    }

    private Suggestions() { }

    public static List<Item> compute(Context ctx, Weather w) {
        List<Item> out = new ArrayList<Item>();
        int hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        int code = w.code;
        float t = parseTemp(w.temp);
        float hi = w.dayMax[0], lo = w.dayMin[0];
        String q = w.quality == null ? "" : w.quality;

        boolean rain = (code >= 51 && code <= 67) || (code >= 80 && code <= 82) || code >= 95;
        boolean snow = code >= 71 && code <= 77;

        if (snow) {
            out.add(item("snow", "要下雪了", "路面可能湿滑，出门慢一点", 0xFF6FA8FF, 3,
                    "今天有雪，路面可能湿滑，出门慢一点"));
        } else if (rain) {
            out.add(item("rain", "今天有雨", "记得带伞，别淋着", 0xFF3E8BFF, 2,
                    "今天有雨，记得带伞"));
        }

        if (t <= -5) {
            out.add(item("cold", "外面很冷", String.format(Locale.US, "室外 %s，穿厚一点再出门", w.temp),
                    0xFF7B7BFF, 3, "外面很冷，穿厚一点再出门"));
        } else if (t >= 30) {
            out.add(item("hot", "今天很热", String.format(Locale.US, "室外 %s，注意补水、别久晒", w.temp),
                    0xFFFF9F43, 0, "今天很热，注意补水和防晒"));
        } else if (t != 0 && (hi - lo) >= 10) {
            out.add(item("diff", "早晚温差大", String.format(Locale.US, "今天 %d~%d°，早晚加件外套",
                    Math.round(lo), Math.round(hi)), 0xFFFFB86B, 5,
                    "今天早晚温差大，早晚记得加件外套"));
        }

        if (q.contains("重度") || q.contains("严重") || q.contains("霾")) {
            out.add(item("air", "空气不太好", "减少户外活动，窗先别开", 0xFF9C7BFF, 5,
                    "空气不太好，尽量减少户外活动"));
        } else if (w.wind != null && (w.wind.contains("5级") || w.wind.contains("6级") || w.wind.contains("7级"))) {
            out.add(item("wind", "风有点大", "出门注意帽子和外套", 0xFF6FD3C7, 4,
                    "今天风有点大，出门注意保暖"));
        }

        if (out.isEmpty()) {
            if (hour >= 22 || hour < 6) {
                out.add(item("night", "夜深了", "要不要放点轻音乐，早点休息", 0xFF8C6BFF, 6,
                        "夜深了，要不要放点轻音乐"));
            } else if (hour < 11) {
                out.add(item("morning", "上午好", w.desc + " " + w.temp + "，今天也顺利", 0xFF00AEEC, 0,
                        "上午好，今天天气" + w.desc));
            } else {
                out.add(item("nice", "天气不错", w.desc + " " + w.temp + "，适合出门走走", 0xFF00AEEC, 0,
                        "今天天气不错，适合出门走走"));
            }
        }
        // 忽略掉今天点过「不看了」的规则
        List<Item> kept = new ArrayList<Item>();
        for (Item it : out) {
            if (!ignoredToday(ctx, it.id)) kept.add(it);
        }
        if (kept.size() > 2) kept = kept.subList(0, 2);
        return kept;
    }

    /** 首页那条小提示：取第一条建议的短句。 */
    public static String chipText(Context ctx, Weather w) {
        List<Item> list = compute(ctx, w);
        return list.isEmpty() ? "" : list.get(0).title + " · " + list.get(0).sub;
    }

    private static Item item(String id, String title, String sub, int color, int icon, String speak) {
        Item i = new Item();
        i.id = id;
        i.title = title;
        i.sub = sub;
        i.color = color;
        i.icon = icon;
        i.speak = speak;
        return i;
    }

    private static float parseTemp(String s) {
        if (s == null) return 0;
        try {
            return Float.parseFloat(s.replaceAll("[^0-9.\\-]", ""));
        } catch (Exception e) {
            return 0;
        }
    }
}
