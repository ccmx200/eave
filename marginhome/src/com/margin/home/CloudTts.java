package com.margin.home;

import android.content.Context;
import android.media.MediaPlayer;
import android.util.Base64;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 豆包 SeedTTS 2.0：POST /api/v3/tts/unidirectional，NDJSON 返回 base64 音频。
 *
 * 播放策略：**按句切分 + 边合成边播**。
 * 第一句合成完就开始播，后面几句在播放的同时合成，长文本不用等整段写完。
 */
public class CloudTts {

    private static final String TAG = "CloudTts";
    private static final String ENDPOINT = "https://openspeech.bytedance.com/api/v3/tts/unidirectional";
    /** 单句最多多少字（太长会拖慢第一声）。 */
    private static final int SEG_MAX = 60;

    private static MediaPlayer player;
    private static android.media.AudioManager am;
    private static android.media.AudioManager.OnAudioFocusChangeListener focusListener;
    private static boolean focused = false;
    /** 播报代次：stop() 后旧的合成/播放线程不得再出声。 */
    private static volatile int generation = 0;
    /** 合成或播放中（用于等播报真正结束再恢复音乐）。 */
    private static volatile boolean busy = false;

    public static boolean isBusy() {
        return busy;
    }

    public static boolean isSpeaking() {
        try {
            return player != null && player.isPlaying();
        } catch (Exception ignored) {
            return false;
        }
    }

    public static void stop() {
        generation++;
        busy = false;
        try {
            if (player != null) {
                player.stop();
                player.release();
                player = null;
            }
        } catch (Exception ignored) { }
        abandonFocus();
    }

    /** 开始播报：按句切分，第一句就绪即播。 */
    public static void speak(final Context ctx, final String text) {
        final int myGeneration = ++generation;
        busy = true;
        final List<String> segs = split(text);
        if (segs.isEmpty()) {
            busy = false;
            return;
        }
        final File[] files = new File[segs.size()];
        final boolean[] ready = new boolean[segs.size()];
        final boolean[] failed = new boolean[segs.size()];
        final Object lock = new Object();

        // 合成线程：顺序合成每一句，合成好一句通知播放线程
        new Thread(new Runnable() {
            @Override public void run() {
                for (int i = 0; i < segs.size(); i++) {
                    if (myGeneration != generation) return;
                    File f = null;
                    try {
                        f = synthesize(ctx, segs.get(i), i);
                    } catch (Throwable t) {
                        Log.w(TAG, "synth seg " + i + " failed", t);
                    }
                    synchronized (lock) {
                        files[i] = f;
                        ready[i] = true;
                        failed[i] = (f == null);
                        lock.notifyAll();
                    }
                    if (f == null) Log.w(TAG, "seg " + i + " empty");
                }
            }
        }, "tts-synth").start();

        // 播放线程：等第 i 句就绪 → 播完 → 下一句
        new Thread(new Runnable() {
            @Override public void run() {
                boolean spokeAny = false;
                try {
                    for (int i = 0; i < segs.size(); i++) {
                        synchronized (lock) {
                            while (!ready[i] && myGeneration == generation) {
                                lock.wait(200);
                            }
                        }
                        if (myGeneration != generation) return;
                        File f = files[i];
                        if (f == null) continue;      // 这一句失败，跳过
                        if (!spokeAny) requestFocus(ctx);
                        spokeAny = true;
                        playBlocking(ctx, f, myGeneration);
                        if (myGeneration != generation) return;
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "play loop failed", t);
                } finally {
                    if (myGeneration == generation) {
                        busy = false;
                        abandonFocus();
                    }
                }
            }
        }, "tts-play").start();
    }

