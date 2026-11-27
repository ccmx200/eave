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
            ws.readMessage(); // 等服务端 ready，再开始推音频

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
                if (msg == null) break;
                Log.i(TAG, "raw " + msg.length + "B: " + hex(msg, 48));
                String json = parsePayload(msg);
                if (json == null) continue;
                Log.i(TAG, "resp: " + (json.length() > 260 ? json.substring(0, 260) : json));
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
            if (text.length() > 0) return text.toString();
            return error != null ? "ERR:" + error : null;
        } catch (Exception e) {
            Log.e(TAG, "transcribe failed", e);
            return "ERR:" + e;
        } finally {
            ws.close();
        }
    }

    private static String hex(byte[] d, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(n, d.length); i++) sb.append(String.format("%02x", d[i]));
        return sb.toString();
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
