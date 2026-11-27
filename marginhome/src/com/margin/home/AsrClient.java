package com.margin.home;

import android.util.Log;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * 豆包 SeedASR 2.0 流式识别（v3 bigmodel 二进制协议），基于自带的 MiniWs。
 */
public class AsrClient {

    private static final String TAG = "AsrClient";
    /** 由 Assistant 注入的上下文，用来读配置页里的 Key。 */
    static android.content.Context appCtx;
    static void setContext(android.content.Context c) { appCtx = c; }
    private static final String HOST = "openspeech.bytedance.com";
    private static final String PATH = "/api/v3/sauc/bigmodel";

    public static String transcribe(short[] pcm, int len, long timeoutMs) {
        String first = transcribeOnce(pcm, len, timeoutMs);
        // 只重试“连不上/握手失败”这类快速失败；读超时说明链路慢，重试只会让用户白等
        if (first != null && first.startsWith("ERR:io:")) {
            Log.w(TAG, "asr io error, retry once");
            String second = transcribeOnce(pcm, len, timeoutMs);
            if (second != null && !second.startsWith("ERR:")) return second;
        }
        return first;
    }

    private static String transcribeOnce(short[] pcm, int len, long timeoutMs) {
        MiniWs ws = new MiniWs();
        try {
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("X-Api-Key", ApiConfig.doubaoKey(appCtx));
            headers.put("X-Api-Resource-Id", ApiConfig.asrResource(appCtx));
            headers.put("X-Api-Connect-Id", UUID.randomUUID().toString());
            ws.connect(HOST, 443, PATH, headers, 12000);

            String cfg = "{\"user\":{\"uid\":\"margin\"},"
                    + "\"audio\":{\"format\":\"pcm\",\"codec\":\"raw\",\"rate\":16000,\"bits\":16,\"channel\":1},"
                    + "\"request\":{\"model_name\":\"bigmodel\",\"enable_itn\":true,\"enable_punc\":true,"
                    + "\"result_type\":\"single\",\"show_utterances\":false}}";
            ws.sendBinary(packet(0x10, cfg.getBytes("UTF-8"), true));
            // 等服务端 ready，再开始推音频；ready 若带业务错误码要立刻返回，
            // 不要再傻推完整段音频然后等超时。
            byte[] ready = ws.readMessage();
            String readyJson = parsePayload(ready);
            if (readyJson != null) {
                try {
                    JSONObject o = new JSONObject(readyJson);
                    int code = o.optInt("code", 0);
                    if (code != 0) {
                        Log.w(TAG, "asr ready rejected code=" + code);
                        return "ERR:srv:" + o.optString("message", "ready rejected");
                    }
                } catch (Exception ignored) { }
            }

            byte[] bytes = new byte[len * 2];
            for (int i = 0; i < len; i++) {
                bytes[i * 2] = (byte) (pcm[i] & 0xff);
                bytes[i * 2 + 1] = (byte) ((pcm[i] >> 8) & 0xff);
            }
            int step = 6400;
            for (int off = 0; off < bytes.length; off += step) {
                int n = Math.min(step, bytes.length - off);
                byte[] chunk = new byte[n];
                System.arraycopy(bytes, off, chunk, 0, n);
                ws.sendBinary(packet(0x20, chunk, false));
            }
            // 结束帧：空 payload + last 标志
            ws.sendBinary(packet(0x22, new byte[0], false));

            long deadline = System.currentTimeMillis() + timeoutMs;
            StringBuilder text = new StringBuilder();
            String error = null;
            while (System.currentTimeMillis() < deadline) {
                byte[] msg = ws.readMessage();
                if (msg == null) {
                    // 连接被超时/断开：一句结果都没有时按网络错误报，
                    // 不要伪装成“没听清”让用户反复重说。
                    if (text.length() == 0) return "ERR:timeout";
                    break;
                }
                String json = parsePayload(msg);
                if (json == null) continue;
                try {
                    JSONObject o = new JSONObject(json);
                    if (o.has("result")) {
                        JSONObject r = o.optJSONObject("result");
                        if (r != null && r.has("text")) {
                            String t = r.optString("text", "");
                            if (!t.isEmpty()) {
                                text.setLength(0);
                                text.append(t);
                            }
                        }
                    }
                    if (o.optInt("code", 0) != 0 && o.has("message")) error = o.optString("message");
                    if (o.optBoolean("is_final", false)) break;
                } catch (Exception ignored) { }
            }
            if (text.length() > 0) {
                // 不回显识别正文，避免对话内容留在 logcat
                Log.i(TAG, "asr ok chars=" + text.length());
                return text.toString();
            }
            return error != null ? "ERR:srv:" + error : null;
        } catch (java.net.SocketTimeoutException te) {
            Log.w(TAG, "asr timeout");
            return "ERR:timeout";
        } catch (java.io.IOException ioe) {
            Log.w(TAG, "asr io failed: " + ioe.getClass().getSimpleName());
            return "ERR:io:" + ioe.getMessage();
        } catch (Exception e) {
            Log.e(TAG, "transcribe failed", e);
            return "ERR:" + e;
        } finally {
            ws.close();
        }
    }

