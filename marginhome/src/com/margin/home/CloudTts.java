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
    /** 被来电/导航等短暂抢走焦点时暂停，焦点回来后继续。 */
    private static volatile boolean pausedByFocus = false;

    public static boolean isBusy() {
        return busy || LocalTts.isBusy();
    }

    public static boolean isSpeaking() {
        try {
            return LocalTts.isSpeaking() || (player != null && player.isPlaying());
        } catch (Exception ignored) {
            return false;
        }
    }

    public static void stop() {
        generation++;
        busy = false;
        pausedByFocus = false;
        LocalTts.stop();
        try {
            if (player != null) {
                player.stop();
                player.release();
                player = null;
            }
        } catch (Exception ignored) { }
        abandonFocus();
    }

    /** 开始播报：端上合成优先，失败或未就绪时回退云端。 */
    public static void speak(final Context ctx, final String text) {
        // 系统 TTS 合成在设备上完成，省掉建连 + 请求 + 服务端合成 + 下载音频，
        // 断网也能播。音色和豆包不同，可用 voice.tts.local 关掉。
        if (LocalTts.enabled(ctx)) {
            stop();                       // 先停掉上一段（云端或端上）
            if (LocalTts.speak(ctx, text)) {
                Log.i(TAG, "speak via local tts, chars=" + text.length());
                return;
            }
        }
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
                int consecutiveFails = 0;
                for (int i = 0; i < segs.size(); i++) {
                    if (myGeneration != generation) return;
                    File f = null;
                    try {
                        f = synthesize(ctx, segs.get(i), i);
                    } catch (Throwable t) {
                        Log.w(TAG, "synth seg " + i + " failed", t);
                    }
                    consecutiveFails = (f == null) ? consecutiveFails + 1 : 0;
                    synchronized (lock) {
                        files[i] = f;
                        ready[i] = true;
                        failed[i] = (f == null);
                        lock.notifyAll();
                    }
                    if (f == null) Log.w(TAG, "seg " + i + " empty");
                    // 连续两句都合不出来，基本可判定断网或服务不可用：
                    // 剩下各句不再逐句等 20 秒读超时，直接标记失败交给播放线程收尾
                    // （播放线程会走本地回退，用户不至于静默干等）。
                    if (consecutiveFails >= 2) {
                        synchronized (lock) {
                            for (int j = i + 1; j < segs.size(); j++) {
                                files[j] = null;
                                ready[j] = true;
                                failed[j] = true;
                            }
                            lock.notifyAll();
                        }
                        Log.w(TAG, "tts give up after " + consecutiveFails
                                + " consecutive segment failures");
                        return;
                    }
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
                        // 一句都没合成出来（断网、额度用尽、密钥错）：别让用户只听到沉默，
                        // 让系统 TTS 把原文念一遍。回退期间保持 busy=true，
                        // 否则 say() 会误判「播报已结束」提前开麦，和 TTS 抢音频。
                        if (!spokeAny) {
                            boolean ok = LocalTts.forceSpeak(ctx, text, 1500L);
                            Log.w(TAG, "cloud tts produced no audio, local fallback=" + ok);
                        }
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

    /** 合成一句，写到 seg_N.mp3；失败返回 null。命中缓存时直接返回缓存文件。 */
    private static File synthesize(Context ctx, String text, int seq) throws Exception {
        // 固定短句（唤醒应答、错误提示、常见回复）会反复播报，命中缓存能省掉
        // 一次完整的 HTTPS 往返 + 服务端合成，通常 300~900ms。
        File hit = cacheLookup(ctx, text);
        if (hit != null) {
            Log.i(TAG, "seg " + seq + " cache hit " + hit.length() + "B");
            return hit;
        }
        // 缓存之后才判网络：断网时固定短句仍能播，新句子直接判失败，
        // 不必每句都去等 8 秒连接超时，让本地回退尽早接管。
        if (!Assistant.networkAvailable(ctx)) {
            Log.w(TAG, "seg " + seq + " skipped: no network");
            return null;
        }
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
        // 新版控制台发 X-Api-Key，旧版发 AppId + AccessKey；
        // 只填 Access Token 却按新版发，会被回 45000000 app key not found
        ApiConfig.applyDoubaoAuth(c, ctx);
        c.setRequestProperty("X-Api-Resource-Id", ApiConfig.ttsResource(ctx));
        c.setRequestProperty("X-Api-Request-Id", UUID.randomUUID().toString());
        OutputStream os = c.getOutputStream();
        os.write(body.getBytes("UTF-8"));
        os.close();

        int code = c.getResponseCode();
        if (code != 200) {
            // 带上错误正文：401/403 是 Key，402/429 是额度或限流
            String err = errorBody(c);
            Log.w(TAG, "tts http " + code + " " + err);
            if (err != null && err.contains("app key not found")) {
                // 这是火山引擎旧版控制台的报错：只发了 X-Api-Key 而没带 App ID。
                // 看起来像「密钥没配」，实际是鉴权方式不对，日志里点明。
                Log.w(TAG, "tts auth: 旧版控制台需要在配置页填 App ID（留空则按新版 X-Api-Key 鉴权）");
            }
            return null;
        }

        File out = new File(ctx.getCacheDir(), "tts_seg_" + seq + ".mp3");
        FileOutputStream fos = null;
        BufferedReader r = null;
        try {
            fos = new FileOutputStream(out);
            r = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"));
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
            Log.i(TAG, "seg " + seq + " chunks=" + chunks + " bytes=" + bytes);
            if (chunks == 0 && firstLine != null) {
                Log.w(TAG, "tts empty, resp=" + (firstLine.length() > 300
                        ? firstLine.substring(0, 300) : firstLine));
                return null;
            }
            if (bytes > 0) {
                // 关闭后再落缓存，避免缓存里出现写了一半的文件
                try { fos.close(); } catch (Exception ignored) { }
                fos = null;
                cacheStore(ctx, text, out);
            }
            return bytes > 0 ? out : null;
        } finally {
            // 异常时也要关，避免文件句柄泄漏导致后续合成失败
            try { if (fos != null) fos.close(); } catch (Exception ignored) { }
            try { if (r != null) r.close(); } catch (Exception ignored) { }
        }
    }

    // ── 合成结果缓存 ──────────────────────────────────────────
    // key = MD5(音色 + 文本)，整体预算 8MB，按最近使用时间淘汰。

    private static final long CACHE_BUDGET_BYTES = 8L * 1024 * 1024;
    private static final Object cacheLock = new Object();

    private static File cacheDir(Context ctx) {
        File d = new File(ctx.getCacheDir(), "tts_cache");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private static String cacheKey(Context ctx, String text) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("MD5");
            byte[] h = md.digest((ApiConfig.ttsVoice(ctx) + "|" + text).getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder(h.length * 2);
            for (byte b : h) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (Throwable t) {
            return null;
        }
    }

    private static File cacheLookup(Context ctx, String text) {
        String k = cacheKey(ctx, text);
        if (k == null) return null;
        File f = new File(cacheDir(ctx), k + ".mp3");
        if (!f.exists() || f.length() <= 0) return null;
        // 命中即刷新时间戳，淘汰才真正按“最近使用”
        f.setLastModified(System.currentTimeMillis());
        return f;
    }

    private static void cacheStore(Context ctx, String text, File src) {
        String k = cacheKey(ctx, text);
        if (k == null) return;
        File dst = new File(cacheDir(ctx), k + ".mp3");
        java.io.FileInputStream in = null;
        FileOutputStream out = null;
        try {
            in = new java.io.FileInputStream(src);
            out = new FileOutputStream(dst);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            out.close();
            out = null;
            dst.setLastModified(System.currentTimeMillis());
        } catch (Throwable t) {
            Log.w(TAG, "cache store failed", t);
            // 写一半的文件必须删掉，否则下次命中会播残缺音频
            try { if (dst.exists()) dst.delete(); } catch (Throwable ignored) { }
            return;
        } finally {
            try { if (in != null) in.close(); } catch (Exception ignored) { }
            try { if (out != null) out.close(); } catch (Exception ignored) { }
        }
        trimCache(ctx, dst);
    }

    /** 按最近使用时间淘汰，直到总量回到预算内（正在写入的那份永远保留）。 */
    private static void trimCache(Context ctx, File keep) {
        synchronized (cacheLock) {
            try {
                File[] files = cacheDir(ctx).listFiles();
                if (files == null) return;
                long total = 0;
                for (File f : files) total += f.length();
                if (total <= CACHE_BUDGET_BYTES) return;
                java.util.Arrays.sort(files, new java.util.Comparator<File>() {
                    @Override public int compare(File a, File b) {
                        return Long.compare(a.lastModified(), b.lastModified());
                    }
                });
                for (File f : files) {
                    if (total <= CACHE_BUDGET_BYTES) break;
                    if (keep != null && f.equals(keep)) continue;
                    long len = f.length();
                    if (f.delete()) total -= len;
                }
                Log.i(TAG, "cache trimmed to " + total + "B");
            } catch (Throwable ignored) { }
        }
    }

    /** 读错误响应正文（截断），用于定位 Key/额度/参数问题。 */
    private static String errorBody(HttpURLConnection c) {
        try {
            java.io.InputStream es = c.getErrorStream();
            if (es == null) return "";
            BufferedReader er = new BufferedReader(new InputStreamReader(es, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = er.readLine()) != null && sb.length() < 300) sb.append(line);
            er.close();
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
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
                    @Override public void onAudioFocusChange(int change) {
                        try {
                            if (change == android.media.AudioManager.AUDIOFOCUS_LOSS) {
                                // 永久丢失：别的应用要长期占着音频，直接停播
                                Log.i(TAG, "audio focus lost, stop tts");
                                stop();
                            } else if (change
                                    == android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                                // 来电/导航播报：暂停，等 focus 回来再继续
                                MediaPlayer p = player;
                                if (p != null && p.isPlaying()) {
                                    p.pause();
                                    pausedByFocus = true;
                                    Log.i(TAG, "audio focus transient, paused");
                                }
                            } else if (change == android.media.AudioManager.AUDIOFOCUS_GAIN) {
                                if (pausedByFocus) {
                                    pausedByFocus = false;
                                    MediaPlayer p = player;
                                    if (p != null) p.start();
                                    Log.i(TAG, "audio focus gained, resumed");
                                }
                            }
                        } catch (Throwable ignored) { }
                    }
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
