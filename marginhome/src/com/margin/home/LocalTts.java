package com.margin.home;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.Log;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 端上合成：用系统 TTS 引擎播报，合成完全在设备上完成。
 *
 * 相比云端豆包 TTS，省掉「建连 + 请求 + 服务端合成 + 下载音频」这一段
 * （通常 300~900ms），并且断网、限流、额度用完时仍然能说话。
 *
 * 音色由系统引擎决定，和豆包的「小布」音色不一样，所以留了
 * voice.tts.local 开关：关掉就整体回退到云端合成。
 *
 * 对外不抛出任何异常：初始化失败、中文语音包缺失都只会让 speak() 返回 false，
 * 调用方（CloudTts）自动回退云端，不影响主链路。
 */
public final class LocalTts {

    private static final String TAG = "LocalTts";

    private static final Object lock = new Object();
    private static TextToSpeech engine;
    private static Context appCtx;
    private static volatile boolean ready;      // 初始化完成且中文可用
    private static volatile boolean unusable;   // 初始化失败/缺中文数据，不再重试
    private static volatile boolean warming;
    /** 已入队但还没播完的句子数。 */
    private static final AtomicInteger pending = new AtomicInteger();
    /** 空闲计时：用于发现「回调丢了」的卡死状态。 */
    private static volatile long idleSince = 0L;
    /** stop() 递增：旧 utterance 的回调不再影响新状态。 */
    private static volatile int gen;
    private static int seq;

    private LocalTts() { }

    /** 开关打开时才算可用（还没初始化成功的也算可用，会走 warmup）。 */
    public static boolean enabled(Context ctx) {
        if (ctx == null) return false;
        Context c = ctx.getApplicationContext();
        if (c != null) appCtx = c;
        if (unusable) return false;
        return Settings.getBool(ctx, Settings.KEY_TTS_LOCAL, Settings.DEFAULT_TTS_LOCAL);
    }

    /** 已经能直接播报。 */
    public static boolean available() {
        return ready && !unusable;
    }

    /** 初始化已经确认失败（无引擎、无中文语音包），不会再重试。 */
    public static boolean unusable() {
        return unusable;
    }

    /**
     * 本机有没有可用的系统 TTS 引擎。
     *
     * 小度这类定制音箱常常一个都没有（`settings get secure tts_default_synth`
     * 返回 null），此时端上合成无论怎么重试都不会出声，配置页要直接说清楚，
     * 而不是让用户选了「端上合成」才发现是静音。
     * 查询失败时按「有」处理，宁可少报一个也不误报。
     */
    public static boolean enginePresent(Context ctx) {
        if (ctx == null) return true;
        try {
            java.util.List<android.content.pm.ResolveInfo> list = ctx.getPackageManager()
                    .queryIntentServices(
                            new android.content.Intent("android.intent.action.TTS_SERVICE"), 0);
            if (list == null) return true;
            return !list.isEmpty();
        } catch (Throwable t) {
            return true;
        }
    }

    public static boolean isSpeaking() {
        try {
            TextToSpeech e = engine;
            return e != null && e.isSpeaking();
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean isBusy() {
        int p = pending.get();
        boolean speaking = isSpeaking();
        if (p <= 0) {
            idleSince = 0L;
            return speaking;
        }
        if (speaking) {
            idleSince = 0L;
            return true;
        }
        // 句间停顿也算忙；但既没在播、又迟迟没有回调，说明 onDone 丢了，
        // 不能让 say() 一直等到 5 分钟上限，5 秒后直接放行。
        long now = System.currentTimeMillis();
        if (idleSince == 0L) {
            idleSince = now;
            return true;
        }
        if (now - idleSince > 5000L) {
            Log.w(TAG, "progress callback lost, reset pending");
            pending.set(0);
            idleSince = 0L;
            return false;
        }
        return true;
    }

    /**
     * 预热：首次唤醒前就完成引擎初始化，避免第一句白等 200~500ms。
     * 可重复调用。
     */
    public static void warmup(final Context ctx) {
        warmupInternal(ctx, false);
    }

    /** 忽略 voice.tts.local 开关的预热：只用于云端合成失败时的兜底。 */
    static void forceWarmup(final Context ctx) {
        warmupInternal(ctx, true);
    }

    private static void warmupInternal(final Context ctx, final boolean force) {
        if (ctx == null) return;
        final Context app = ctx.getApplicationContext() != null
                ? ctx.getApplicationContext() : ctx;
        appCtx = app;
        if (ready || unusable || warming) return;
        if (!force && !Settings.getBool(app, Settings.KEY_TTS_LOCAL,
                Settings.DEFAULT_TTS_LOCAL)) return;
        synchronized (lock) {
            if (ready || unusable || warming) return;
            warming = true;
        }
        // TextToSpeech 的回调投递到构造时的 Looper，统一放主线程创建
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override public void run() {
                try {
                    TextToSpeech e = new TextToSpeech(app, new TextToSpeech.OnInitListener() {
                        @Override public void onInit(int status) {
                            onEngineInit(status);
                        }
                    });
                    engine = e;
                } catch (Throwable t) {
                    Log.w(TAG, "engine create failed: " + t.getClass().getSimpleName());
                    unusable = true;
                    warming = false;
                }
            }
        });
    }