    // ── 边录边传（流式）──────────────────────────────────────
    //
    // 旧路径是「录完 → 整段上传 → 等最终结果」，用户说完还要再等一次
    // 建连 + 上传 + 服务端出结果。这里把建连和推流都提前到录音期间：
    // 录完只需发一个结束帧，通常 200~400ms 就能拿到结果。
    // 任一步失败（无网、握手被拒、服务端不支持）都让 finish() 返回 ERR:*，
    // 调用方仍可回退到整段识别。

    public static final class Session {

        private static final byte[] END = new byte[0];
        private static final int FLUSH_BYTES = 6400;          // 200ms @16k/16bit
        private static final long MAX_BUFFERED = 4L * 1024 * 1024;

        private final MiniWs ws = new MiniWs();
        private final java.util.ArrayDeque<byte[]> queue = new java.util.ArrayDeque<byte[]>();
        private final Object qlock = new Object();
        private final Object fin = new Object();

        private volatile boolean closed;
        private volatile boolean connectFailed;
        private volatile boolean readerDead;
        private volatile boolean finalSeen;
        private volatile String text = "";
        private volatile String error;
        private long buffered;

        private Session() { }

        /** 立刻返回；建连与握手在后台完成，此期间的音频先入队缓冲。 */
        public static Session begin(final android.content.Context ctx) {
            final Session s = new Session();
            Thread t = new Thread(new Runnable() {
                @Override public void run() { s.connect(ctx); }
            }, "asr-connect");
            t.setDaemon(true);
            t.start();
            return s;
        }

        private void connect(android.content.Context ctx) {
            try {
                Map<String, String> headers = new LinkedHashMap<>();
                headers.put("X-Api-Key", ApiConfig.doubaoKey(ctx));
                headers.put("X-Api-Resource-Id", ApiConfig.asrResource(ctx));
                headers.put("X-Api-Connect-Id", UUID.randomUUID().toString());
                ws.connect(HOST, 443, PATH, headers, 12000);

                String cfg = "{\"user\":{\"uid\":\"margin\"},"
                        + "\"audio\":{\"format\":\"pcm\",\"codec\":\"raw\",\"rate\":16000,\"bits\":16,\"channel\":1},"
                        + "\"request\":{\"model_name\":\"bigmodel\",\"enable_itn\":true,\"enable_punc\":true,"
                        + "\"result_type\":\"single\",\"show_utterances\":false}}";
                ws.sendBinary(packet(0x10, cfg.getBytes("UTF-8"), true));
                String readyJson = parsePayload(ws.readMessage());
                if (readyJson != null) {
                    try {
                        JSONObject o = new JSONObject(readyJson);
                        int code = o.optInt("code", 0);
                        if (code != 0) {
                            Log.w(TAG, "stream ready rejected code=" + code);
                            error = o.optString("message", "ready rejected");
                            connectFailed = true;
                            ws.close();
                            return;
                        }
                    } catch (Exception ignored) { }
                }
                final Session self = this;
                Thread w = new Thread(new Runnable() {
                    @Override public void run() { self.pumpLoop(); }
                }, "asr-send");
                Thread r = new Thread(new Runnable() {
                    @Override public void run() { self.readLoop(); }
                }, "asr-recv");
                w.setDaemon(true);
                r.setDaemon(true);
                w.start();
                r.start();
            } catch (Throwable t) {
                Log.w(TAG, "stream connect failed: " + t.getClass().getSimpleName());
                connectFailed = true;
                try { ws.close(); } catch (Throwable ignored) { }
            }
        }

