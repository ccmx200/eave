package com.margin.home;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 统一配置层：所有「可以调的小心思」都登记在这里，不再散落成硬编码。
 *
 * 取值：Settings.getInt(ctx, "music.count", 6)
 * 写入：Settings.setInt(ctx, "music.count", 10)  —— 会发广播，界面可以即时响应
 * 列表：Settings.describe() 给扫码控制台用
 */
public final class Settings {

    public static final String ACTION_CHANGED = "com.margin.home.SETTING_CHANGED";
    private static final String PREFS = "margin_settings";

    /** 卡片顺序（逗号分隔，只有列出的才显示）。 */
    public static final String KEY_CARDS = "cards.layout";
    public static final String DEFAULT_CARDS = "footprint,weather,quick,media,pill";

    public static final String KEY_MUSIC_COUNT = "music.count";          // 一次找几首
    public static final String KEY_MUSIC_AUTO_QUEUE = "music.autoqueue"; // 后台自动续歌
    public static final String KEY_MUSIC_NIGHT_VOL = "music.nightvol";   // 夜间自动音量
    public static final String KEY_MUSIC_NIGHT_VOLUME = "music.nightvol.level";
    public static final String KEY_MUSIC_NIGHT_START = "music.nightvol.start";
    public static final String KEY_MUSIC_NIGHT_END = "music.nightvol.end";
    /** 唤醒词预设：xiaobu2（默认，小布/小布小布）、xiaobu、nihao、xiaodu、hei。 */
    public static final String KEY_WAKE_WORD = "wake.word";
    public static final String DEFAULT_WAKE_WORD = "xiaobu2";
    /** 主页背景：fog（暖雾，默认）/ flow（暖纸汇流）/ off。 */
    public static final String KEY_HOME_BG_MODE = "home.bg.mode";
    public static final String DEFAULT_HOME_BG_MODE = "fog";
    public static final String KEY_HOME_BG_INTENSITY = "home.bg.intensity";
    /** 连续对话：回答结束后自动开 follow-up，窗口内不用再说唤醒词。 */
    public static final String KEY_VOICE_CONTINUOUS = "voice.continuous";
    /** 播报打断：TTS 播报期间再次说唤醒词可中止当前回答，重新聆听。 */
    public static final String KEY_VOICE_BARGE_IN = "voice.bargein";
    /** 对话落盘：把每轮原话写入本地 events.log，用于偏好学习；可关闭。 */
    public static final String KEY_VOICE_EVENT_LOG = "voice.eventlog";
    /** 端上合成：用系统 TTS 播报，省掉云端合成往返；关掉则整体走豆包 TTS。 */
    public static final String KEY_TTS_LOCAL = "voice.tts.local";
    /** 端上识别：sherpa-onnx 离线中文模型；关掉才回退豆包云端 ASR。 */
    public static final String KEY_ASR_LOCAL = "voice.asr.local";
    /** 默认组合：端上识别 + 云端合成（识别离线省钱，播报保留小布音色）。 */
    public static final boolean DEFAULT_ASR_LOCAL = true;
    public static final boolean DEFAULT_TTS_LOCAL = false;
    /** 夜航开关（兼容旧配置）：旧版只有自动开/关。 */
    public static final String KEY_HOME_NIGHT_AUTO = "home.night.auto";
    /** 夜航模式：auto（跟随时段）/ day（强制日间）/ night（强制夜间）。 */
    public static final String KEY_HOME_NIGHT_MODE = "home.night.mode";
    public static final String DEFAULT_HOME_NIGHT_MODE = "auto";
    /** 夜航时段，背景与夜间音量共用同一组时间。 */
    public static final String KEY_HOME_NIGHT_START = "home.night.start";
    public static final String KEY_HOME_NIGHT_END = "home.night.end";
    public static final String DEFAULT_HOME_NIGHT_START = "22:00";
    public static final String DEFAULT_HOME_NIGHT_END = "07:00";
    /** 画面唤醒总开关（意图状态，实际转发给 com.local.camwake 执行）。 */
    public static final String KEY_MOTION_WAKE = "motion.wake";

    private Settings() { }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static int getInt(Context c, String key, int def) {
        if (c == null) return def;
        try { return sp(c).getInt(key, def); } catch (Throwable t) { return def; }
    }

    public static boolean getBool(Context c, String key, boolean def) {
        if (c == null) return def;
        try { return sp(c).getBoolean(key, def); } catch (Throwable t) { return def; }
    }

    public static String getString(Context c, String key, String def) {
        if (c == null) return def;
        try {
            String v = sp(c).getString(key, def);
            return v == null ? def : v;
        } catch (Throwable t) { return def; }
    }

    public static void setInt(Context c, String key, int v) {
        if (c == null) return;
        sp(c).edit().putInt(key, v).apply();
        notifyChanged(c);
    }

    public static void setBool(Context c, String key, boolean v) {
        if (c == null) return;
        sp(c).edit().putBoolean(key, v).apply();
        notifyChanged(c);
    }

    public static void setString(Context c, String key, String v) {
        if (c == null) return;
        sp(c).edit().putString(key, v == null ? "" : v).apply();
        notifyChanged(c);
    }

    private static void notifyChanged(Context c) {
        try {
            c.sendBroadcast(new Intent(ACTION_CHANGED).setPackage(c.getPackageName()));
        } catch (Throwable ignored) { }
    }

    /** 配置项清单（控制台展示用）：key → 显示名。 */
    public static Map<String, String> describe() {
        Map<String, String> m = new LinkedHashMap<String, String>();
        m.put(KEY_CARDS, "桌面卡片顺序");
        m.put(KEY_MUSIC_COUNT, "一次点歌几首");
        m.put(KEY_MUSIC_AUTO_QUEUE, "后台自动续歌");
        m.put(KEY_MUSIC_NIGHT_VOL, "夜间自动音量");
        m.put(KEY_MUSIC_NIGHT_VOLUME, "夜间音量档位");
        m.put(KEY_MUSIC_NIGHT_START, "夜间开始时间");
        m.put(KEY_MUSIC_NIGHT_END, "夜间结束时间");
        m.put(KEY_WAKE_WORD, "唤醒词");
        m.put(KEY_HOME_BG_MODE, "主页背景");
        m.put(KEY_HOME_BG_INTENSITY, "背景强度");
        m.put(KEY_VOICE_CONTINUOUS, "连续对话");
        m.put(KEY_VOICE_BARGE_IN, "播报可打断");
        m.put(KEY_VOICE_EVENT_LOG, "记录对话用于偏好学习");
        m.put(KEY_TTS_LOCAL, "端上合成（系统 TTS，关掉回退云端）");
        m.put(KEY_ASR_LOCAL, "端上识别（离线中文模型，关掉回退云端）");
        m.put(KEY_HOME_NIGHT_AUTO, "夜航自动（兼容旧配置，优先用 home.night.mode）");
        m.put(KEY_HOME_NIGHT_MODE, "夜航模式 auto/day/night");
        m.put(KEY_HOME_NIGHT_START, "夜航开始时间");
        m.put(KEY_HOME_NIGHT_END, "夜航结束时间");
        m.put(KEY_MOTION_WAKE, "画面唤醒");
        return m;
    }
}
