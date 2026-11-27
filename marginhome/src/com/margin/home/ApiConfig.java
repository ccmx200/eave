package com.margin.home;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 所有外部服务的 Key / 地址集中在这里。
 *
 * 优先级：扫码配置页（/settings）里填的 → 代码内置默认值。
 * 这样换 Key、换音色、换 Base URL 都不用重新打包。
 */
public final class ApiConfig {

    /** 内置默认值（配置页留空时用）。仓库版本不保存密钥，请在小度配置页填写。 */
    private static final String DEF_DOUBAO_KEY = "";
    private static final String DEF_TTS_VOICE = "zh_female_vv_uranus_bigtts";
    private static final String DEF_TTS_RESOURCE = "seed-tts-2.0";
    private static final String DEF_ASR_RESOURCE = "volc.seedasr.sauc.duration";
    private static final String DEF_DS_KEY = "";
    private static final String DEF_DS_BASE = "https://api.deepseek.com";

    static final String PREFS = "margin_api";

    private ApiConfig() { }

    private static SharedPreferences sp(Context c) {
        if (c == null) return null;
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static String get(Context c, String key, String def) {
        try {
            SharedPreferences p = sp(c);
            if (p == null) return def;
            String v = p.getString(key, "");
            if (v != null && !v.trim().isEmpty()) return v.trim();
        } catch (Throwable ignored) { }
        return def;
    }

    public static void put(Context c, String key, String value) {
        sp(c).edit().putString(key, value == null ? "" : value.trim()).apply();
    }

    // ---- 豆包（ASR + TTS 共用同一个 Api Key） ----
    public static String doubaoKey(Context c) {
        return get(c, "db_key", DEF_DOUBAO_KEY);
    }

    public static String ttsVoice(Context c) {
        return get(c, "db_voice", DEF_TTS_VOICE);
    }

    public static String ttsResource(Context c) {
        return get(c, "db_tts_res", DEF_TTS_RESOURCE);
    }

    public static String asrResource(Context c) {
        return get(c, "db_asr_res", DEF_ASR_RESOURCE);
    }

    // ---- DeepSeek ----
    public static String dsKey(Context c) {
        return get(c, "ds_key", DEF_DS_KEY);
    }

    public static String dsBase(Context c) {
        String base = get(c, "ds_base", DEF_DS_BASE);
        if (base.endsWith("/chat/completions")) return base;
        if (!base.endsWith("/")) base = base + "/";
        return base + "chat/completions";
    }

    // ---- 和风天气 ----
    public static String qwKey(Context c) {
        return get(c, "qw_key", "");
    }

    public static String qwHost(Context c) {
        return get(c, "qw_host", "");
    }

    // ---- 和风 JWT（Ed25519） ----
    public static String qwJwtIss(Context c) { return get(c, "qw_jwt_iss", ""); }

    public static String qwJwtSub(Context c) { return get(c, "qw_jwt_sub", ""); }

    public static String qwJwtKid(Context c) { return get(c, "qw_jwt_kid", ""); }

    public static String qwJwtKey(Context c) { return get(c, "qw_jwt_key", ""); }
}