    private static void onEngineInit(int status) {
        warming = false;
        if (status != TextToSpeech.SUCCESS) {
            Log.w(TAG, "init failed status=" + status);
            unusable = true;
            shutdown();
            return;
        }
        try {
            int r = engine.setLanguage(Locale.SIMPLIFIED_CHINESE);
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                // 没装中文语音包：不报错，直接让调用方回退云端
                Log.w(TAG, "chinese not supported r=" + r + ", fallback to cloud");
                unusable = true;
                shutdown();
                return;
            }
            engine.setSpeechRate(1.0f);
            engine.setPitch(1.0f);
            engine.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) { }
                @Override public void onDone(String id) { finished(id); }
                @Override public void onError(String id) { finished(id); }
                @Override public void onStop(String id, boolean interrupted) { finished(id); }
            });
            ready = true;
            Log.i(TAG, "engine ready");
        } catch (Throwable t) {
            Log.w(TAG, "init configure failed", t);
            unusable = true;
            shutdown();
        }
    }

    private static void finished(String id) {
        // stop() 之后旧句子的回调不应该再改状态，但计数减到 0 也无害，这里统一兜底
        if (pending.get() > 0) pending.decrementAndGet();
    }

    /**
     * 把一句话排进播报队列（不阻塞）。
     * 返回 false 表示这次没有接管，调用方应当回退云端合成。
     */
    public static boolean speak(Context ctx, String text) {
        if (!enabled(ctx)) return false;
        if (!ready) {
            // 还没就绪：这一次先回退云端，同时把引擎热起来
            warmup(ctx);
            return false;
        }
        return enqueue(text);
    }

    /**
     * 云端合成整段失败时的兜底：忽略开关，强制用系统 TTS 念出来。
     *
     * 默认配置下 voice.tts.local 是关的，引擎可能从未初始化过；这里先拉起来，
     * 再最多等 waitMs 让它就绪（调用方是后台线程，等一会儿不影响其它事）。
     * 缺中文语音包等不可用情况直接返回 false，保持静默。
     */
    static boolean forceSpeak(Context ctx, String text, long waitMs) {
        if (text == null || text.trim().isEmpty()) return false;
        if (unusable) return false;
        Context app = ctx == null ? appCtx
                : (ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx);
        if (app == null) return false;
        appCtx = app;
        if (!ready) {
            forceWarmup(app);
            long t0 = System.currentTimeMillis();
            long end = t0 + Math.max(0L, waitMs);
            while (!ready && !unusable && System.currentTimeMillis() < end) {
                try {
                    Thread.sleep(50L);
                } catch (InterruptedException ie) {
                    return false;
                }
            }
            if (!ready) {
                // 注意：确认不可用时循环会立刻退出，这里的耗时通常远小于 waitMs，
                // 日志要打真实耗时，否则会被误读成「每次都白等 1.5 秒」。
                Log.w(TAG, "forceSpeak: engine unavailable"
                        + (unusable ? " (no engine / no zh data)" : "")
                        + " after " + (System.currentTimeMillis() - t0) + "ms");
                return false;
            }
        }
        return enqueue(text);
    }

    private static boolean enqueue(String text) {
        int myGen = gen;
        int id;
        synchronized (lock) { id = ++seq; }
        pending.incrementAndGet();
        int r;
        try {
            Bundle params = new Bundle();
            r = engine.speak(text, TextToSpeech.QUEUE_ADD, params, "lt-" + myGen + "-" + id);
        } catch (Throwable t) {
            Log.w(TAG, "speak failed", t);
            r = TextToSpeech.ERROR;
        }
        if (r != TextToSpeech.SUCCESS) {
            if (pending.get() > 0) pending.decrementAndGet();
            Log.w(TAG, "speak rejected r=" + r + ", fallback to cloud");
            return false;
        }
        return true;
    }

    /** 中止当前播报（面板关闭、插话打断、新一轮开始）。 */
    public static void stop() {
        gen++;
        pending.set(0);
        try {
            TextToSpeech e = engine;
            if (e != null) e.stop();
        } catch (Throwable ignored) { }
    }

    public static void shutdown() {
        try {
            TextToSpeech e = engine;
            engine = null;
            ready = false;
            if (e != null) e.shutdown();
        } catch (Throwable ignored) { }
    }
}