        /** 把队列里的音频切成 200ms 包推给服务端；收到 END 后补结束帧。 */
        private void pumpLoop() {
            ByteArrayOutputStream acc = new ByteArrayOutputStream();
            try {
                while (true) {
                    byte[] item;
                    synchronized (qlock) {
                        while (queue.isEmpty() && !closed) qlock.wait(200);
                        item = queue.pollFirst();
                        if (item == null && closed) return;
                    }
                    if (item == null) continue;
                    if (item == END) {
                        if (acc.size() > 0) {
                            ws.sendBinary(packet(0x20, acc.toByteArray(), false));
                            acc.reset();
                        }
                        ws.sendBinary(packet(0x22, new byte[0], false));
                        return;
                    }
                    buffered -= item.length;
                    acc.write(item, 0, item.length);
                    if (acc.size() >= FLUSH_BYTES) {
                        ws.sendBinary(packet(0x20, acc.toByteArray(), false));
                        acc.reset();
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "stream send stopped: " + t.getClass().getSimpleName());
            }
        }

        /** 持续读结果，保留最新一次完整文本，直到 is_final 或连接断开。 */
        private void readLoop() {
            String err = null;
            try {
                while (true) {
                    byte[] msg = ws.readMessage();
                    if (msg == null) break;
                    String json = parsePayload(msg);
                    if (json == null) continue;
                    try {
                        JSONObject o = new JSONObject(json);
                        if (o.has("result")) {
                            JSONObject r = o.optJSONObject("result");
                            if (r != null && r.has("text")) {
                                String t = r.optString("text", "");
                                if (!t.isEmpty()) text = t;
                            }
                        }
                        if (o.optInt("code", 0) != 0 && o.has("message")) {
                            err = o.optString("message");
                        }
                        if (o.optBoolean("is_final", false)) { finalSeen = true; break; }
                    } catch (Exception ignored) { }
                }
            } catch (Throwable t) {
                Log.w(TAG, "stream recv stopped: " + t.getClass().getSimpleName());
            } finally {
                if (err != null) error = err;
                synchronized (fin) { readerDead = true; fin.notifyAll(); }
            }
        }

        /** 录音循环里每帧调用；不阻塞。 */
        public void feed(short[] pcm, int len) {
            if (closed || connectFailed || len <= 0) return;
            synchronized (qlock) {
                // 服务端卡死时别把内存吃光：超预算就丢新帧，回退整段识别仍可用
                if (buffered > MAX_BUFFERED) return;
                byte[] b = new byte[len * 2];
                for (int i = 0; i < len; i++) {
                    b[i * 2] = (byte) (pcm[i] & 0xff);
                    b[i * 2 + 1] = (byte) ((pcm[i] >> 8) & 0xff);
                }
                buffered += b.length;
                queue.addLast(b);
                qlock.notifyAll();
            }
        }

        /** 结束推流并等最终结果；失败返回 ERR:*，调用方可整段重试。 */
        public String finish(long timeoutMs) {
            if (connectFailed) {
                close();
                return "ERR:io:stream unavailable";
            }
            synchronized (qlock) {
                queue.addLast(END);
                qlock.notifyAll();
            }
            long deadline = System.currentTimeMillis() + timeoutMs;
            synchronized (fin) {
                while (!finalSeen && !readerDead) {
                    long left = deadline - System.currentTimeMillis();
                    if (left <= 0) break;
                    try { fin.wait(Math.min(200, left)); } catch (InterruptedException ignored) { break; }
                }
            }
            close();
            if (!text.isEmpty()) {
                Log.i(TAG, "asr stream ok chars=" + text.length());
                return text;
            }
            if (error != null) return "ERR:srv:" + error;
            return "ERR:timeout";
        }

        /** 中途放弃（被打断、没检测到人声）：直接断连，不等结果。 */
        public void abort() { close(); }

        private void close() {
            closed = true;
            try { ws.close(); } catch (Throwable ignored) { }
            synchronized (qlock) {
                queue.clear();
                qlock.notifyAll();
            }
        }
    }

    private static String parsePayload(byte[] data) {
        try {
            if (data.length < 8) return null;
            int headerSize = (data[0] & 0x0f) * 4;
            int flags = data[1] & 0x0f;
            int compression = data[2] & 0x0f;
            int p = 4 + headerSize; // 4 字节头 + 4 字节序列号
            if (p + 4 > data.length) return null;
            int size = ((data[p] & 0xff) << 24) | ((data[p + 1] & 0xff) << 16)
                    | ((data[p + 2] & 0xff) << 8) | (data[p + 3] & 0xff);
            p += 4;
            if (size <= 0 || p + size > data.length) return null;
            byte[] payload = new byte[size];
            System.arraycopy(data, p, payload, 0, size);
            if (compression == 1) payload = gunzip(payload);
            return new String(payload, "UTF-8");
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] packet(int type, byte[] payload, boolean gzip) {
        try {
            if (gzip) payload = gzip(payload);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            out.write(0x11);
            out.write(type);
            out.write(gzip ? 0x11 : 0x00);
            out.write(0x00);
            int n = payload.length;
            out.write((n >> 24) & 0xff);
            out.write((n >> 16) & 0xff);
            out.write((n >> 8) & 0xff);
            out.write(n & 0xff);
            out.write(payload);
            return out.toByteArray();
        } catch (Exception e) {
            return new byte[0];
        }
    }

    private static byte[] gzip(byte[] data) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        GZIPOutputStream gz = new GZIPOutputStream(bos);
        gz.write(data);
        gz.close();
        return bos.toByteArray();
    }

    private static byte[] gunzip(byte[] data) throws IOException {
        GZIPInputStream in = new GZIPInputStream(new java.io.ByteArrayInputStream(data));
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        in.close();
        return bos.toByteArray();
    }
}
