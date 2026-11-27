package com.margin.home;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 长期偏好记忆：
 *   events.log  —— 每轮对话一行 JSON（用户说了什么、调了哪些工具、助手怎么回）
 *   prefs.json  —— 定期蒸馏出的稳定偏好，注入到 system prompt（L2）
 *
 * 蒸馏在后台线程跑（DeepSeek 纯文本请求），20 小时最多一次；日志按 512KB 轮转。
 */
public class Prefs {

    private static final String TAG = "Prefs";
    private static final String MODEL = "deepseek-chat";
    private static final long DISTILL_MIN_AGE_MS = 20L * 3600 * 1000;
    private static final int MIN_EVENTS = 5;
    private static final int MAX_LOG_LINES = 400;
    private static final int MAX_PROMPT_ITEMS = 6;
    private static final long MAX_EVENTS_BYTES = 512 * 1024;

    private static final String DISTILL_PROMPT =
            "你是用户偏好蒸馏器。下面是用户和语音助手「小布」的交互日志（JSONL）。"
            + "请只提炼关于用户长期稳定的偏好：音乐口味（歌手/风格/年代）、"
            + "作息时间、音量习惯、常用功能、称呼与说话风格。\n"
            + "要求：1) 忽略一次性请求和寒暄；2) 每条不超过 20 个字，最多 6 条；"
            + "3) 没有稳定偏好就返回空数组；4) 只输出 JSON，格式 "
            + "{\"prefs\":[\"喜欢周杰伦的老歌\",\"晚上喜欢小音量\"]}，不要任何解释。";

    // ---------------- 文件 ----------------

    /** 清空学到的偏好（删掉 prefs.json）。 */
    public static void clear(Context c) {
        try {
            File f = prefsFile(c);
            if (f.exists()) f.delete();
        } catch (Throwable ignored) { }
    }

    private static File prefsFile(Context c) { return new File(c.getFilesDir(), "prefs.json"); }
    private static File eventsFile(Context c) { return new File(c.getFilesDir(), "events.log"); }

    private static String clip(String s, int n) {
        if (s == null) return "";
        s = s.replace("\n", " ").trim();
        return s.length() <= n ? s : s.substring(0, n);
    }

    /** 记一轮对话。 */
    public static synchronized void logTurn(Context ctx, String user, String tools, String reply) {
        if (ctx == null) return;
        // 原话落盘是偏好学习的数据源，但属于敏感内容；允许用户在设置里关掉
        if (!Settings.getBool(ctx, Settings.KEY_VOICE_EVENT_LOG, true)) return;
        try {
            File f = eventsFile(ctx);
            if (f.length() > MAX_EVENTS_BYTES) rotate(ctx);
            JSONObject o = new JSONObject();
            o.put("t", new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(new Date()));
            o.put("u", clip(user, 160));
            if (tools != null && !tools.isEmpty()) o.put("tool", tools);
            o.put("r", clip(reply, 160));
            FileWriter w = new FileWriter(f, true);
            try {
                w.write(o.toString());
                w.write("\n");
            } finally {
                w.close();
            }
        } catch (Exception e) {
            Log.w(TAG, "logTurn failed", e);
        }
    }

