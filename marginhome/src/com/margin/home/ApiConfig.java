package com.margin.home;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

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

    private static final ConcurrentHashMap<String, String> CACHE = new ConcurrentHashMap<String, String>();
    private static volatile boolean cacheLoaded;
    private static final Object CACHE_LOCK = new Object();

    private ApiConfig() { }

    private static SharedPreferences sp(Context c) {
        if (c == null) return null;
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static void ensureCacheLoaded(Context c) {
        if (cacheLoaded) return;
        // 没有可用 Context 时绝不标记已加载，否则缓存永久为空且不再重试。
        if (c == null) return;
        synchronized (CACHE_LOCK) {
            if (cacheLoaded) return;
            SharedPreferences p = sp(c);
            if (p == null) return;
            try {
                Map<String, ?> values = p.getAll();
                for (Map.Entry<String, ?> entry : values.entrySet()) {
                    Object value = entry.getValue();
                    if (value instanceof String) CACHE.put(entry.getKey(), (String) value);
                }
                cacheLoaded = true;
            } catch (Throwable ignored) { }
        }
    }

    private static String get(Context c, String key, String def) {
        ensureCacheLoaded(c);
        try {
            String value = CACHE.get(key);
            if (value != null && !value.trim().isEmpty()) return value.trim();
        } catch (Throwable ignored) { }
        return def;
    }

    public static void put(Context c, String key, String value) {
        String normalized = value == null ? "" : value.trim();
        ensureCacheLoaded(c);
        CACHE.put(key, normalized);
        SharedPreferences p = sp(c);
        if (p != null) p.edit().putString(key, normalized).apply();
    }

    // ---- 豆包（ASR + TTS 共用同一个 Api Key） ----
    public static String doubaoKey(Context c) {
        return get(c, "db_key", DEF_DOUBAO_KEY);
    }

    /**
     * 旧版控制台的 App ID。
     *
     * 火山引擎有两套鉴权：
     *   新版控制台：X-Api-Key（一个 API Key 就够）
     *   旧版控制台：X-Api-App-Id（App ID）+ X-Api-Access-Key（Access Token）
     * 只填了 Access Token 却按新版发 X-Api-Key 时，网关会回
     * `45000000 app key not found in header or query` —— 看起来像"密钥没配"，
     * 实际是缺 App ID。填了这一栏才走旧版鉴权。
     */
    public static String doubaoAppId(Context c) {
        return get(c, "db_appid", "");
    }

    /** 是否走旧版控制台鉴权（填了 App ID 就算）。 */
    public static boolean doubaoLegacyAuth(Context c) {
        return !doubaoAppId(c).isEmpty();
    }

    /** ASR（WebSocket 握手头）用：按控制台版本放对应的鉴权头。 */
    public static void applyDoubaoAuth(Map<String, String> headers, Context c) {
        if (doubaoLegacyAuth(c)) {
            headers.put("X-Api-App-Id", doubaoAppId(c));
            headers.put("X-Api-Access-Key", doubaoKey(c));
        } else {
            headers.put("X-Api-Key", doubaoKey(c));
        }
    }

    /** TTS（HTTP）用：同上，写到 HttpURLConnection 上。 */
    public static void applyDoubaoAuth(java.net.HttpURLConnection conn, Context c) {
        if (doubaoLegacyAuth(c)) {
            conn.setRequestProperty("X-Api-App-Id", doubaoAppId(c));
            conn.setRequestProperty("X-Api-Access-Key", doubaoKey(c));
        } else {
            conn.setRequestProperty("X-Api-Key", doubaoKey(c));
        }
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

    public static String dsBaseRaw(Context c) {
        return get(c, "ds_base", DEF_DS_BASE);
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
