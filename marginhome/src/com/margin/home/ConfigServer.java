package com.margin.home;

import android.content.Intent;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 手机扫码配置用的极简 HTTP 服务（局域网内）。
 *
 * 首页长按城市名 → 屏幕显示二维码 → 手机扫码打开页面 → 搜索/点城市 → 立即生效。
 * 城市搜索：先查内置的常用城市（中国天气网 city code，数据更全），
 * 查不到再用 Open-Meteo 地理编码兜底（支持任意城市名）。
 */
public class ConfigServer {

    private static final String TAG = "ConfigServer";

    /** 内置常用城市：名称 / 中国天气网 city code / 纬度 / 经度。 */
    private static final String[][] PRESET = {
            {"本溪", "101070501", "41.2940", "123.7650"},
            {"沈阳", "101070101", "41.8057", "123.4315"},
            {"大连", "101070201", "38.9140", "121.6147"},
            {"鞍山", "101070301", "41.1086", "122.9946"},
            {"丹东", "101070601", "40.1290", "124.3830"},
            {"长春", "101060101", "43.8171", "125.3235"},
            {"哈尔滨", "101050101", "45.8038", "126.5349"},
            {"北京", "101010100", "39.9042", "116.4074"},
            {"天津", "101030100", "39.0842", "117.2009"},
            {"上海", "101020100", "31.2304", "121.4737"},
            {"重庆", "101040100", "29.5630", "106.5516"},
            {"广州", "101280101", "23.1291", "113.2644"},
            {"深圳", "101280601", "22.5431", "114.0579"},
            {"杭州", "101210101", "30.2741", "120.1551"},
            {"南京", "101190101", "32.0603", "118.7969"},
            {"苏州", "101190401", "31.2989", "120.5853"},
            {"武汉", "101200101", "30.5928", "114.3055"},
            {"成都", "101270101", "30.5728", "104.0668"},
            {"西安", "101110101", "34.3416", "108.9398"},
            {"长沙", "101250101", "28.2282", "112.9388"},
            {"郑州", "101180101", "34.7466", "113.6254"},
            {"青岛", "101120201", "36.0671", "120.3826"},
            {"济南", "101120101", "36.6512", "117.1201"},
            {"合肥", "101220101", "31.8206", "117.2272"},
            {"福州", "101230101", "26.0745", "119.2965"},
            {"厦门", "101230201", "24.4798", "118.0894"},
            {"南昌", "101240101", "28.6820", "115.8579"},
            {"昆明", "101290101", "25.0389", "102.7183"},
            {"贵阳", "101260101", "26.6470", "106.6302"},
            {"南宁", "101300101", "22.8170", "108.3665"},
            {"海口", "101310101", "20.0442", "110.1999"},
            {"兰州", "101160101", "36.0611", "103.8343"},
            {"西宁", "101150101", "36.6171", "101.7782"},
            {"银川", "101170101", "38.4872", "106.2309"},
            {"乌鲁木齐", "101130101", "43.8256", "87.6168"},
            {"呼和浩特", "101080101", "40.8424", "111.7490"},
            {"石家庄", "101090101", "38.0428", "114.5149"},
            {"太原", "101100101", "37.8706", "112.5489"},
            {"拉萨", "101140101", "29.6520", "91.1721"},
    };

    public interface Hook {
        String currentCityName();
        /** 返回 true 表示应用成功。 */
        boolean applyCity(String code, String name, double lat, double lon);
        String statusLine();
        String qweatherKey();
        String deepseekKey();
        String deepseekBase();
        void saveDeepSeek(String key, String base);
        String doubaoKey();
        /** 旧版控制台 App ID；空串表示走新版 X-Api-Key 鉴权。 */
        String doubaoAppId();
        String ttsVoice();
        String asrResource();
        void saveDoubao(String appId, String key, String voice, String asrRes);
        String qwJwtIss();
        String qwJwtSub();
        String qwJwtKid();
        String qwJwtKey();
        void saveQWeatherJwt(String iss, String sub, String kid, String key);
        String versionName();
        void clearLearnedPrefs();
        int dimSeconds();
        void saveDim(int seconds);
        String qweatherHost();
        void saveQWeather(String key, String host);
    }

    private ServerSocket socket;
    private Thread thread;
    private volatile boolean running;
    private Hook hook;
    private android.content.Context ctx;
    private int port = -1;

    /** 绑定 Context（读写 Settings 用）。 */
    public void attach(android.content.Context context) {
        this.ctx = context == null ? null : context.getApplicationContext();
    }

    public int start(Hook hook, android.content.Context context) {
        this.ctx = context == null ? null : context.getApplicationContext();
        return start(hook);
    }

    public int start(Hook hook) {
        stop();
        this.hook = hook;
        for (int p = 8080; p <= 8085; p++) {
            try {
                socket = new ServerSocket();
                socket.setReuseAddress(true);
                socket.bind(new InetSocketAddress(p));
                port = p;
                break;
            } catch (IOException e) {
                try { if (socket != null) socket.close(); } catch (IOException ignored) { }
                socket = null;
            }
        }
        if (socket == null) {
            Log.w(TAG, "no free port");
            return -1;
        }
        running = true;
        final ServerSocket srv = socket;
        thread = new Thread(new Runnable() {
            @Override public void run() {
                while (running) {
                    try {
                        final Socket s = srv.accept();
                        new Thread(new Runnable() {
                            @Override public void run() { handle(s); }
                        }, "config-conn").start();
                    } catch (IOException e) {
                        if (running) Log.w(TAG, "accept failed", e);
                        break;
                    }
                }
            }
        }, "config-server");
        thread.setDaemon(true);
        thread.start();
        Log.i(TAG, "listening on " + port);
        return port;
    }

    public void stop() {
        running = false;
        try { if (socket != null) socket.close(); } catch (IOException ignored) { }
        socket = null;
        if (thread != null) thread.interrupt();
        thread = null;
        port = -1;
    }

    public int getPort() { return port; }

