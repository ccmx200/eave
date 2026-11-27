package com.margin.home;

import android.content.Context;

import java.util.Calendar;

/**
 * 夜航统一状态：模式、时段和最终生效的背景。
 *
 * <p>桌面背景、夜间音量和发给 Shell 的主题状态都从这里取值，避免
 * “背景 22:00–07:00 / 音量 22:30–06:30” 这种两套时间窗漂移。</p>
 */
public final class NightMode {

    public static final String MODE_AUTO = "auto";
    public static final String MODE_DAY = "day";
    public static final String MODE_NIGHT = "night";

    private NightMode() { }

    public static String normalizeMode(String value) {
        if (MODE_DAY.equals(value)) return MODE_DAY;
        if (MODE_NIGHT.equals(value)) return MODE_NIGHT;
        return MODE_AUTO;
    }

    public static String mode(Context c) {
        String stored = Settings.getString(c, Settings.KEY_HOME_NIGHT_MODE, "");
        if (stored == null || stored.isEmpty()) {
            // 旧配置迁移：只存了 home.night.auto。
            boolean oldAuto = Settings.getBool(c, Settings.KEY_HOME_NIGHT_AUTO, true);
            return oldAuto ? MODE_AUTO : MODE_DAY;
        }
        return normalizeMode(stored);
    }

    public static String start(Context c) {
        return normalizeTime(Settings.getString(c, Settings.KEY_HOME_NIGHT_START, ""),
                Settings.getString(c, Settings.KEY_MUSIC_NIGHT_START,
                        Settings.DEFAULT_HOME_NIGHT_START));
    }

    public static String end(Context c) {
        return normalizeTime(Settings.getString(c, Settings.KEY_HOME_NIGHT_END, ""),
                Settings.getString(c, Settings.KEY_MUSIC_NIGHT_END,
                        Settings.DEFAULT_HOME_NIGHT_END));
    }

    public static String normalizeTime(String value, String fallback) {
        if (value == null) return fallback;
        String s = value.trim();
        int p = s.indexOf(':');
        if (p <= 0 || p != s.lastIndexOf(':') || p == s.length() - 1) return fallback;
        try {
            int h = Integer.parseInt(s.substring(0, p));
            int m = Integer.parseInt(s.substring(p + 1));
            if (h < 0 || h > 23 || m < 0 || m > 59) return fallback;
            return (h < 10 ? "0" : "") + h + ":" + (m < 10 ? "0" : "") + m;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public static boolean isNightMode(String background) {
        return AuroraView.MODE_STARS.equals(background)
                || AuroraView.MODE_REDFLOW.equals(background);
    }

    public static boolean isScheduledNight(Context c) {
        return isScheduledNight(start(c), end(c), Calendar.getInstance());
    }

    public static boolean isScheduledNight(String start, String end, Calendar now) {
        int s = minutes(start, 22 * 60);
        int e = minutes(end, 7 * 60);
        if (s == e) return false;
        int t = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
        return s > e ? (t >= s || t < e) : (t >= s && t < e);
    }

    private static int minutes(String value, int fallback) {
        int p = value == null ? -1 : value.indexOf(':');
        if (p <= 0) return fallback;
        try {
            return Integer.parseInt(value.substring(0, p)) * 60
                    + Integer.parseInt(value.substring(p + 1));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** 桌面实际使用的背景模式。night 强制星空；day 只是不自动切，用户手选夜航背景仍生效。 */
    public static String effectiveBackground(Context c) {
        String selected = Settings.getString(c, Settings.KEY_HOME_BG_MODE,
                Settings.DEFAULT_HOME_BG_MODE);
        String m = mode(c);
        if (MODE_NIGHT.equals(m)) return AuroraView.MODE_STARS;
        if (isNightMode(selected)) return selected;
        if (MODE_AUTO.equals(m) && isScheduledNight(c) && !"off".equals(selected)) {
            return AuroraView.MODE_STARS;
        }
        return selected;
    }

    /** Shell 控制中心跟随的是桌面最终呈现的明暗，而不是模式字段本身。 */
    public static boolean isNight(Context c) {
        return isNightMode(effectiveBackground(c));
    }

    public static String nextMode(String current) {
        String m = normalizeMode(current);
        if (MODE_AUTO.equals(m)) return MODE_DAY;
        if (MODE_DAY.equals(m)) return MODE_NIGHT;
        return MODE_AUTO;
    }

    public static String label(String mode) {
        String m = normalizeMode(mode);
        if (MODE_DAY.equals(m)) return "日间";
        if (MODE_NIGHT.equals(m)) return "夜间";
        return "自动";
    }
}
