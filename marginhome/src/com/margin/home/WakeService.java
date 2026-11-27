package com.margin.home;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.IBinder;
import android.util.Log;

import com.k2fsa.sherpa.onnx.FeatureConfig;
import com.k2fsa.sherpa.onnx.KeywordSpotter;
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig;
import com.k2fsa.sherpa.onnx.KeywordSpotterResult;
import com.k2fsa.sherpa.onnx.OnlineModelConfig;
import com.k2fsa.sherpa.onnx.OnlineStream;
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig;

/**
 * 本地唤醒常驻服务：AudioRecord 16k 单声道 → sherpa-onnx KWS（3.3M 中文模型）。
 * 命中「小布小布」后发广播 + 提示音，后续由助手界面接管录音。
 */
public class WakeService extends Service {

    public static final String TAG = "WakeService";
    public static final String ACTION_WAKE = "com.margin.home.WAKE";

    private static final int SAMPLE_RATE = 16000;
    private static volatile boolean running = false;
    /** 助手录音期间挂起 KWS，避免抢占麦克风。 */
    public static volatile boolean suspended = false;

    private AudioRecord record;
    private Thread thread;
    private ToneGenerator tone;

    public static boolean isRunning() { return running; }

    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Runnable sleepRunnable = new Runnable() {
        @Override public void run() {
            try {
                getContentResolver().query(android.net.Uri.parse(
                        "content://com.md3music.md3music.tv.skill/control?action=pause"),
                        null, null, null, null);
            } catch (Throwable ignored) { }
            Log.i(TAG, "sleep timer fired, paused music");
        }
    };