    private void handle(Socket s) {
        try {
            s.setSoTimeout(8000);
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), "UTF-8"));
            String line = in.readLine();
            if (line == null) return;
            int guard = 0;
            while (guard++ < 40) {
                String h = in.readLine();
                if (h == null || h.isEmpty()) break;
            }
            String path = "/";
            int sp = line.indexOf(' ');
            if (sp > 0) {
                int sp2 = line.indexOf(' ', sp + 1);
                path = sp2 > 0 ? line.substring(sp + 1, sp2) : line.substring(sp + 1);
            }
            // path 里带着 query，路由匹配要去掉 ? 后面的部分
            String route = path;
            int qm = route.indexOf('?');
            if (qm > 0) route = route.substring(0, qm);
            String body;
            int code = 200;
            if (route.equals("/set") || path.startsWith("/set?")) {
                String q = query(path);
                String name = param(q, "name");
                String cityCode = param(q, "code");
                double lat = num(param(q, "lat"), 0);
                double lon = num(param(q, "lon"), 0);
                boolean ok = hook != null && hook.applyCity(cityCode, name, lat, lon);
                body = page(ok ? "已切换到「" + hook.currentCityName() + "」，页面可以关掉了。"
                        : "保存失败，请重新搜索一次。", null);
            } else if (route.equals("/gen_qwjwt")) {
                String q = query(path);
                String iss = param(q, "iss");
                String sub = param(q, "sub");
                String kid = param(q, "kid");
                byte[] seed = new byte[32];
                new java.security.SecureRandom().nextBytes(seed);
                String privPem = pem("PRIVATE KEY", Ed25519.pkcs8FromSeed(seed));
                String pubPem = pem("PUBLIC KEY", Ed25519.spkiFromSeed(seed));
                if (hook != null) {
                    hook.saveQWeatherJwt(iss, sub, kid, privPem);
                }
                body = keyPage(pubPem, privPem, !iss.isEmpty() && !sub.isEmpty() && !kid.isEmpty());
            } else if (route.equals("/save_qwjwt")) {
                String q = query(path);
                hook.saveQWeatherJwt(param(q, "iss"), param(q, "sub"),
                        param(q, "kid"), param(q, "key"));
                body = page("和风 JWT 已保存，下次拉天气就走 JWT。", null);
            } else if (route.equals("/save_dim")) {
                String q = query(path);
                int sec = (int) num(param(q, "sec"), 300);
                hook.saveDim(sec);
                body = page("待机变暗已设为 " + (sec <= 0 ? "关闭" : sec + " 秒") + "。", null);
            } else if (route.equals("/save_db")) {
                String q = query(path);
                hook.saveDoubao(param(q, "appid"), param(q, "key"),
                        param(q, "voice"), param(q, "asr"));
                body = page("豆包配置已保存。", null);
            } else if (route.equals("/save_ds")) {
                String q = query(path);
                hook.saveDeepSeek(param(q, "key"), param(q, "base"));
                body = page("DeepSeek 配置已保存。", null);
            } else if (route.equals("/save_homebg")) {
                String q = query(path);
                String m = param(q, "mode");
                if (!"off".equals(m) && !"flow".equals(m) && !"aurora".equals(m)
                        && !"dust".equals(m) && !"stars".equals(m) && !"redflow".equals(m)) m = "fog";
                int intensity = (int) num(param(q, "intensity"), 100);
                intensity = Math.max(0, Math.min(100, intensity));
                String nightMode = param(q, "nightmode");
                if (nightMode == null || nightMode.isEmpty()) {
                    nightMode = !"0".equals(param(q, "nightauto"))
                            ? NightMode.MODE_AUTO : NightMode.MODE_DAY;
                }
                nightMode = NightMode.normalizeMode(nightMode);
                String nightStart = NightMode.normalizeTime(param(q, "nightstart"),
                        ctx == null ? Settings.DEFAULT_HOME_NIGHT_START : NightMode.start(ctx));
                String nightEnd = NightMode.normalizeTime(param(q, "nightend"),
                        ctx == null ? Settings.DEFAULT_HOME_NIGHT_END : NightMode.end(ctx));
                if (ctx != null) {
                    Settings.setString(ctx, Settings.KEY_HOME_BG_MODE, m);
                    Settings.setInt(ctx, Settings.KEY_HOME_BG_INTENSITY, intensity);
                    Settings.setString(ctx, Settings.KEY_HOME_NIGHT_MODE, nightMode);
                    Settings.setBool(ctx, Settings.KEY_HOME_NIGHT_AUTO,
                            NightMode.MODE_AUTO.equals(nightMode));
                    Settings.setString(ctx, Settings.KEY_HOME_NIGHT_START, nightStart);
                    Settings.setString(ctx, Settings.KEY_HOME_NIGHT_END, nightEnd);
                    // 旧键镜像一份，避免老配置页读不到。
                    Settings.setString(ctx, Settings.KEY_MUSIC_NIGHT_START, nightStart);
                    Settings.setString(ctx, Settings.KEY_MUSIC_NIGHT_END, nightEnd);
                    MainActivity.onNightModeSettingChanged(ctx);
                }
                String name;
                if ("flow".equals(m)) name = "暖纸汇流";
                else if ("aurora".equals(m)) name = "暖光";
                else if ("dust".equals(m)) name = "纸尘";
                else if ("stars".equals(m)) name = "星空";
                else if ("redflow".equals(m)) name = "红色流动";
                else if ("off".equals(m)) name = "关闭";
                else name = "暖雾";
                body = page("主页背景已切换为「" + name + "」，强度 " + intensity + "%。", null);
            } else if (route.equals("/save_voice")) {
                String q = query(path);
                boolean continuous = "1".equals(param(q, "continuous"));
                // engine 两位字符：识别(local|cloud) + 合成(local|cloud)，如 lc = 端上识别 + 云端合成
                String engine = param(q, "engine").trim();
                boolean asrLocal;
                boolean ttsLocal;
                if (engine.length() == 2) {
                    asrLocal = engine.charAt(0) == 'l';
                    ttsLocal = engine.charAt(1) == 'l';
                } else {
                    // 兼容旧链接：两个独立开关，缺省值取默认组合
                    String a = param(q, "asrlocal");
                    String t = param(q, "ttslocal");
                    asrLocal = a.isEmpty() ? Settings.DEFAULT_ASR_LOCAL : "1".equals(a);
                    ttsLocal = t.isEmpty() ? Settings.DEFAULT_TTS_LOCAL : "1".equals(t);
                }
                if (ctx != null) {
                    Settings.setBool(ctx, Settings.KEY_VOICE_CONTINUOUS, continuous);
                    Settings.setBool(ctx, Settings.KEY_ASR_LOCAL, asrLocal);
                    Settings.setBool(ctx, Settings.KEY_TTS_LOCAL, ttsLocal);
                    // 刚切到端上识别时预热一次，避免下一句话才现加载 25MB 模型；
                    // 切回云端则把模型释放掉，别白占 25MB 常驻内存
                    if (asrLocal) LocalAsr.warmup(ctx);
                    else LocalAsr.releaseIfDisabled(ctx);
                }
                body = page("语音设置已保存：连续对话" + (continuous ? "开" : "关")
                        + "，识别走" + (asrLocal ? "端上离线模型" : "云端豆包")
                        + "，合成走" + (ttsLocal ? "端上 TTS" : "云端豆包") + "，下一句话生效。"
                        + (asrLocal ? "" : "云端识别需要先填好豆包凭据。")
                        + (ttsLocal ? "" : "云端合成需要豆包 TTS 可用。"), null);
            } else if (route.equals("/save_wake")) {
                String q = query(path);
                String w = param(q, "word");
                if (!isWakeWord(w)) w = Settings.DEFAULT_WAKE_WORD;
                if (ctx != null) {
                    Settings.setString(ctx, Settings.KEY_WAKE_WORD, w);
                    try {
                        ctx.startService(new Intent(ctx, WakeService.class)
                                .setAction("com.margin.home.RELOAD_KWS"));
                    } catch (Throwable ignored) { }
                }
                body = page("唤醒词已切换为「" + wakeWordName(w) + "」，立即生效。", null);
            } else if (path.startsWith("/save")) {
                String q = query(path);
                hook.saveQWeather(param(q, "key"), param(q, "host"));
                body = page("和风天气配置已保存，正在用它拉天气。", null);
            } else if (route.equals("/cards")) {
                String q = query(path);
                body = page(handleCards(param(q, "id"), param(q, "act")), null);
            } else if (route.equals("/music")) {
                String q = query(path);
                if (ctx != null) {
                    Settings.setInt(ctx, Settings.KEY_MUSIC_COUNT, (int) num(param(q, "count"), 6));
                    Settings.setBool(ctx, Settings.KEY_MUSIC_AUTO_QUEUE, "1".equals(param(q, "autoqueue")));
                    Settings.setBool(ctx, Settings.KEY_MUSIC_NIGHT_VOL, "1".equals(param(q, "nightvol")));
                    Settings.setInt(ctx, Settings.KEY_MUSIC_NIGHT_VOLUME, (int) num(param(q, "level"), 4));
                    String nightStart = NightMode.normalizeTime(param(q, "start"),
                            Settings.DEFAULT_HOME_NIGHT_START);
                    String nightEnd = NightMode.normalizeTime(param(q, "end"),
                            Settings.DEFAULT_HOME_NIGHT_END);
                    Settings.setString(ctx, Settings.KEY_HOME_NIGHT_START, nightStart);
                    Settings.setString(ctx, Settings.KEY_HOME_NIGHT_END, nightEnd);
                    Settings.setString(ctx, Settings.KEY_MUSIC_NIGHT_START, nightStart);
                    Settings.setString(ctx, Settings.KEY_MUSIC_NIGHT_END, nightEnd);
                    ShellStateNotifier.sendIfChanged(ctx);
                }
                body = page("音乐设置已保存。", null);
            } else if (route.equals("/reset")) {
                String what = param(query(path), "what");
                if (ctx != null) {
                    if ("cards".equals(what)) {
                        Settings.setString(ctx, Settings.KEY_CARDS, Settings.DEFAULT_CARDS);
                    } else if ("music".equals(what)) {
                        Settings.setInt(ctx, Settings.KEY_MUSIC_COUNT, 6);
                        Settings.setBool(ctx, Settings.KEY_MUSIC_AUTO_QUEUE, true);
                        Settings.setBool(ctx, Settings.KEY_MUSIC_NIGHT_VOL, false);
                        Settings.setString(ctx, Settings.KEY_HOME_NIGHT_START,
                                Settings.DEFAULT_HOME_NIGHT_START);
                        Settings.setString(ctx, Settings.KEY_HOME_NIGHT_END,
                                Settings.DEFAULT_HOME_NIGHT_END);
                    } else if ("prefs".equals(what) && hook != null) {
                        hook.clearLearnedPrefs();
                    }
                }
                body = page("已恢复默认：" + what + "。", null);
            } else if (route.equals("/settings")) {
                body = settingsPage();
            } else if (path.startsWith("/search")) {
                String q = param(query(path), "q").trim();
                List<String[]> hits = new ArrayList<String[]>();
                if (!q.isEmpty()) {
                    // 先用本地城市库（和风官方列表，3577 个），完全离线
                    hits.addAll(CityIndex.search(q, 8));
                    String qwKey = hook == null ? "" : hook.qweatherKey();
                    if (qwKey != null && !qwKey.isEmpty()) {
                        hits.addAll(qwGeoLookup(q, qwKey, hook.qweatherHost()));
                    }
                    if (hits.size() < 8) hits.addAll(presetHits(q));
                    if (hits.size() < 8) hits.addAll(geocode(q, 8 - hits.size()));
                }
                body = page(q.isEmpty() ? "输入城市名，例如「杭州」" : "搜索「" + q + "」的结果", hits, q);
            } else if (route.equals("/status")) {
                body = hook == null ? "{}" : ("{\"city\":\"" + hook.currentCityName() + "\"}");
            } else if (route.equals("/favicon.ico")) {
                body = "";
                code = 204;
            } else {
                body = page(hook == null ? "" : hook.statusLine(), null);
            }
            byte[] bytes = body.getBytes("UTF-8");
            String head = "HTTP/1.1 " + code + (code == 204 ? " No Content" : " OK") + "\r\n"
                    + "Content-Type: " + (route.equals("/status") ? "application/json" : "text/html")
                    + "; charset=utf-8\r\n"
                    + "Content-Length: " + bytes.length + "\r\n"
                    + "Cache-Control: no-store\r\n"
                    + "Connection: close\r\n\r\n";
            OutputStream out = s.getOutputStream();
            out.write(head.getBytes("UTF-8"));
            out.write(bytes);
            out.flush();
        } catch (SocketTimeoutException ignored) {
        } catch (Exception e) {
            Log.w(TAG, "handle failed", e);
        } finally {
            try { s.close(); } catch (IOException ignored) { }
        }
    }

    private static String query(String path) {
        int i = path.indexOf('?');
        return i >= 0 ? path.substring(i + 1) : "";
    }

    private static String param(String query, String key) {
        for (String kv : query.split("&")) {
            int i = kv.indexOf('=');
            if (i <= 0) continue;
            if (!kv.substring(0, i).equals(key)) continue;
            try {
                return URLDecoder.decode(kv.substring(i + 1), "UTF-8");
            } catch (Exception ignored) { }
        }
        return "";
    }

    private static double num(String v, double def) {
        try { return Double.parseDouble(v); } catch (Exception e) { return def; }
    }

    /** 按名字找内置城市，返回 {name, code, lat, lon}；找不到返回 null。 */
    public static String[] findCity(String q) {
        if (q == null || q.isEmpty()) return null;
        String query = q.trim();
        for (String[] c : PRESET) {
            if (c[0].equals(query) || c[0].contains(query) || query.contains(c[0])) {
                return new String[]{c[0], c[1], c[2], c[3]};
            }
        }
        return null;
    }

    private static List<String[]> presetHits(String q) {
        List<String[]> out = new ArrayList<String[]>();
        for (String[] c : PRESET) {
            if (c[0].contains(q) || q.contains(c[0])) {
                out.add(new String[]{c[0], c[1], c[2], c[3], "常用城市"});
            }
        }
        return out;
    }

    /** Open-Meteo 地理编码：任意城市名 → 经纬度（中国天气网 code 为空，走 Open-Meteo 天气）。 */
    private static List<String[]> geocode(String q, int want) {
        List<String[]> out = new ArrayList<String[]>();
        HttpURLConnection conn = null;
        try {
            String url = "https://geocoding-api.open-meteo.com/v1/search?count=10"
                    + "&language=zh&format=json&name=" + URLEncoder.encode(q, "UTF-8");
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);
            InputStream in = conn.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            in.close();
            JSONObject root = new JSONObject(bos.toString("UTF-8"));
            JSONArray arr = root.optJSONArray("results");
            if (arr == null) return out;

            // 同名小地方很多，按人口降序排，让「洛阳」优先出河南那个
            List<JSONObject> items = new ArrayList<JSONObject>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) items.add(o);
            }
            java.util.Collections.sort(items, new java.util.Comparator<JSONObject>() {
                @Override public int compare(JSONObject a, JSONObject b) {
                    return Long.compare(b.optLong("population", 0), a.optLong("population", 0));
                }
            });
            for (JSONObject o : items) {
                if (out.size() >= want) break;
                String name = o.optString("name", "");
                if (name.isEmpty()) continue;
                String admin = o.optString("admin1", "");
                String country = o.optString("country", "");
                String label = name + (admin.isEmpty() ? "" : " · " + admin)
                        + (country.isEmpty() || "中国".equals(country) ? "" : " · " + country);
                out.add(new String[]{label, "", String.valueOf(o.optDouble("latitude", 0)),
                        String.valueOf(o.optDouble("longitude", 0)), "Open-Meteo"});
            }
        } catch (Exception e) {
            Log.w(TAG, "geocode failed", e);
        } finally {
            if (conn != null) conn.disconnect();
        }
        return out;
    }

    /** 和风天气 GeoAPI：任意城市名 → location id + 经纬度。 */
    private static List<String[]> qwGeoLookup(String q, String key, String host) {
        List<String[]> out = new ArrayList<String[]>();
        HttpURLConnection conn = null;
        try {
            String base = host != null && host.contains("qweatherapi.com")
                    ? host : "https://geoapi.qweather.com";
            String url = base + "/v2/city/lookup?lang=zh&number=8&location="
                    + URLEncoder.encode(q, "UTF-8") + "&key=" + URLEncoder.encode(key, "UTF-8");
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);
            conn.setRequestProperty("User-Agent", "MarginHome/3.0");
            InputStream in = conn.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            in.close();
            JSONObject root = new JSONObject(bos.toString("UTF-8"));
            if (!"200".equals(root.optString("code", ""))) return out;
            JSONArray arr = root.optJSONArray("location");
            if (arr == null) return out;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String name = o.optString("name", "");
                String adm1 = o.optString("adm1", "");
                String label = name + (adm1.isEmpty() ? "" : " · " + adm1);
                out.add(new String[]{label, o.optString("id", ""),
                        o.optString("lat", "0"), o.optString("lon", "0"), "和风"});
            }
        } catch (Exception e) {
            Log.w(TAG, "qweather lookup failed", e);
        } finally {
            if (conn != null) conn.disconnect();
        }
        return out;
    }

    /** 和风天气 Key 配置页（所有 API 配置都放在这个后台页面）。 */
    private static boolean isWakeWord(String w) {
        return "xiaobu2".equals(w) || "xiaobu".equals(w) || "nihao".equals(w)
                || "xiaodu".equals(w) || "hei".equals(w);
    }

    private static String wakeWordName(String w) {
        if ("xiaobu".equals(w)) return "小布";
        if ("nihao".equals(w)) return "你好小布";
        if ("xiaodu".equals(w)) return "小度小度";
        if ("hei".equals(w)) return "嘿小布";
        return "小布 / 小布小布";
    }

    private String backgroundSection() {
        String mode = ctx == null ? Settings.DEFAULT_HOME_BG_MODE
                : Settings.getString(ctx, Settings.KEY_HOME_BG_MODE, Settings.DEFAULT_HOME_BG_MODE);
        int intensity = ctx == null ? 100
                : Settings.getInt(ctx, Settings.KEY_HOME_BG_INTENSITY, 100);
        String nightMode = ctx == null ? NightMode.MODE_AUTO : NightMode.mode(ctx);
        String nightStart = ctx == null ? Settings.DEFAULT_HOME_NIGHT_START : NightMode.start(ctx);
        String nightEnd = ctx == null ? Settings.DEFAULT_HOME_NIGHT_END : NightMode.end(ctx);
        StringBuilder sb = new StringBuilder();
        sb.append("<h1>主页背景</h1>")
          .append("<div class=\"sub\">暖雾是日常默认；暖纸汇流是彩蛋。背景只动在留白里，不抢时钟和卡片。</div>")
          .append("<form action=\"/save_homebg\" method=\"get\">")
          .append("<label>背景模式</label><select name=\"mode\">")
          .append("<option value=\"fog\"").append("fog".equals(mode) ? " selected" : "")
          .append(">暖雾（默认，15fps）</option>")
          .append("<option value=\"flow\"").append("flow".equals(mode) ? " selected" : "")
          .append(">暖纸汇流（点线，24fps）</option>")
          .append("<option value=\"aurora\"").append("aurora".equals(mode) ? " selected" : "")
          .append(">暖光（斜向光束，12fps）</option>")
          .append("<option value=\"dust\"").append("dust".equals(mode) ? " selected" : "")
          .append(">纸尘（漂浮微尘，15fps）</option>")
          .append("<option value=\"stars\"").append("stars".equals(mode) ? " selected" : "")
          .append(">星空（夜航，12fps）</option>")
          .append("<option value=\"redflow\"").append("redflow".equals(mode) ? " selected" : "")
          .append(">红色流动（夜航，12fps）</option>")
          .append("<option value=\"off\"").append("off".equals(mode) ? " selected" : "")
          .append(">关闭（静态暖纸）</option>")
          .append("</select>")
          .append("<label>强度（0–100）</label>")
          .append("<input name=\"intensity\" type=\"number\" min=\"0\" max=\"100\" value=\"")
          .append(intensity).append("\">")
          .append("<label>夜航模式</label><select name=\"nightmode\">")
          .append("<option value=\"auto\"").append(NightMode.MODE_AUTO.equals(nightMode) ? " selected" : "")
          .append(">自动（按时段）</option>")
          .append("<option value=\"day\"").append(NightMode.MODE_DAY.equals(nightMode) ? " selected" : "")
          .append(">日间（不自动切）</option>")
          .append("<option value=\"night\"").append(NightMode.MODE_NIGHT.equals(nightMode) ? " selected" : "")
          .append(">夜间（强制星空）</option>")
          .append("</select>")
          .append("<label>夜航时段（与夜间音量共用）</label>")
          .append("<input name=\"nightstart\" value=\"").append(escapeAttr(nightStart))
          .append("\" placeholder=\"22:00\">")
          .append("<input name=\"nightend\" value=\"").append(escapeAttr(nightEnd))
          .append("\" placeholder=\"07:00\">")
          .append("<div class=\"hint\">汇流模式在 MT8167 上建议先用 35–55；暖雾建议 70–100。"
                  + "夜航状态和时段会同步给 Shell 控制中心；锁屏、待机变暗和打开控制中心时背景会自动暂停。</div>")
          .append("<button type=\"submit\">保存主页背景</button></form>");
        return sb.toString();
    }

    /**
     * 语音可用性自检。
     *
     * 语音链路有三段彼此独立的前提：对话密钥、识别引擎、合成引擎。
     * 任何一段缺失，用户听到的都是「喊了没反应」或「完全没声音」，
     * 而这三种静默在设备上看起来一模一样。这里把缺的那段直接摆在配置页上，
     * 不用翻 logcat 就能判断是「没配密钥」还是「本机没有 TTS 引擎」。
     */
    private String voiceHealth() {
        boolean dsOk = ctx != null && notEmpty(ApiConfig.dsKey(ctx));
        boolean dbOk = ctx != null && notEmpty(ApiConfig.doubaoKey(ctx));
        boolean ttsEngine = LocalTts.enginePresent(ctx);
        boolean ttsReady = LocalTts.available();
        boolean ttsDead = LocalTts.unusable() || !ttsEngine;
        boolean asrModel = ctx != null && LocalAsr.modelPresent(ctx);
        boolean asrReady = LocalAsr.available();

        StringBuilder sb = new StringBuilder();
        sb.append("<div class=\"hint\">语音自检 —— 对话：")
          .append(dsOk ? "密钥已配置" : "<b>密钥未配置，喊了也不会有回答</b>")
          .append("｜豆包：")
          .append(dbOk ? ("密钥已配置（" + (ApiConfig.doubaoLegacyAuth(ctx)
                        ? "旧版：App ID + Access Token" : "新版：X-Api-Key") + "）")
                        : "<b>密钥未配置，云端识别/合成不可用</b>")
          .append("｜系统 TTS 引擎：")
          .append(ttsDead ? "<b>不可用，端上合成没有声音</b>"
                          : (ttsReady ? "已就绪" : "可用，首次播报时初始化"))
          .append("｜本地识别模型：")
          .append(!asrModel ? "<b>缺失，请重装完整 APK</b>"
                            : (asrReady ? "已就绪" : LocalAsr.stateText()))
          .append("</div>");
        // 三段里没有任何一段能出声时，再补一句能直接照做的结论
        if (ttsDead && !dbOk) {
            sb.append("<div class=\"hint\"><b>当前设备完全无法播报：</b>")
              .append("没有系统 TTS 引擎，豆包密钥也没填。")
              .append("先在本页填「豆包 Api Key」，再把语音引擎设为带云端合成的组合，")
              .append("否则助手只会改面板文字。</div>");
        }
        return sb.toString();
    }

    private static boolean notEmpty(String s) {
        return s != null && !s.trim().isEmpty();
    }

    private String wakeSection() {
        String cur = ctx == null ? Settings.DEFAULT_WAKE_WORD
                : Settings.getString(ctx, Settings.KEY_WAKE_WORD, Settings.DEFAULT_WAKE_WORD);
        String[][] opts = {
                {"xiaobu2", "小布 / 小布小布（默认）"},
                {"xiaobu", "小布"},
                {"nihao", "你好小布"},
                {"xiaodu", "小度小度"},
                {"hei", "嘿小布"}
        };
        StringBuilder sb = new StringBuilder();
        sb.append("<h1>语音唤醒</h1>")
          .append("<div class=\"sub\">只换 KWS 关键词文件，小布调用接口、LLM 和音乐 Provider 都不变。")
          .append("当前：<b>").append(wakeWordName(cur)).append("</b>。</div>")
          .append(voiceHealth())
          .append("<form action=\"/save_wake\" method=\"get\">")
          .append("<label>唤醒词</label><select name=\"word\">");
        for (String[] o : opts) {
            sb.append("<option value=\"").append(o[0]).append("\"")
              .append(o[0].equals(cur) ? " selected" : "")
              .append(">").append(o[1]).append("</option>");
        }
        sb.append("</select><div class=\"hint\">保存后 KWS 会立即重启并加载新关键词；"
                + "建议从「小布 / 小布小布」开始，确认麦克风正常后再换。</div>")
          .append("<button type=\"submit\">保存唤醒词</button></form>");
        boolean continuous = ctx == null || Settings.getBool(ctx,
                Settings.KEY_VOICE_CONTINUOUS, true);
        boolean asrLocal = ctx == null ? Settings.DEFAULT_ASR_LOCAL
                : Settings.getBool(ctx, Settings.KEY_ASR_LOCAL, Settings.DEFAULT_ASR_LOCAL);
        boolean ttsLocal = ctx == null ? Settings.DEFAULT_TTS_LOCAL
                : Settings.getBool(ctx, Settings.KEY_TTS_LOCAL, Settings.DEFAULT_TTS_LOCAL);
        String engine = (asrLocal ? "l" : "c") + (ttsLocal ? "l" : "c");
        sb.append("<form action=\"/save_voice\" method=\"get\">")
          .append("<label>连续对话</label><select name=\"continuous\">")
          .append("<option value=\"1\"").append(continuous ? " selected" : "")
          .append(">开启（由 DeepSeek 判断是否继续，6 秒窗口）</option>")
          .append("<option value=\"0\"").append(!continuous ? " selected" : "")
          .append(">关闭（每轮都要说唤醒词）</option>")
          .append("</select><div class=\"hint\">开启后，回答完会自动进入 follow-up 聆听窗口；"
                  + "窗口内说话不需要再说「小布小布」。</div>")
          .append("<label>语音引擎</label><select name=\"engine\">")
          .append("<option value=\"lc\"").append(engine.equals("lc") ? " selected" : "")
          .append(">端上识别 + 云端合成（默认：听得懂不要网，音色像小布）</option>")
          .append("<option value=\"ll\"").append(engine.equals("ll") ? " selected" : "")
          .append(">端上识别 + 端上合成（全离线，音频不出设备）</option>")
          .append("<option value=\"cl\"").append(engine.equals("cl") ? " selected" : "")
          .append(">云端识别 + 端上合成（识别更准，需联网）</option>")
          .append("<option value=\"cc\"").append(engine.equals("cc") ? " selected" : "")
          .append(">云端识别 + 云端合成（全云端，断网不可用）</option>")
          .append("</select><div class=\"hint\">识别决定「听懂」这一段，合成决定「说话」这一段，"
                  + "两者独立。端上识别用随 APK 安装的 sherpa-onnx 中文模型，音频不出设备；"
                  + "端上合成没有网络往返，缺中文语音包会自动回退云端；"
                  + "云端侧需要先填好豆包 Api Key 与资源 ID。保存后下一句话生效，无需重启。</div>")
          .append("<div class=\"hint\">当前状态：识别 "
                  + (asrLocal ? LocalAsr.stateText() : "云端豆包")
                  + "；合成 "
                  + (ttsLocal ? (LocalTts.available() ? "端上引擎已就绪" : "端上引擎未就绪（首次播报时初始化）")
                             : "云端豆包")
                  + "。</div>")
          .append("<button type=\"submit\">保存语音设置</button></form>");
        return sb.toString();
    }

    /** 米黄色纸张风格：手机扫码配置页的共用样式。 */
    private static String consoleCss() {
        StringBuilder c = new StringBuilder();
        c.append(":root{--bg:#F2E7D5;--paper:#FFFBF3;--paper2:#F8F0E2;--ink:#2B241B;")
         .append("--muted:#8B7A65;--line:#E4D5BE;--accent:#B45F3C;--olive:#6F7A57;")
         .append("--shadow:0 18px 40px rgba(84,62,38,.08)}")
         .append("*{box-sizing:border-box}")
         .append("html{scroll-behavior:smooth;background:var(--bg)}")
         .append("body{margin:0;min-height:100vh;color:var(--ink);")
         .append("font-family:-apple-system,BlinkMacSystemFont,'PingFang SC','Hiragino Sans GB','Microsoft YaHei',sans-serif;")
         .append("background:radial-gradient(1200px 600px at 82% -8%,#FBF2E0 0,rgba(251,242,224,0) 62%),")
         .append("radial-gradient(900px 550px at -12% 8%,#EFE1CB 0,rgba(239,225,203,0) 58%),")
         .append("linear-gradient(180deg,#F5EBD9 0%,#F0E4D1 52%,#EBDEC9 100%)}")
         .append("::selection{background:#E7C9A8;color:#2B241B}")
         .append(".wrap{width:100%;max-width:760px;margin:0 auto;padding:26px 18px 56px}")
         .append("a{color:var(--accent);text-decoration:none}")
         .append(".hero{padding:6px 2px 16px}")
         .append(".brandline{display:flex;align-items:center;justify-content:space-between;gap:12px;margin-bottom:24px}")
         .append(".brand{display:flex;align-items:baseline;gap:10px;font-family:'Songti SC','Noto Serif SC',Georgia,serif;")
         .append("font-size:17px;letter-spacing:.04em;font-weight:600}")
         .append(".brand .eave{font-family:ui-monospace,SFMono-Regular,Menlo,monospace;font-size:9px;")
         .append("letter-spacing:.24em;color:var(--muted);border:1px solid var(--line);border-radius:999px;padding:4px 8px;font-weight:500}")
         .append(".local{display:flex;align-items:center;gap:7px;font-size:10.5px;color:var(--muted);letter-spacing:.05em}")
         .append(".dot{width:6px;height:6px;border-radius:50%;background:var(--olive);box-shadow:0 0 0 4px rgba(111,122,87,.13)}")
         .append(".display{font-family:'Songti SC','Noto Serif SC',Georgia,serif;font-weight:600;")
         .append("font-size:clamp(34px,8vw,48px);line-height:1.06;letter-spacing:-.02em;margin:0 0 10px}")
         .append(".lead{margin:0;color:#6F6150;font-size:13.5px;line-height:1.8;max-width:540px}")
         .append(".rule{height:1px;background:linear-gradient(90deg,var(--line),transparent);margin:22px 0 0}")
         .append(".tabs{position:sticky;top:0;z-index:20;display:flex;gap:6px;overflow-x:auto;")
         .append("scrollbar-width:none;padding:12px 0;margin:0 -18px;")
         .append("background:linear-gradient(180deg,rgba(243,232,216,.96),rgba(243,232,216,.82) 70%,rgba(243,232,216,0));")
         .append("-webkit-backdrop-filter:blur(12px);backdrop-filter:blur(12px)}")
         .append(".tabs::-webkit-scrollbar{display:none}")
         .append(".tabs a{flex:none;padding:8px 13px;border:1px solid rgba(181,95,60,.16);border-radius:999px;")
         .append("background:rgba(255,251,243,.72);color:#6F6150;font-size:12px;letter-spacing:.02em;transition:.18s}")
         .append(".tabs a:hover,.tabs a:active{background:var(--accent);border-color:var(--accent);color:#FFF9F0}")
         .append("section{background:var(--paper);border:1px solid var(--line);border-radius:22px;")
         .append("padding:20px 18px;margin:14px 0;box-shadow:var(--shadow);scroll-margin-top:64px;position:relative;overflow:hidden}")
         .append("section:before{content:'';position:absolute;left:0;top:0;width:100%;height:3px;")
         .append("background:linear-gradient(90deg,var(--accent),#D8B28F 45%,transparent 85%);opacity:.55}")
         .append("section h1{margin:0 0 6px!important;font-family:'Songti SC','Noto Serif SC',Georgia,serif;")
         .append("font-size:20px;letter-spacing:.01em;display:flex;align-items:center;gap:8px;flex-wrap:wrap}")
         .append(".sub{color:var(--muted);font-size:12.5px;line-height:1.8;margin:0 0 15px;word-break:break-word}")
         .append(".sub b{color:#4A4033;font-weight:600}")
         .append("label{display:block;font-size:10px;letter-spacing:.13em;color:#9A8770;margin:15px 0 6px;text-transform:uppercase}")
         .append("input,select,textarea{width:100%;border:1px solid var(--line);border-radius:13px;background:var(--paper2);")
         .append("color:var(--ink);font-size:15px;padding:12px 13px;outline:none;transition:border-color .18s,box-shadow .18s;font-family:inherit}")
         .append("input:focus,select:focus,textarea:focus{border-color:#C98B64;box-shadow:0 0 0 4px rgba(180,95,60,.10);background:#FFFDF8}")
         .append("textarea{font-family:ui-monospace,SFMono-Regular,Menlo,monospace;font-size:11.5px;line-height:1.55;min-height:120px;resize:vertical}")
         .append("button{width:100%;min-height:46px;margin-top:16px;border:0;border-radius:13px;")
         .append("background:linear-gradient(180deg,#BE6B48,#A95435);color:#FFF9F1;font-size:14px;letter-spacing:.04em;")
         .append("font-weight:600;box-shadow:0 10px 22px rgba(169,84,53,.18);transition:transform .12s}")
         .append("button:active{transform:translateY(1px)}")
         .append("form+form{margin-top:10px}")
         .append(".row{display:flex;align-items:center;gap:8px;background:var(--paper2);border:1px solid var(--line);")
         .append("border-radius:14px;padding:10px 11px;margin-bottom:8px}")
         .append(".chip{flex:1;min-width:0;color:#746655;font-size:13.5px;text-decoration:none;")
         .append("white-space:nowrap;overflow:hidden;text-overflow:ellipsis}")
         .append(".chip.on{color:var(--accent);font-weight:600}")
         .append(".pos{white-space:nowrap;flex:none;color:#A08A70;font-size:11px;margin-right:2px}")
         .append(".mini{flex:none;width:30px;height:30px;line-height:29px;text-align:center;border-radius:9px;")
         .append("background:#F1E5D3;color:#6C5B47;text-decoration:none;font-size:14px;border:1px solid rgba(228,213,190,.8)}")
         .append(".hint{margin-top:10px;color:#9A8770;font-size:11.5px;line-height:1.75}")
         .append(".tag{font-size:10px;color:var(--accent);border:1px solid rgba(180,95,60,.28);border-radius:999px;")
         .append("padding:2px 7px;vertical-align:middle;margin-left:6px;letter-spacing:.05em}")
         .append("code{background:#F0E4D2;border:1px solid var(--line);padding:1px 5px;border-radius:6px;font-size:11px}")
         .append(".foot{margin:26px 4px 0;color:#9A8770;font-size:11.5px;line-height:1.9;text-align:center}")
         .append(".foot a{color:var(--accent);text-decoration:underline;text-underline-offset:3px}")
         .append(".searchbar{display:flex;gap:8px;margin:0}")
         .append(".searchbar input{flex:1;min-width:0}")
         .append(".searchbar button{width:auto;min-width:82px;margin:0;padding:0 18px;flex:none}")
         .append(".banner{background:var(--paper);border:1px solid var(--line);border-left:3px solid var(--accent);")
         .append("border-radius:12px;padding:13px 14px;font-size:13px;margin:14px 0;color:#5C4E3E}")
         .append(".sec{font-size:10px;letter-spacing:.14em;color:#9A8770;text-transform:uppercase;margin:20px 2px 9px}")
         .append("a.item{display:flex;justify-content:space-between;align-items:center;gap:12px;padding:14px 15px;")
         .append("margin-bottom:8px;background:var(--paper);border-radius:14px;border:1px solid var(--line);")
         .append("text-decoration:none;color:var(--ink);font-size:15px}")
         .append("a.item.cur{border-color:#C98B64;color:var(--accent)}")
         .append(".tag2{color:#A08A70;font-size:11px}.tick{color:var(--accent);font-size:12px}")
         .append(".chips{display:flex;flex-wrap:wrap;gap:8px}")
         .append(".chips .chip{flex:none;padding:9px 13px;border-radius:999px;background:rgba(255,251,243,.8);")
         .append("border:1px solid var(--line);color:#6C5B47;font-size:13px}")
         .append(".ok{background:#EDF3E7;color:#47613F;padding:11px 13px;border-radius:12px;font-size:12.5px;")
         .append("margin-bottom:12px;border:1px solid #D8E3CE}")
         .append(".warn{background:#FBF0DF;color:#8A5A1E;padding:11px 13px;border-radius:12px;font-size:12.5px;")
         .append("margin-bottom:12px;border:1px solid #EEDCC2}")
         .append("h2{font-size:12px;letter-spacing:.05em;color:#7D6C58;margin:20px 0 7px;font-weight:600}")
         .append("textarea[readonly]{min-height:130px;height:130px}")
         .append("@media(max-width:520px){.wrap{padding:20px 14px 44px}section{padding:17px 14px;border-radius:19px}")
         .append(".tabs{margin:0 -14px;padding-left:14px;padding-right:14px}.display{font-size:36px}}")
         .append("@media(prefers-reduced-motion:reduce){html{scroll-behavior:auto}*{transition:none!important}}");
        return c.toString();
    }

    private String settingsPage() {
        String key = hook == null ? "" : hook.qweatherKey();
        String host = hook == null ? "" : hook.qweatherHost();
        StringBuilder sb = new StringBuilder();
        sb.append("<!doctype html><html lang=\"zh-CN\"><head><meta charset=\"utf-8\">")
          .append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
          .append("<meta name=\"theme-color\" content=\"#F2E7D5\">")
          .append("<title>桌面软件 · 控制台</title><style>").append(consoleCss())
          .append("</style></head><body><div class=\"wrap\">");
        sb.append("<header class=\"hero\">")
          .append("<div class=\"brandline\"><div class=\"brand\">桌面软件 <span class=\"eave\">EAVE</span></div>")
          .append("<div class=\"local\"><span class=\"dot\"></span>本机 · 局域网</div></div>")
          .append("<h1 class=\"display\">控制台</h1>")
          .append("<p class=\"lead\">把桌面、音乐和语音，调成你喜欢的样子。所有设置只留在这块屏幕里。</p>")
          .append("<div class=\"rule\"></div></header>");
        sb.append("<nav class=\"tabs\">")
          .append("<a href=\"#s0\">天气</a>")
          .append("<a href=\"#s1\">卡片</a>")
          .append("<a href=\"#s2\">关于</a>")
          .append("<a href=\"#s3\">音乐</a>")
          .append("<a href=\"#s4\">JWT</a>")
          .append("<a href=\"#s5\">暗屏</a>")
          .append("<a href=\"#s6\">语音</a>")
          .append("<a href=\"#s7\">AI</a>")
          .append("<a href=\"#s8\">背景</a>")
          .append("</nav>");

        // 和风天气
        sb.append("<section id=\"s0\">")
          .append("<h1>和风天气 API</h1>")
          .append("<div class=\"sub\">在 dev.qweather.com 申请 Key 与 API Host。")
          .append("<b>用 JWT 时必须填 API Host</b>（账号专属，形如 abcdef.re.qweatherapi.com）。")
          .append("留空则继续用中国天气网 / Open-Meteo。</div>")
          .append("<form action=\"/save\" method=\"get\">")
          .append("<label>API KEY</label><input name=\"key\" value=\"").append(escapeAttr(key))
          .append("\" placeholder=\"例如 0123456789abcdef0123456789abcdef\">")
          .append("<label>API HOST（可选，新账号形如 abcdef.re.qweatherapi.com）</label>")
          .append("<input name=\"host\" value=\"").append(escapeAttr(host))
          .append("\" placeholder=\"默认 devapi.qweather.com\">")
          .append("<button type=\"submit\">保存</button></form>")
          .append("</section>");

        sb.append("<section id=\"s1\">").append(cardsSection()).append("</section>");
        sb.append("<section id=\"s2\">").append(aboutSection()).append("</section>");
        sb.append("<section id=\"s3\">").append(musicSection()).append("</section>");
        sb.append("<section id=\"s4\">").append(jwtSection()).append("</section>");
        sb.append("<section id=\"s5\">").append(dimSection()).append("</section>");
        sb.append("<section id=\"s6\">").append(wakeSection()).append(doubaoSection()).append("</section>");
        sb.append("<section id=\"s7\">").append(dsSection()).append("</section>");
        sb.append("<section id=\"s8\">").append(backgroundSection()).append("</section>");

        sb.append("<div class=\"foot\">Key 只保存在这块屏幕的本地配置里，不会上传到别处。")
          .append("<br><a href=\"/\">← 回到城市选择</a></div>")
          .append("</div></body></html>");
        return sb.toString();
    }

    private static String pem(String type, byte[] der) {
        String b64 = android.util.Base64.encodeToString(der,
                android.util.Base64.NO_WRAP);
        StringBuilder sb = new StringBuilder();
        sb.append("-----BEGIN ").append(type).append("-----\n");
        for (int i = 0; i < b64.length(); i += 64) {
            sb.append(b64, i, Math.min(b64.length(), i + 64)).append("\n");
        }
        sb.append("-----END ").append(type).append("-----");
        return sb.toString();
    }

    /** 生成密钥后的展示页：公钥复制到和风控制台，私钥已存本机。 */
    private String keyPage(String pubPem, String privPem, boolean credsReady) {
        StringBuilder sb = new StringBuilder();
        sb.append("<!doctype html><html lang=\"zh-CN\"><head><meta charset=\"utf-8\">")
          .append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
          .append("<meta name=\"theme-color\" content=\"#F2E7D5\">")
          .append("<title>桌面软件 · 已生成密钥</title><style>").append(consoleCss())
          .append("</style></head><body><div class=\"wrap\">")
          .append("<header class=\"hero\"><div class=\"brandline\"><div class=\"brand\">桌面软件 <span class=\"eave\">EAVE</span></div>")
          .append("<div class=\"local\"><span class=\"dot\"></span>本机 · 局域网</div></div>")
          .append("<h1 class=\"display\">密钥已生成</h1>")
          .append("<p class=\"lead\">私钥已经存到本机，公钥需要复制到和风控制台。</p>")
          .append("<div class=\"rule\"></div></header>");
        if (credsReady) {
            sb.append("<div class=\"ok\">iss / sub / kid 已一起保存，状态：JWT 已启用。</div>");
        } else {
            sb.append("<div class=\"warn\">iss / sub / kid 还没填，先去设置页补上，JWT 才会生效。</div>");
        }
        sb.append("<h2>① 公钥（复制到和风控制台 → 项目管理 → 添加凭据 → JWT）</h2>")
          .append("<textarea readonly onclick=\"this.select()\">").append(escapeAttr(pubPem)).append("</textarea>")
          .append("<h2>② 私钥（只在本机，建议自己备份一份）</h2>")
          .append("<textarea readonly onclick=\"this.select()\">").append(escapeAttr(privPem)).append("</textarea>")
          .append("<div class=\"hint\">私钥不会上传到任何地方；丢了就重新生成一对，再到控制台换公钥。</div>")
          .append("<div class=\"foot\"><a href=\"/settings\">← 回到控制台</a></div>")
          .append("</div></body></html>");
        return sb.toString();
    }

    /** 卡片顺序操作：返回提示文案。 */
    private String handleCards(String id, String act) {
        if (ctx == null) return "保存失败";
        String cur = Settings.getString(ctx, Settings.KEY_CARDS, Settings.DEFAULT_CARDS);
        java.util.List<String> order = new java.util.ArrayList<String>();
        for (String p : cur.split(",")) if (!p.trim().isEmpty()) order.add(p.trim());
        String[] all = {"footprint", "weather", "quick", "media", "pill"};
        for (String a : all) if (!order.contains(a)) { /* 未启用的先不在这里加 */ }
        if ("toggle".equals(act)) {
            if (order.contains(id)) order.remove(id);
            else order.add(id);
        } else if ("up".equals(act) || "down".equals(act)) {
            int i = order.indexOf(id);
            if (i >= 0) {
                int j = "up".equals(act) ? i - 1 : i + 1;
                if (j >= 0 && j < order.size()) {
                    String tmp = order.get(i);
                    order.set(i, order.get(j));
                    order.set(j, tmp);
                }
            }
        }
        StringBuilder sb = new StringBuilder();
        for (String p : order) {
            if (sb.length() > 0) sb.append(',');
            sb.append(p);
        }
        Settings.setString(ctx, Settings.KEY_CARDS, sb.toString());
        return "卡片已更新：" + sb.toString();
    }

    private static final String[][] CARD_NAMES = {
            {"footprint", "足迹"},
            {"weather", "天气"},
            {"quick", "Quick"},
            {"media", "播放条"},
            {"pill", "问小布"},
    };

    /** 桌面卡片：开关 + 顺序。 */
    private String cardsSection() {
        String cur = ctx == null ? Settings.DEFAULT_CARDS
                : Settings.getString(ctx, Settings.KEY_CARDS, Settings.DEFAULT_CARDS);
        java.util.List<String> order = new java.util.ArrayList<String>();
        for (String p : cur.split(",")) if (!p.trim().isEmpty()) order.add(p.trim());

        StringBuilder sb = new StringBuilder();
        sb.append("<h1 style=\"margin-top:30px\">桌面卡片</h1>")
          .append("<div class=\"sub\">勾选显示，↑↓ 调整顺序。当前顺序：<b>")
          .append(escape(cur.replace(",", " · "))).append("</b></div>");
        for (String[] c : CARD_NAMES) {
            boolean on = order.contains(c[0]);
            int pos = order.indexOf(c[0]);
            sb.append("<div class=\"row\">")
              .append("<a class=\"chip").append(on ? " on" : "").append("\" href=\"/cards?act=toggle&id=")
              .append(c[0]).append("\">").append(on ? "● " : "○ ").append(c[1]).append("</a>")
              .append("<span class=\"pos\">").append(on ? ("第 " + (pos + 1) + " 位") : "未显示").append("</span>")
              .append("<a class=\"mini\" href=\"/cards?act=up&id=").append(c[0]).append("\">↑</a>")
              .append("<a class=\"mini\" href=\"/cards?act=down&id=").append(c[0]).append("\">↓</a>")
              .append("</div>");
        }
        return sb.toString();
    }

    /** 音乐：一次几首 / 自动续歌 / 夜间音量。 */
    private String musicSection() {
        int count = Settings.getInt(ctx, Settings.KEY_MUSIC_COUNT, 6);
        boolean auto = Settings.getBool(ctx, Settings.KEY_MUSIC_AUTO_QUEUE, true);
        boolean night = Settings.getBool(ctx, Settings.KEY_MUSIC_NIGHT_VOL, false);
        int level = Settings.getInt(ctx, Settings.KEY_MUSIC_NIGHT_VOLUME, 4);
        String start = ctx == null ? Settings.DEFAULT_HOME_NIGHT_START : NightMode.start(ctx);
        String end = ctx == null ? Settings.DEFAULT_HOME_NIGHT_END : NightMode.end(ctx);
        return "<h1 style=\"margin-top:30px\">音乐</h1>"
                + "<div class=\"sub\">点歌时一次往歌单里放几首，以及夜里自动把音量压低。</div>"
                + "<form action=\"/music\" method=\"get\">"
                + "<label>一次点歌几首（1-12）</label>"
                + "<input name=\"count\" type=\"number\" min=\"1\" max=\"12\" value=\"" + count + "\">"
                + "<label>后台自动续歌（歌单剩 2 首时自动补）</label>"
                + "<select name=\"autoqueue\"><option value=\"1\"" + (auto ? " selected" : "")
                + ">开启</option><option value=\"0\"" + (!auto ? " selected" : "") + ">关闭</option></select>"
                + "<label>夜间自动音量</label>"
                + "<select name=\"nightvol\"><option value=\"1\"" + (night ? " selected" : "")
                + ">开启</option><option value=\"0\"" + (!night ? " selected" : "") + ">关闭</option></select>"
                + "<label>夜间音量档位（0-15）</label>"
                + "<input name=\"level\" type=\"number\" min=\"0\" max=\"15\" value=\"" + level + "\">"
                + "<label>夜间开始 / 结束</label>"
                + "<input name=\"start\" value=\"" + escapeAttr(start) + "\" placeholder=\"22:00\">"
                + "<input name=\"end\" value=\"" + escapeAttr(end) + "\" placeholder=\"07:00\">"
                + "<button type=\"submit\">保存音乐设置</button></form>";
    }

    /** 关于：版本、配置摘要、恢复默认。 */
    private String aboutSection() {
        String ver = hook == null ? "-" : hook.versionName();
        String cards = ctx == null ? Settings.DEFAULT_CARDS
                : Settings.getString(ctx, Settings.KEY_CARDS, Settings.DEFAULT_CARDS);
        StringBuilder sb = new StringBuilder();
        sb.append("<h1 style=\"margin-top:30px\">关于</h1>")
          .append("<div class=\"sub\">桌面软件 EAVE v").append(escape(ver))
          .append(" · 小布语音助手 · 本机配置，不上传。</div>")
          .append("<div class=\"row\"><span class=\"chip on\">配置摘要</span>")
          .append("<span class=\"pos\">").append(escape(cards.replace(",", " · "))).append("</span></div>")
          .append("<div class=\"row\"><a class=\"chip\" href=\"/reset?what=cards\">恢复默认卡片顺序</a></div>")
          .append("<div class=\"row\"><a class=\"chip\" href=\"/reset?what=music\">恢复默认音乐设置</a></div>")
          .append("<div class=\"row\"><a class=\"chip\" href=\"/reset?what=prefs\">清空学到的偏好</a></div>")
          .append("<div class=\"hint\">清空偏好只会删掉蒸馏出来的 6 条习惯，不影响对话记录。</div>");
        return sb.toString();
    }

    /** 和风 JWT（Ed25519 签名）。 */
    private String jwtSection() {
        String iss = hook == null ? "" : hook.qwJwtIss();
        String sub = hook == null ? "" : hook.qwJwtSub();
        String kid = hook == null ? "" : hook.qwJwtKid();
        String key = hook == null ? "" : hook.qwJwtKey();
        boolean ready = !iss.isEmpty() && !sub.isEmpty() && !kid.isEmpty() && !key.isEmpty();
        return "<h1 style=\"margin-top:30px\">和风 JWT <span class=\"tag\">推荐</span></h1>"
                + "<div class=\"sub\">填齐下面四项后改用 JWT 签名认证（不限次数）。"
                + "留空则继续用上面的 API Key（2027-02-01 起限 1000 次/天，我们约 150 次/天）。"
                + "<br><b>当前状态：" + (ready ? "JWT 已启用" : "未启用，使用 API Key") + "</b></div>"
                + "<form action=\"/save_qwjwt\" method=\"get\">"
                + "<label>开发者 ID / iss</label>"
                + "<input name=\"iss\" value=\"" + escapeAttr(iss) + "\" placeholder=\"Q123456789（控制台-设置）\">"
                + "<label>项目 ID / sub</label>"
                + "<input name=\"sub\" value=\"" + escapeAttr(sub) + "\" placeholder=\"控制台-项目管理里的项目 ID\">"
                + "<label>凭据 ID / kid</label>"
                + "<input name=\"kid\" value=\"" + escapeAttr(kid) + "\" placeholder=\"创建 JWT 凭据时生成\">"
                + "<label>Ed25519 私钥 / PEM</label>"
                + "<textarea name=\"key\" rows=\"6\" placeholder=\"-----BEGIN PRIVATE KEY-----\">"
                + escapeAttr(key) + "</textarea>"
                + "<div class=\"hint\">JWT 请求同样需要上面的 <b>API Host</b>；"
                + "只用 JWT 不填 Host 会 401，天气会退回中国天气网。"
                + "私钥只用于本机签名，不会上传；"
                + "用 <code>openssl genpkey -algorithm ED25519</code> 生成，公钥传到和风控制台。</div>"
                + "<button type=\"submit\">保存 JWT 配置</button></form>"
                + "<form action=\"/gen_qwjwt\" method=\"get\">"
                + "<input type=\"hidden\" name=\"iss\" value=\"" + escapeAttr(iss) + "\">"
                + "<input type=\"hidden\" name=\"sub\" value=\"" + escapeAttr(sub) + "\">"
                + "<input type=\"hidden\" name=\"kid\" value=\"" + escapeAttr(kid) + "\">"
                + "<button type=\"submit\" style=\"background:#17181A\">生成一对 Ed25519 密钥（推荐）</button>"
                + "<div class=\"hint\">点了会生成新密钥并保存私钥，然后显示公钥供你复制到和风控制台。</div></form>";
    }

    /** 待机变暗设置。 */
    private String dimSection() {
        int sec = hook == null ? 300 : hook.dimSeconds();
        return "<h1 style=\"margin-top:28px\">待机变暗</h1>"
                + "<div class=\"sub\">多久没操作后把屏幕压暗（默认 300 秒，0 = 关闭）。</div>"
                + "<form action=\"/save_dim\" method=\"get\">"
                + "<label>秒数</label><input name=\"sec\" value=\"" + sec + "\">"
                + "<button type=\"submit\">保存</button></form>";
    }

    /** 豆包（ASR + TTS）配置段落。 */
    private String doubaoSection() {
        String key = hook == null ? "" : hook.doubaoKey();
        String appId = hook == null ? "" : hook.doubaoAppId();
        String voice = hook == null ? "" : hook.ttsVoice();
        String asr = hook == null ? "" : hook.asrResource();
        return "<h1 style=\"margin-top:28px\">豆包（语音）</h1>"
                + "<div class=\"sub\">ASR 和 TTS 共用同一套凭据。</div>"
                + "<form action=\"/save_db\" method=\"get\">"
                + "<label>App ID（旧版控制台才填）</label><input name=\"appid\" value=\""
                + escapeAttr(appId) + "\" placeholder=\"留空表示用新版 API Key\">"
                + "<label>API KEY / Access Token</label><input name=\"key\" value=\"" + escapeAttr(key)
                + "\" placeholder=\"新版填 API Key，旧版填 Access Token\">"
                + "<label>TTS 音色</label><input name=\"voice\" value=\"" + escapeAttr(voice)
                + "\" placeholder=\"zh_female_vv_uranus_bigtts\">"
                + "<label>ASR 资源 ID</label><input name=\"asr\" value=\"" + escapeAttr(asr)
                + "\" placeholder=\"volc.seedasr.sauc.duration\">"
                + "<button type=\"submit\">保存豆包配置</button></form>";
    }

    /** DeepSeek 配置段落。 */
    private String dsSection() {
        String key = hook == null ? "" : hook.deepseekKey();
        String base = hook == null ? "" : hook.deepseekBase();
        StringBuilder sb = new StringBuilder();
        sb.append("<h1 style=\"margin-top:28px\">DeepSeek API</h1>")
          .append("<div class=\"sub\">对话和卡片都走这里；留空则用内置 Key。</div>")
          .append("<form action=\"/save_ds\" method=\"get\">")
          .append("<label>API KEY</label><input name=\"key\" value=\"").append(escapeAttr(key))
          .append("\" placeholder=\"sk-...\">")
          .append("<label>BASE URL（可选）</label>")
          .append("<input name=\"base\" value=\"").append(escapeAttr(base))
          .append("\" placeholder=\"https://api.deepseek.com\">")
          .append("<button type=\"submit\">保存 DeepSeek 配置</button></form>");
        return sb.toString();
    }

    private String page(String banner, List<String[]> results) {
        return page(banner, results, "");
    }

    private String page(String banner, List<String[]> results, String q) {
        String cur = hook == null ? "" : hook.currentCityName();
        StringBuilder sb = new StringBuilder();
        sb.append("<!doctype html><html lang=\"zh-CN\"><head><meta charset=\"utf-8\">")
          .append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
          .append("<meta name=\"theme-color\" content=\"#F2E7D5\">")
          .append("<title>桌面软件 · 配置</title><style>").append(consoleCss())
          .append("</style></head><body><div class=\"wrap\">");
        sb.append("<header class=\"hero\">")
          .append("<div class=\"brandline\"><div class=\"brand\">桌面软件 <span class=\"eave\">EAVE</span></div>")
          .append("<div class=\"local\"><span class=\"dot\"></span>本机 · 局域网</div></div>")
          .append("<h1 class=\"display\">屏幕配置</h1>")
          .append("<p class=\"lead\">先选一个城市。天气、问候和时钟都会跟着它走。</p>")
          .append("<div class=\"rule\"></div></header>");
        sb.append("<form class=\"searchbar\" action=\"/search\" method=\"get\">")
          .append("<input name=\"q\" placeholder=\"搜索城市，如 杭州\" value=\"")
          .append(escapeAttr(q)).append("\" autocomplete=\"off\">")
          .append("<button type=\"submit\">搜索</button></form>");
        sb.append("<div class=\"sec\">当前城市</div><div class=\"banner\">").append(escape(cur))
          .append("<span style=\"float:right;color:#A08A70;font-size:11px\">已生效</span></div>");
        if (banner != null && !banner.isEmpty()) {
            sb.append("<div class=\"banner\">").append(banner).append("</div>");
        }
        if (results != null) {
            if (results.isEmpty()) {
                sb.append("<div class=\"banner\">没找到这个城市，换个写法试试（比如只写城市名）。</div>");
            } else {
                sb.append("<div class=\"sec\">选择城市</div>");
                for (String[] r : results) {
                    boolean on = r[0].equals(cur);
                    sb.append("<a class=\"item").append(on ? " cur" : "").append("\" href=\"/set?name=")
                      .append(URLEncoder.encode(r[0]))
                      .append("&code=").append(URLEncoder.encode(r[1]))
                      .append("&lat=").append(r[2])
                      .append("&lon=").append(r[3]).append("\">")
                      .append(escape(r[0]))
                      .append(on ? "<span class=\"tick\">当前</span>"
                              : "<span class=\"tag\">" + escape(r[4]) + "</span>")
                      .append("</a>");
                }
            }
        } else {
            sb.append("<div class=\"sec\">常用城市</div><div class=\"chips\">");
            for (int i = 0; i < 10 && i < PRESET.length; i++) {
                String[] c = PRESET[i];
                sb.append("<a class=\"chip\" href=\"/set?name=").append(URLEncoder.encode(c[0]))
                  .append("&code=").append(URLEncoder.encode(c[1]))
                  .append("&lat=").append(c[2]).append("&lon=").append(c[3]).append("\">")
                  .append(escape(c[0])).append("</a>");
            }
            sb.append("</div>");
        }
        sb.append("<div class=\"foot\">点一下城市立即生效，页面可以关掉。<br>")
          .append("配好和风天气 Key 后，天气和城市搜索都优先用它。<br>")
          .append("<a href=\"/settings\" style=\"color:var(--accent);text-decoration:underline;text-underline-offset:3px\">和风天气 API 设置</a>")
          .append("</div></div></body></html>");
        return sb.toString();
    }

    private static String escape(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String escapeAttr(String s) {
        return escape(s).replace("\"", "&quot;");
    }

    /** 取本机局域网 IPv4（优先 192.168/10./172.16-31）。 */
    public static String localIpAddress() {
        try {
            java.util.Enumeration<java.net.NetworkInterface> en =
                    java.net.NetworkInterface.getNetworkInterfaces();
            String fallback = null;
            while (en != null && en.hasMoreElements()) {
                java.net.NetworkInterface ni = en.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                java.util.Enumeration<java.net.InetAddress> adds = ni.getInetAddresses();
                while (adds.hasMoreElements()) {
                    java.net.InetAddress a = adds.nextElement();
                    if (a.isLoopbackAddress() || !(a instanceof java.net.Inet4Address)) continue;
                    String ip = a.getHostAddress();
                    if (ip == null) continue;
                    if (ip.startsWith("192.168.") || ip.startsWith("10.")
                            || ip.startsWith("172.")) {
                        return ip;
                    }
                    if (fallback == null) fallback = ip;
                }
            }
            return fallback;
        } catch (Exception e) {
            Log.w(TAG, "ip failed", e);
            return null;
        }
    }

    static String url(String ip, int port) {
        return String.format(Locale.US, "http://%s:%d/", ip, port);
    }
}
