package com.margin.home;

import android.content.Context;
import android.content.res.AssetManager;
import android.util.Log;

import com.k2fsa.sherpa.onnx.EndpointConfig;
import com.k2fsa.sherpa.onnx.EndpointRule;
import com.k2fsa.sherpa.onnx.FeatureConfig;
import com.k2fsa.sherpa.onnx.OnlineModelConfig;
import com.k2fsa.sherpa.onnx.OnlineRecognizer;
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig;
import com.k2fsa.sherpa.onnx.OnlineRecognizerResult;
import com.k2fsa.sherpa.onnx.OnlineStream;
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig;

/**
 * 端上语音识别：sherpa-onnx 流式 Zipformer（中文，int8），完全离线。
 *
 * 模型放在 assets/asr/，随 APK 一起安装：
 *   encoder.int8.onnx / decoder.int8.onnx / joiner.int8.onnx / tokens.txt
 *
 * 与云端 AsrClient 的区别：
 * - 不建连、不上传音频，唤醒词之后的每一句话都不离开设备；
 * - 第一次加载模型约 1~3 秒（22MB），所以 WakeService 启动时就预热；
 * - 录音期间 acceptWaveform 只做特征，录完再一次性 decode，保证录音循环不被拖慢。
 *
 * 失败语义与 AsrClient 对齐：返回 "ERR:local:xxx" 表示本地引擎不可用/解码失败，
 * 返回 null 表示确实没有人声。是否回退云端由 voice.asr.local 开关决定，默认关闭回退。
 */
public final class LocalAsr {

    private static final String TAG = "LocalAsr";
    private static final String DIR = "asr/";
    private static final String ENCODER = DIR + "encoder.int8.onnx";
    private static final String DECODER = DIR + "decoder.int8.onnx";
    private static final String JOINER = DIR + "joiner.int8.onnx";
    private static final String TOKENS = DIR + "tokens.txt";
    private static final int SAMPLE_RATE = 16000;

    private static final Object INIT_LOCK = new Object();
    private static volatile OnlineRecognizer recognizer;
    private static volatile boolean loading;
    private static volatile String lastError = "";
    /** 加载失败后允许 60 秒后重试，避免一次内存抖动就把语音永久判死。 */
    private static volatile long failedAt = 0L;

    private LocalAsr() { }

    /** 开关：默认整条识别链路走本地，只有显式关闭才用云端。 */
    public static boolean enabled(Context ctx) {
        return Settings.getBool(ctx, Settings.KEY_ASR_LOCAL, Settings.DEFAULT_ASR_LOCAL);
    }

    public static boolean available() {
        return recognizer != null;
    }

    /** 设置页/日志用的状态文案。 */
    public static String stateText() {
        if (recognizer != null) return "本地模型已就绪";
        if (loading) return "本地模型加载中";
        if (System.currentTimeMillis() - failedAt < 60000L) return "本地模型加载失败：" + lastError;
        return "本地模型未加载";
    }

    /** 四个文件缺一不可；缺了就别在录音中途才发现。 */
    public static boolean modelPresent(Context ctx) {
        if (ctx == null) return false;
        AssetManager am = ctx.getAssets();
        String[] files = {ENCODER, DECODER, JOINER, TOKENS};
        for (int i = 0; i < files.length; i++) {
            java.io.InputStream in = null;
            try {
                in = am.open(files[i]);
                if (in.read() < 0) return false;
            } catch (Throwable t) {
                return false;
            } finally {
                try { if (in != null) in.close(); } catch (Throwable ignored) { }
            }
        }
        return true;
    }