    /** 给小布空间页用的偏好条目（最多 [max] 条）。 */
    public static java.util.List<String> items(Context ctx, int max) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        try {
            JSONObject p = readPrefs(ctx);
            if (p == null) return out;
            JSONArray arr = p.optJSONArray("prefs");
            if (arr == null) return out;
            for (int i = 0; i < arr.length() && out.size() < max; i++) {
                String t = arr.optString(i, "").trim();
                if (!t.isEmpty()) out.add(t);
            }
        } catch (Exception ignored) { }
        return out;
    }

    /** 读出来的偏好注入 system prompt；没有就返回空串。 */
    public static String promptBlock(Context ctx) {
        try {
            JSONObject p = readPrefs(ctx);
            if (p == null) return "";
            JSONArray arr = p.optJSONArray("prefs");
            if (arr == null || arr.length() == 0) return "";
            StringBuilder sb = new StringBuilder("\n【用户长期偏好（上次蒸馏）】\n");
            int n = Math.min(arr.length(), MAX_PROMPT_ITEMS);
            for (int i = 0; i < n; i++) {
                String s = arr.optString(i, "").trim();
                if (!s.isEmpty()) sb.append("- ").append(s).append("\n");
            }
            sb.append("这些只是软参考：与用户当前请求冲突时以当前请求为准；")
                    .append("不要主动提偏好，不要每句都叫用户名字或加称呼，也不要用“根据你的偏好”这类限定词开头。\n");
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static JSONObject readPrefs(Context ctx) {
        try {
            File f = prefsFile(ctx);
            if (!f.exists()) return null;
            BufferedReader r = new BufferedReader(new FileReader(f));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
            r.close();
            if (sb.length() == 0) return null;
            return new JSONObject(sb.toString());
        } catch (Exception e) {
            return null;
        }
    }

    private static void rotate(Context ctx) {
        try {
            File f = eventsFile(ctx);
            if (!f.exists()) return;
            File old = new File(ctx.getFilesDir(), "events.log.1");
            if (old.exists()) old.delete();
            f.renameTo(old);
        } catch (Exception ignored) { }
    }

    private static int countLines(File f) {
        if (!f.exists()) return 0;
        int n = 0;
        try {
            BufferedReader r = new BufferedReader(new FileReader(f));
            try {
                while (r.readLine() != null) n++;
            } finally {
                r.close();
            }
        } catch (Exception ignored) { }
        return n;
    }

    private static List<String> tailLines(File f, int max) {
        List<String> out = new ArrayList<String>();
        if (!f.exists()) return out;
        try {
            BufferedReader r = new BufferedReader(new FileReader(f));
            try {
                String line;
                while ((line = r.readLine()) != null) {
                    out.add(line);
                    if (out.size() > max) out.remove(0);
                }
            } finally {
                r.close();
            }
        } catch (Exception ignored) { }
        return out;
    }

    // ---------------- 蒸馏 ----------------

    /** 后台线程调用：到点就蒸馏一次。 */
    public static synchronized boolean distillIfDue(Context ctx, String key, String endpoint) {
        try {
            long last = 0;
            JSONObject p = readPrefs(ctx);
            if (p != null) last = p.optLong("last_distill", 0);
            long age = System.currentTimeMillis() - last;
            int lines = countLines(eventsFile(ctx));
            if (lines < MIN_EVENTS || age < DISTILL_MIN_AGE_MS) return false;
            Log.i(TAG, "distill due, events=" + lines + " ageH=" + (age / 3600000));
            return distill(ctx, key, endpoint);
        } catch (Exception e) {
            Log.w(TAG, "distillIfDue failed", e);
            return false;
        }
    }

    /** 立即蒸馏（调试/首次可用）。 */
    public static synchronized boolean distill(Context ctx, String key, String endpoint) {
        try {
            List<String> lines = tailLines(eventsFile(ctx), MAX_LOG_LINES);
            if (lines.isEmpty()) return false;
            StringBuilder sb = new StringBuilder();
            for (String l : lines) sb.append(l).append("\n");

            JSONObject body = new JSONObject()
                    .put("model", MODEL)
                    .put("messages", new JSONArray()
                            .put(new JSONObject().put("role", "system").put("content", DISTILL_PROMPT))
                            .put(new JSONObject().put("role", "user").put("content", sb.toString())))
                    .put("temperature", 0.2)
                    .put("max_tokens", 400);

            if (key == null || key.trim().isEmpty()) return false;
            if (endpoint == null || endpoint.trim().isEmpty()) endpoint = "https://api.deepseek.com/chat/completions";
            HttpURLConnection c = (HttpURLConnection) new URL(endpoint).openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(8000);
            c.setReadTimeout(30000);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("Authorization", "Bearer " + key);
            OutputStream os = c.getOutputStream();
            os.write(body.toString().getBytes("UTF-8"));
            os.close();

            int code = c.getResponseCode();
            if (code != 200) {
                Log.w(TAG, "distill http " + code);
                return false;
            }
            BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"));
            StringBuilder resp = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) resp.append(line);
            r.close();

            JSONObject msg = new JSONObject(resp.toString())
                    .getJSONArray("choices").getJSONObject(0).getJSONObject("message");
            String content = msg.optString("content", "").trim();
            int a = content.indexOf('{');
            int b = content.lastIndexOf('}');
            if (a < 0 || b <= a) {
                Log.w(TAG, "distill: no json in content");
                return false;
            }
            JSONArray prefs = new JSONObject(content.substring(a, b + 1)).optJSONArray("prefs");
            if (prefs == null) prefs = new JSONArray();

            JSONObject out = new JSONObject();
            out.put("updated", System.currentTimeMillis());
            out.put("last_distill", System.currentTimeMillis());
            out.put("event_count", lines.size());
            out.put("prefs", prefs);

            FileOutputStream fos = new FileOutputStream(prefsFile(ctx));
            try {
                fos.write(out.toString().getBytes("UTF-8"));
            } finally {
                fos.close();
            }
            Log.i(TAG, "distill ok, prefs=" + prefs.length());
            rotate(ctx);
            return true;
        } catch (Exception e) {
            Log.w(TAG, "distill failed", e);
            return false;
        }
    }
}