    /** 按句号/问号/感叹号/分号/换行切分，单句过长再按逗号切。 */
    private static List<String> split(String text) {
        List<String> out = new ArrayList<String>();
        if (text == null) return out;
        String t = text.replace("\r", "\n").trim();
        if (t.isEmpty()) return out;
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            cur.append(c);
            boolean end = (c == '。' || c == '！' || c == '？' || c == '；' || c == '\n'
                    || c == '.' || c == '!' || c == '?');
            if (end || cur.length() >= SEG_MAX) {
                String s = cur.toString().trim();
                if (!s.isEmpty() && !s.equals("。")) out.add(s);
                cur.setLength(0);
            }
        }
        String last = cur.toString().trim();
        if (!last.isEmpty()) out.add(last);
        return out;
    }

    /** 合成一句，写到 seg_N.mp3；失败返回 null。 */
    private static File synthesize(Context ctx, String text, int seq) throws Exception {
        String body = "{\"user\":{\"uid\":\"margin\"},\"req_params\":{"
                + "\"text\":\"" + escape(text) + "\","
                + "\"speaker\":\"" + ApiConfig.ttsVoice(ctx) + "\","
                + "\"audio_params\":{\"format\":\"mp3\",\"sample_rate\":24000}}}";

        HttpURLConnection c = (HttpURLConnection) new URL(ENDPOINT).openConnection();
        c.setRequestMethod("POST");
        c.setConnectTimeout(8000);
        c.setReadTimeout(20000);
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json");
        c.setRequestProperty("X-Api-Key", ApiConfig.doubaoKey(ctx));
        c.setRequestProperty("X-Api-Resource-Id", ApiConfig.ttsResource(ctx));
        c.setRequestProperty("X-Api-Request-Id", UUID.randomUUID().toString());
        OutputStream os = c.getOutputStream();
        os.write(body.getBytes("UTF-8"));
        os.close();

        int code = c.getResponseCode();
        if (code != 200) {
            Log.w(TAG, "http " + code);
            return null;
        }

        File out = new File(ctx.getCacheDir(), "tts_seg_" + seq + ".mp3");
        FileOutputStream fos = new FileOutputStream(out);
        BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"));
        String line;
        int chunks = 0;
        long bytes = 0;
        String firstLine = null;
        while ((line = r.readLine()) != null) {
            if (firstLine == null) firstLine = line;
            line = line.trim();
            if (line.isEmpty()) continue;
            int i = line.indexOf("\"data\":\"");
            if (i < 0) continue;
            int start = i + 8;
            int end = line.indexOf('"', start);
            if (end <= start) continue;
            byte[] audio = Base64.decode(line.substring(start, end), Base64.DEFAULT);
            fos.write(audio);
            chunks++;
            bytes += audio.length;
        }
        fos.close();
        r.close();
        Log.i(TAG, "seg " + seq + " chunks=" + chunks + " bytes=" + bytes);
        if (chunks == 0 && firstLine != null) {
            Log.w(TAG, "tts empty, resp=" + (firstLine.length() > 300
                    ? firstLine.substring(0, 300) : firstLine));
            return null;
        }
        return bytes > 0 ? out : null;
    }

    /** 播一段并阻塞到播完（或被 stop 打断）。 */
    private static void playBlocking(Context ctx, File f, int myGeneration) {
        final Object done = new Object();
        final boolean[] finished = new boolean[1];
        MediaPlayer mp = null;
        try {
            mp = new MediaPlayer();
            mp.setDataSource(f.getAbsolutePath());
            mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override public void onCompletion(MediaPlayer m) {
                    synchronized (done) {
                        finished[0] = true;
                        done.notifyAll();
                    }
                }
            });
            mp.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override public boolean onError(MediaPlayer m, int what, int extra) {
                    synchronized (done) {
                        finished[0] = true;
                        done.notifyAll();
                    }
                    return true;
                }
            });
            player = mp;
            mp.prepare();
            if (myGeneration != generation) return;
            mp.start();
            Log.i(TAG, "playing seg " + f.getName() + " " + mp.getDuration() + "ms");
            synchronized (done) {
                while (!finished[0] && myGeneration == generation) {
                    done.wait(200);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "play seg failed", t);
        } finally {
            try { if (mp != null) mp.release(); } catch (Throwable ignored) { }
            if (player == mp) player = null;
        }
    }

    private static void requestFocus(Context ctx) {
        try {
            am = (android.media.AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (focusListener == null) {
                focusListener = new android.media.AudioManager.OnAudioFocusChangeListener() {
                    @Override public void onAudioFocusChange(int change) { }
                };
            }
            am.requestAudioFocus(focusListener,
                    android.media.AudioManager.STREAM_MUSIC,
                    android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK);
            focused = true;
        } catch (Throwable ignored) { }
    }

    private static void abandonFocus() {
        try {
            if (focused && am != null) am.abandonAudioFocus(focusListener);
        } catch (Exception ignored) { }
        focused = false;
    }

    /** JSON 字符串转义：引号、反斜杠、换行、制表符都要转，否则 body 不是合法 JSON。 */
    private static String escape(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '\\': sb.append("\\\\"); break;
                case '"': sb.append("\\\""); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (ch < 0x20) sb.append(String.format("\\u%04x", (int) ch));
                    else sb.append(ch);
            }
        }
        return sb.toString();
    }
}