    /** 预热：服务启动/首页 onCreate 时调用，别让第一次唤醒等模型加载。 */
    public static void warmup(final Context ctx) {
        if (ctx == null || !enabled(ctx)) return;
        if (recognizer != null || loading) return;
        if (System.currentTimeMillis() - failedAt < 60000L) return;
        final Context app = ctx.getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    ensure(app);
                } catch (Throwable t) {
                    Log.w(TAG, "warmup failed: " + t);
                }
            }
        }, "local-asr-load").start();
    }

    /**
     * 切回云端识别时释放模型（约 25MB 常驻），别让它白占内存。
     * 下次切回本地由 warmup/ensure 自动重载。
     */
    public static void releaseIfDisabled(Context ctx) {
        if (ctx != null && enabled(ctx)) return;
        synchronized (INIT_LOCK) {
            OnlineRecognizer r = recognizer;
            recognizer = null;
            if (r == null) return;
            try { r.release(); } catch (Throwable ignored) { }
            Log.i(TAG, "local asr released (switched to cloud)");
        }
    }

    private static OnlineRecognizer ensure(Context ctx) throws Exception {
        OnlineRecognizer r = recognizer;
        if (r != null) return r;
        synchronized (INIT_LOCK) {
            if (recognizer != null) return recognizer;
            if (System.currentTimeMillis() - failedAt < 60000L) {
                throw new IllegalStateException(lastError);
            }
            loading = true;
            long t0 = System.currentTimeMillis();
            try {
                if (!modelPresent(ctx)) {
                    throw new IllegalStateException("assets/asr 模型缺失");
                }
                FeatureConfig feat = new FeatureConfig(SAMPLE_RATE, 80, 0.0f);
                OnlineTransducerModelConfig transducer =
                        new OnlineTransducerModelConfig(ENCODER, DECODER, JOINER);
                OnlineModelConfig model = new OnlineModelConfig();
                model.setTransducer(transducer);
                model.setTokens(TOKENS);
                // 识别用 2 线程：KWS 已经占 1 线程，这里再高会和小屏抢 CPU。
                model.setNumThreads(2);
                // 刻意不写 modelType：这个 14M 模型的 encoder 元数据是 `zipformer`
                // （不是 zipformer2），留空让它按元数据自动选实现，写死反而会走错分支。
                model.setDebug(false);

                EndpointRule rule1 = new EndpointRule(false, 2.4f, 0f);
                EndpointRule rule2 = new EndpointRule(true, 1.2f, 0f);
                EndpointRule rule3 = new EndpointRule(false, 0f, 20f);
                EndpointConfig endpoint = new EndpointConfig(rule1, rule2, rule3);

                OnlineRecognizerConfig cfg = new OnlineRecognizerConfig();
                cfg.setFeatConfig(feat);
                cfg.setModelConfig(model);
                cfg.setEndpointConfig(endpoint);
                // 句尾由 Assistant 自己的 VAD（静音 700ms）判定，识别器不再设端点：
                // 两边都判会互相截断，重开流那一下还可能把前半句丢掉。
                cfg.setEnableEndpoint(false);
                cfg.setDecodingMethod("greedy_search");
                cfg.setMaxActivePaths(4);

                recognizer = new OnlineRecognizer(ctx.getAssets(), cfg);
                lastError = "";
                failedAt = 0L;
                Log.i(TAG, "local asr ready in " + (System.currentTimeMillis() - t0) + "ms");
                return recognizer;
            } catch (Throwable t) {
                recognizer = null;
                lastError = t.getClass().getSimpleName() + ": " + t.getMessage();
                failedAt = System.currentTimeMillis();
                Log.e(TAG, "local asr load failed", t);
                throw t instanceof Exception ? (Exception) t : new Exception(t);
            } finally {
                loading = false;
            }
        }
    }

    /** 一句话的识别会话：录音线程 feed，录完 finish。 */
    public static final class Session {
        private final OnlineRecognizer rec;
        private final OnlineStream stream;
        private final String error;
        private float[] floats = new float[4096];
        private boolean closed;

        private Session(OnlineRecognizer rec, OnlineStream stream, String error) {
            this.rec = rec;
            this.stream = stream;
            this.error = error;
        }

        public static Session begin(Context ctx) {
            try {
                OnlineRecognizer r = ensure(ctx);
                return new Session(r, r.createStream(""), "");
            } catch (Throwable t) {
                Log.w(TAG, "session begin failed: " + t);
                return new Session(null, null, String.valueOf(t.getMessage()));
            }
        }

        /** 录音循环里每帧调用；只做特征，不 decode，避免拖慢 200ms 的录音节奏。 */
        public void feed(short[] pcm, int len) {
            if (closed || stream == null || len <= 0) return;
            if (floats.length < len) floats = new float[len];
            for (int i = 0; i < len; i++) floats[i] = pcm[i] / 32768.0f;
            try {
                stream.acceptWaveform(floats, SAMPLE_RATE);
            } catch (Throwable t) {
                Log.w(TAG, "acceptWaveform failed", t);
            }
        }

        /** 结束并取文本；null=没人声，ERR:local:*=本地引擎失败。 */
        public String finish(long timeoutMs) {
            if (stream == null) {
                return "ERR:local:" + (error == null || error.isEmpty() ? "unavailable" : error);
            }
            long deadline = System.currentTimeMillis() + Math.max(1000L, timeoutMs);
            try {
                // 录音期间没 decode，这里先把已缓存的特征全部跑完，再补结束帧。
                while (rec.isReady(stream)) {
                    if (System.currentTimeMillis() > deadline) {
                        Log.w(TAG, "decode timed out before inputFinished");
                        return "ERR:local:timeout";
                    }
                    rec.decode(stream);
                }
                stream.inputFinished();
                while (rec.isReady(stream)) {
                    if (System.currentTimeMillis() > deadline) {
                        Log.w(TAG, "decode timed out after inputFinished");
                        break;
                    }
                    rec.decode(stream);
                }
                OnlineRecognizerResult r = rec.getResult(stream);
                String text = r == null ? null : r.getText();
                if (text == null) return null;
                text = clean(text);
                Log.i(TAG, "asr local chars=" + text.length());
                return text;
            } catch (Throwable t) {
                Log.w(TAG, "local decode failed", t);
                return "ERR:local:" + t.getClass().getSimpleName();
            } finally {
                close();
            }
        }

        public void abort() {
            close();
        }

        private void close() {
            if (closed) return;
            closed = true;
            try { if (stream != null) stream.release(); } catch (Throwable ignored) { }
        }
    }

    /** 去掉 token 之间可能出现的空格和首尾标点噪声。 */
    private static String clean(String text) {
        String t = text.trim().replaceAll("\\s+", " ");
        // 中文模型偶尔会在汉字间插空格；英文单词间的空格要保留。
        t = t.replaceAll("(?<=[\\u4e00-\\u9fa5]) (?=[\\u4e00-\\u9fa5])", "");
        t = t.replaceAll("^[，。、！？；：\\s]+", "").replaceAll("[，。、；：\\s]+$", "");
        return t.trim();
    }
}
