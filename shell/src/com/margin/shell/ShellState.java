package com.margin.shell;

import android.content.Intent;

/**
 * 桌面推过来的状态快照 + Shell 主题 token。
 *
 * <p>Shell 不自己判断时间、不写本地影子设置；这个类只负责渲染和转发命令。</p>
 */
public final class ShellState {

    public static final String MODE_AUTO = "auto";
    public static final String MODE_DAY = "day";
    public static final String MODE_NIGHT = "night";

    public boolean night;
    public String mode = MODE_AUTO;
    public String bg = "";
    public String start = "22:00";
    public String end = "07:00";
    public boolean nightVol;
    public boolean autoQueue = true;
    public boolean dim = true;
    public boolean camwake = true;
    public int accent = 0xFF00AEEC;

    public static ShellState defaults() {
        return new ShellState();
    }

    public static ShellState fromIntent(Intent i) {
        ShellState s = new ShellState();
        if (i == null) return s;
        s.night = i.getBooleanExtra("night", false);
        s.mode = normalizeMode(i.getStringExtra("mode"));
        s.bg = i.getStringExtra("bg");
        if (s.bg == null) s.bg = "";
        String st = i.getStringExtra("start");
        String en = i.getStringExtra("end");
        if (st != null && st.length() == 5) s.start = st;
        if (en != null && en.length() == 5) s.end = en;
        s.nightVol = i.getBooleanExtra("nightvol", false);
        s.autoQueue = i.getBooleanExtra("autoqueue", true);
        s.dim = i.getBooleanExtra("dim", true);
        s.camwake = i.getBooleanExtra("camwake", true);
        s.accent = i.getIntExtra("accent", s.accent);
        return s;
    }

    public static String normalizeMode(String value) {
        if (MODE_DAY.equals(value)) return MODE_DAY;
        if (MODE_NIGHT.equals(value)) return MODE_NIGHT;
        return MODE_AUTO;
    }

    public static String nextMode(String current) {
        String m = normalizeMode(current);
        if (MODE_AUTO.equals(m)) return MODE_DAY;
        if (MODE_DAY.equals(m)) return MODE_NIGHT;
        return MODE_AUTO;
    }

    public static String modeLabel(String mode) {
        String m = normalizeMode(mode);
        if (MODE_DAY.equals(m)) return "日间";
        if (MODE_NIGHT.equals(m)) return "夜间";
        return "自动";
    }

    /** 夜间把桌面强调色提亮一点，避免蓝色在深底上发闷。 */
    public int accent() {
        if (!night) return accent;
        int a = 0xFF000000;
        int r = (accent >> 16) & 0xFF;
        int g = (accent >> 8) & 0xFF;
        int b = accent & 0xFF;
        r = r + (255 - r) * 35 / 100;
        g = g + (255 - g) * 35 / 100;
        b = b + (255 - b) * 35 / 100;
        return a | (r << 16) | (g << 8) | b;
    }

    public int surface() { return night ? 0xE21B1D21 : 0xCEF5F6F7; }
    public int card() { return night ? 0xF2262A30 : 0xFFFFFFFF; }
    public int ink() { return night ? 0xFFF4EBDD : 0xFF1A1A1A; }
    public int sub() { return night ? 0xFFC9BBA8 : 0xFF6B7280; }
    public int muted() { return night ? 0xFFB5A793 : 0xFF4B5563; }
    public int icon() { return night ? 0xFFE0D2BC : 0xFF1A1A1A; }
    public int chipOn() { return night ? 0xFF343940 : 0xFFFFFFFF; }
    public int chipOff() { return night ? 0x14262A30 : 0x12000000; }
    public int chipStroke() { return night ? 0x24FFFFFF : 0x14000000; }
    public int track() { return night ? 0x24FFFFFF : 0x14000000; }
    public int divider() { return track(); }
    public int scrim() { return night ? 0xB3000000 : 0x8C000000; }
    public int backdropTint() { return night ? 0x3D000000 : 0x26000000; }
    public int coverPlaceholder() { return night ? 0xFF343940 : 0xFFE9EBEF; }
    public int coverEmptyIcon() { return night ? 0xFFB5A793 : 0xFFB4B8BE; }
}