    private final android.content.BroadcastReceiver testReceiver = new android.content.BroadcastReceiver() {
        @Override public void onReceive(android.content.Context c, android.content.Intent i) {
            if (i == null) return;
            String action = i.getAction();
            if ("com.margin.home.TEST_FLOAT".equals(action)) {
                // 模拟唤醒：走悬浮窗路径（用于在其他 App 上验证）
                if (FloatingAssistant.show(getApplicationContext())) {
                    Assistant.start(getApplicationContext());
                }
            } else if ("com.margin.home.TEST_WAKE".equals(action)) {
                onWake("test");
            } else if ("com.margin.home.SLEEP_TIMER".equals(action)) {
                final int minutes = Math.max(1, i.getIntExtra("minutes", 30));
                handler.removeCallbacks(sleepRunnable);
                handler.postDelayed(sleepRunnable, minutes * 60_000L);
                Log.i(TAG, "sleep timer in " + minutes + " min");
            }
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        startForeground(1001, buildNotification());
        try {
            android.content.IntentFilter f = new android.content.IntentFilter();
            f.addAction("com.margin.home.SLEEP_TIMER");
            f.addAction("com.margin.home.TEST_FLOAT");
            f.addAction("com.margin.home.TEST_WAKE");
            registerReceiver(testReceiver, f);
        } catch (Throwable ignored) { }
        tone = new ToneGenerator(android.media.AudioManager.STREAM_MUSIC, 60);
        start();
        startPrefsMaintenance();
    }

    /** 偏好蒸馏维护线程：启动 60s 后查一次，之后每 30 分钟查一次。 */
    private void startPrefsMaintenance() {
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                try { Thread.sleep(60000); } catch (InterruptedException ignored) { return; }
                while (true) {
                    try {
                        boolean ok = Prefs.distillIfDue(getApplicationContext(), Assistant.DEEPSEEK_KEY);
                        if (ok) Log.i(TAG, "prefs distilled");
                    } catch (Throwable t2) {
                        Log.w(TAG, "prefs maintenance failed", t2);
                    }
                    try { Thread.sleep(30L * 60 * 1000); } catch (InterruptedException ignored) { return; }
                }
            }
        }, "prefs-maintenance");
        t.setDaemon(true);
        t.start();
    }

    private Notification buildNotification() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            NotificationChannel ch = new NotificationChannel("wake", "语音唤醒",
                    NotificationManager.IMPORTANCE_MIN);
            nm.createNotificationChannel(ch);
            return new Notification.Builder(this, "wake")
                    .setContentTitle("桌面软件 · 语音唤醒")
                    .setContentText("正在监听「小布小布」")
                    .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                    .build();
        }
        return new Notification.Builder(this)
                .setContentTitle("桌面软件 · 语音唤醒")
                .setContentText("正在监听「小布小布」")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .build();
    }

    /** 当前唤醒词预设对应的 asset 文件；只换文件，不改小布调用接口。 */
    private String keywordAsset() {
        String w = Settings.getString(this, Settings.KEY_WAKE_WORD, Settings.DEFAULT_WAKE_WORD);
        if ("xiaobu".equals(w)) return "kws/keywords_xiaobu.txt";
        if ("nihao".equals(w)) return "kws/keywords_nihao.txt";
        if ("xiaodu".equals(w)) return "kws/keywords_xiaodu.txt";
        if ("hei".equals(w)) return "kws/keywords_hei.txt";
        // 默认：小布 + 小布小布
        return "kws/keywords_xiaobu2.txt";
    }

    /** 设置页改唤醒词后，重启一次 KWS 线程让新关键词立即生效。 */
    private void reloadKws() {
        final Thread old = thread;
        try {
            running = false;
            if (record != null) {
                try { record.stop(); } catch (Throwable ignored) { }
                try { record.release(); } catch (Throwable ignored) { }
            }
            record = null;
        } catch (Throwable ignored) { }
        new Thread(new Runnable() {
            @Override public void run() {
                try { if (old != null) old.join(1800); } catch (Throwable ignored) { }
                handler.post(new Runnable() {
                    @Override public void run() { start(); }
                });
            }
        }, "kws-reload").start();
    }

    private void start() {
        if (running) return;
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "RECORD_AUDIO not granted");
            stopSelf();
            return;
        }
        running = true;
        thread = new Thread(new Runnable() {
            @Override public void run() {
                loop();
            }
        }, "wake-kws");
        thread.start();
    }

    private boolean assetExists(String name) {
        try {
            getAssets().open(name).close();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private void loop() {
        KeywordSpotter kws = null;
        AudioRecord rec = null;
        try {
            FeatureConfig feat = new FeatureConfig(SAMPLE_RATE, 80, 0.0f);
            // 优先用 int8 量化模型（体积约为 fp32 的 1/3，CPU 也更快）；没有就退回 fp32
            boolean int8 = assetExists("kws/encoder.int8.onnx")
                    && assetExists("kws/decoder.int8.onnx")
                    && assetExists("kws/joiner.int8.onnx");
            OnlineTransducerModelConfig transducer = int8
                    ? new OnlineTransducerModelConfig(
                            "kws/encoder.int8.onnx", "kws/decoder.int8.onnx", "kws/joiner.int8.onnx")
                    : new OnlineTransducerModelConfig(
                            "kws/encoder.onnx", "kws/decoder.onnx", "kws/joiner.onnx");
            Log.i(TAG, "kws model: " + (int8 ? "int8" : "fp32"));
            OnlineModelConfig model = new OnlineModelConfig();
            model.setTransducer(transducer);
            model.setTokens("kws/tokens.txt");
            // 用户要求语音/KWS 只保留单线程，优先降 CPU 和发热
            int threads = 1;
            model.setNumThreads(threads);
            model.setModelType("zipformer2");
            model.setDebug(false);
            Log.i(TAG, "kws threads=" + threads + ", keywords=" + keywordAsset());

            KeywordSpotterConfig config = new KeywordSpotterConfig();
            config.setFeatConfig(feat);
            config.setModelConfig(model);
            config.setKeywordsFile(keywordAsset());
            config.setKeywordsScore(1.15f);
            config.setKeywordsThreshold(0.20f);
            config.setMaxActivePaths(6);
            config.setNumTrailingBlanks(1);

            kws = new KeywordSpotter(getAssets(), config);
            OnlineStream stream = kws.createStream("");

            int minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            int bufSize = Math.max(minBuf * 2, SAMPLE_RATE * 2);
            rec = new AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize);
            record = rec;
            rec.startRecording();
            Log.i(TAG, "KWS started, buf=" + bufSize);

            int dbgCount = 0;
            short[] shorts = new short[3200];
            float[] samples = new float[3200];
            int silentChunks = 0;
            boolean streamQuiet = false;
            // 房间噪声底：跟随环境慢慢走，门限 = 底噪 × 1.8
            double noiseFloor = 300;
            while (running) {
                if (suspended) {
                    // 彻底释放麦克风，让助手独占录音
                    try {
                        if (rec != null) { rec.stop(); rec.release(); rec = null; }
                    } catch (Exception ignored) { }
                    while (suspended && running) {
                        try { Thread.sleep(60); } catch (InterruptedException ignored) { }
                    }
                    try {
                        rec = new AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE,
                                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize);
                        rec.startRecording();
                    } catch (Exception ignored) { }
                    if (rec == null) {
                        try { Thread.sleep(300); } catch (InterruptedException ignored) { }
                    }
                    continue;
                }
                if (rec == null) {
                    try { Thread.sleep(300); } catch (InterruptedException ignored) { }
                    continue;
                }
                int n = rec.read(shorts, 0, shorts.length);
                if (n <= 0) continue;
                int peak = 0;
                double energy = 0;
                for (int i = 0; i < n; i++) {
                    int a = Math.abs(shorts[i]);
                    if (a > peak) peak = a;
                    energy += (double) shorts[i] * shorts[i];
                    samples[i] = shorts[i] / 32768.0f;
                }
                // 用 RMS 而不是峰值判静音：房间里的偶发咔哒声峰值很高但能量很小，
                // 按峰值会被打得永远进不了静音门控，等于白跑模型。
                double rms = Math.sqrt(energy / Math.max(1, n));
                // 麦克风电平日志只每 30 秒留一条，别让 1s 一条的 logcat 白耗 CPU
                if ((++dbgCount % 150) == 0) Log.i(TAG, "mic peak=" + peak);
                // 静音门控：环境安静时不跑模型（唤醒词不可能出现在纯静音里）。
                // 24 小时常开的话，这一段能省掉大半个核的持续占用。
                noiseFloor = noiseFloor * 0.95 + rms * 0.05;      // 约 2 秒跟一趟
                if (noiseFloor < 200) noiseFloor = 200;
                if (noiseFloor > 9000) noiseFloor = 9000;
                boolean quiet = rms < Math.max(240, noiseFloor * 1.45);
                if (quiet) {
                    silentChunks++;
                    if (silentChunks >= 5) {            // 5 × 200ms ≈ 1s
                        if (!streamQuiet) {
                            streamQuiet = true;
                            try { kws.reset(stream); } catch (Throwable ignored) { }
                        }
                        continue;
                    }
                } else {
                    if (streamQuiet) {
                        streamQuiet = false;
                        try { kws.reset(stream); } catch (Throwable ignored) { }
                    }
                    silentChunks = 0;
                }
                stream.acceptWaveform(java.util.Arrays.copyOf(samples, n), SAMPLE_RATE);
                while (kws.isReady(stream)) {
                    kws.decode(stream);
                    KeywordSpotterResult r = kws.getResult(stream);
                    String keyword = r == null ? null : r.getKeyword();
                    if (keyword != null && !keyword.isEmpty()) {
                        // 助手正在思考/播报时，绝不能再被自己的声音或用户插话唤醒
                        if (Assistant.isBusy() || CloudTts.isBusy() || CloudTts.isSpeaking()) {
                            Log.i(TAG, "ignore wake while assistant busy");
                            kws.reset(stream);
                            continue;
                        }
                        Log.i(TAG, "WAKE keyword=" + keyword);
                        onWake(keyword);
                        kws.reset(stream);
                    }
                }
            }
        } catch (Throwable t) {
            Log.e(TAG, "KWS loop error", t);
        } finally {
            running = false;
            try { if (rec != null) { rec.stop(); rec.release(); } } catch (Exception ignored) { }
            try { if (kws != null) kws.release(); } catch (Exception ignored) { }
            record = null;
            Log.i(TAG, "KWS stopped");
        }
    }

    private void onWake(String keyword) {
        // 助手播报/思考期间不允许再开一轮，避免“说话时被自己唤醒”
        if (Assistant.isBusy() || CloudTts.isBusy() || CloudTts.isSpeaking()) {
            Log.i(TAG, "onWake ignored while assistant busy");
            return;
        }
        try { tone.startTone(ToneGenerator.TONE_PROP_BEEP, 120); } catch (Exception ignored) { }
        // 首页在前台：用内置面板；在别的 App 上：弹悬浮窗，不抢前台
        if (!MainActivity.isForeground) {
            try {
                if (FloatingAssistant.show(getApplicationContext())) {
                    Assistant.start(getApplicationContext());
                    return;
                }
            } catch (Throwable ignored) { }
        }
        Intent i = new Intent(ACTION_WAKE);
        i.setPackage(getPackageName());
        i.putExtra("keyword", keyword);
        sendBroadcast(i);
        Intent open = new Intent(this, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        open.putExtra("wake", true);
        startActivity(open);
    }

    @Override public void onDestroy() {
        running = false;
        try { unregisterReceiver(testReceiver); } catch (Throwable ignored) { }
        if (record != null) {
            try { record.stop(); } catch (Exception ignored) { }
        }
        try { if (tone != null) tone.release(); } catch (Exception ignored) { }
        super.onDestroy();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "com.margin.home.RELOAD_KWS".equals(intent.getAction())) {
            reloadKws();
            return START_STICKY;
        }
        if (intent != null && "com.margin.home.TEST_WAKE".equals(intent.getAction())) {
            // 调试用：和真实唤醒同一套（前台用面板、后台弹悬浮窗）
            onWake("test");
        }
        if (intent != null && "com.margin.home.TEST_DISTILL".equals(intent.getAction())) {
            // 调试用：立即跑一次偏好蒸馏
            new Thread(new Runnable() {
                @Override public void run() {
                    boolean ok = Prefs.distill(getApplicationContext(), Assistant.DEEPSEEK_KEY);
                    Log.i(TAG, "TEST_DISTILL ok=" + ok);
                }
            }, "test-distill").start();
        }
        if (intent != null && "com.margin.home.TEST_CHAT".equals(intent.getAction())) {
            Assistant.testChat(getApplicationContext(), intent.getStringExtra("text"));
        }
        if (intent != null && "com.margin.home.TEST_ASR".equals(intent.getAction())) {
            final String path = intent.getStringExtra("path");
            new Thread(new Runnable() {
                @Override public void run() {
                    try {
                        java.io.DataInputStream in = new java.io.DataInputStream(
                                new java.io.BufferedInputStream(new java.io.FileInputStream(path)));
                        byte[] hdr = new byte[44];
                        in.readFully(hdr);
                        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                        byte[] b = new byte[2];
                        while (in.read(b) == 2) {
                            bos.write(b[0]); bos.write(b[1]);
                        }
                        in.close();
                        byte[] raw = bos.toByteArray();
                        short[] pcm = new short[raw.length / 2];
                        for (int i = 0; i < pcm.length; i++) {
                            pcm[i] = (short) ((raw[i * 2] & 0xff) | (raw[i * 2 + 1] << 8));
                        }
                        Log.i(TAG, "TEST_ASR samples=" + pcm.length);
                        String text = AsrClient.transcribe(pcm, pcm.length, 15000);
                        Log.i(TAG, "TEST_ASR result=" + text);
                    } catch (Exception e) {
                        Log.e(TAG, "TEST_ASR failed", e);
                    }
                }
            }, "test-asr").start();
        }
        if (intent != null && "com.margin.home.TEST_FILE".equals(intent.getAction())) {
            final String path = intent.getStringExtra("path");
            new Thread(new Runnable() {
                @Override public void run() { decodeWav(path); }
            }, "kws-test").start();
        }
        // 循环可能因异常退出（running=false）而服务还活着：START_STICKY 再进来时重新拉起
        if (!running) start();
        return START_STICKY;
    }

    /** 调试：把 16k 单声道 16bit wav 直接喂给 KWS，验证关键词配置。 */
    private void decodeWav(String path) {
        KeywordSpotter kws = null;
        try {
            FeatureConfig feat = new FeatureConfig(SAMPLE_RATE, 80, 0.0f);
            OnlineTransducerModelConfig transducer = new OnlineTransducerModelConfig(
                    "kws/encoder.onnx", "kws/decoder.onnx", "kws/joiner.onnx");
            OnlineModelConfig model = new OnlineModelConfig();
            model.setTransducer(transducer);
            model.setTokens("kws/tokens.txt");
            model.setNumThreads(1);
            model.setModelType("zipformer2");
            KeywordSpotterConfig config = new KeywordSpotterConfig();
            config.setFeatConfig(feat);
            config.setModelConfig(model);
            config.setKeywordsFile(keywordAsset());
            config.setKeywordsScore(1.15f);
            config.setKeywordsThreshold(0.20f);
            config.setMaxActivePaths(6);
            config.setNumTrailingBlanks(1);
            kws = new KeywordSpotter(getAssets(), config);
            OnlineStream stream = kws.createStream("");

            java.io.DataInputStream in = new java.io.DataInputStream(
                    new java.io.BufferedInputStream(new java.io.FileInputStream(path)));
            byte[] hdr = new byte[44];
            in.readFully(hdr);
            int dbgCount = 0;
            short[] shorts = new short[3200];
            int decoded = 0;
            while (true) {
                int n = 0;
                for (; n < shorts.length; n++) {
                    int lo = in.read();
                    int hi = in.read();
                    if (hi < 0) break;
                    shorts[n] = (short) ((hi << 8) | (lo & 0xff));
                }
                if (n <= 0) break;
                float[] chunk = new float[n];
                for (int i = 0; i < n; i++) chunk[i] = shorts[i] / 32768.0f;
                stream.acceptWaveform(chunk, SAMPLE_RATE);
                while (kws.isReady(stream)) {
                    kws.decode(stream);
                    KeywordSpotterResult r = kws.getResult(stream);
                    String kw = r == null ? null : r.getKeyword();
                    if (kw != null && !kw.isEmpty()) {
                        Log.i(TAG, "TEST FILE WAKE keyword=" + kw + " at " + decoded + " samples");
                        kws.reset(stream);
                    }
                }
                decoded += n;
                if (n < shorts.length) break;
            }
            stream.inputFinished();
            while (kws.isReady(stream)) {
                kws.decode(stream);
                KeywordSpotterResult r = kws.getResult(stream);
                String kw = r == null ? null : r.getKeyword();
                if (kw != null && !kw.isEmpty()) {
                    Log.i(TAG, "TEST FILE WAKE (tail) keyword=" + kw);
                }
            }
            Log.i(TAG, "TEST FILE done, samples=" + decoded);
            in.close();
        } catch (Throwable t) {
            Log.e(TAG, "TEST FILE error", t);
        } finally {
            try { if (kws != null) kws.release(); } catch (Exception ignored) { }
        }
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
