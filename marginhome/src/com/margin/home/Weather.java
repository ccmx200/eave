package com.margin.home;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.Locale;

/**
 * 天气数据，三级回退：
 *   1) 和风天气 QWeather（配置了 API Key 时；支持任意城市名、数据最全）
 *   2) 中国天气网 itboy（有 city code 时；含湿度/空气/风力）
 *   3) Open-Meteo（任意经纬度兜底）
 */
public class Weather {

    private static final String CN_BASE = "http://t.weather.itboy.net/api/weather/city/";
    private static final String OM_URL =
            "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f"
                    + "&current_weather=true&daily=temperature_2m_max,temperature_2m_min,weathercode"
                    + "&forecast_days=3&timezone=Asia%%2FShanghai";
    private static final String QW_GEO_DEFAULT = "https://geoapi.qweather.com";

    /** 可在首页/扫码页切换；配置由 MainActivity 持久化。 */
    private String cityCode = "101070501";
    private double lat = 41.2940;
    private double lon = 123.7650;

    private String qwKey = "";
    /** 由 MainActivity 注入，用来读 JWT 配置。 */
    public static android.content.Context appCtx;
    private String qwHost = "https://devapi.qweather.com";

    public volatile String temp = "--°";
    public volatile String desc = "--";
    public volatile String city = "本溪";
    public volatile int code = -1;
    public volatile long updatedAt = 0L;
    public volatile String humidity = "";
    public volatile String wind = "";
    public volatile String quality = "";
    public volatile String notice = "";
    public volatile String source = "";
    public volatile boolean offline = false;
    /** 生活化字段（和风有就填，没有留空，不阻塞主天气）。 */
    public volatile String feelsLike = "";
    public volatile String precip = "";
    public volatile String visibility = "";
    public volatile String pressure = "";
    public volatile String cloud = "";
    public volatile String dew = "";
    public volatile String uvToday = "";
    public volatile String popToday = "";
    public volatile String precipToday = "";
    public volatile String precipTomorrow = "";
    public final String[] dayText = new String[]{"", "", ""};
    public volatile String sunrise = "";
    public volatile String sunset = "";
    public volatile String airAqi = "";
    public volatile String airCategory = "";
    public volatile String airPrimary = "";

    public final float[] dayMin = new float[]{0, 0, 0};
    public final float[] dayMax = new float[]{0, 0, 0};
    public final int[] dayCode = new int[]{-1, -1, -1};
    public final String[] dayName = new String[]{"--", "--", "--"};

    public void setCity(String code, String name, double lat, double lon) {
        // 空 code 表示没有中国天气网编号，跳过 itboy
        cityCode = code == null ? "" : code;
        if (name != null && !name.isEmpty()) city = name;
        this.lat = lat;
        this.lon = lon;
        updatedAt = 0L;
    }

    public void setQWeather(String key, String host) {
        qwKey = key == null ? "" : key.trim();
        if (host != null && !host.trim().isEmpty()) {
            String h = host.trim();
            if (!h.startsWith("http")) h = "https://" + h;
            while (h.endsWith("/")) h = h.substring(0, h.length() - 1);
            qwHost = h;
        }
    }

    public boolean hasQWeather() {
        if (!qwKey.isEmpty()) return true;
        // JWT 也必须有一个 API Host（账号专属），否则请求会 401
        return QWeatherJwt.configured(appCtx) && !qwHost.isEmpty();
    }

    public boolean refresh() {
        if (hasQWeather() && refreshQWeather()) {
            offline = false;
            return true;
        }
        if (refreshCn()) {
            offline = false;
            return true;
        }
        if (refreshOpenMeteo()) {
            offline = false;
            return true;
        }
        offline = true;
        return false;
    }

    // ---------------- 和风天气 ----------------

    private boolean refreshQWeather() {
        try {
            String loc = String.format(Locale.US, "%.2f,%.2f", lon, lat);
            JSONObject now = qwGet(qwHost + "/v7/weather/now?lang=zh&location="
                    + URLEncoder.encode(loc, "UTF-8"));
            if (now == null) return false;
            JSONObject n = now.optJSONObject("now");
            if (n == null) return false;
            String t = n.optString("temp", "");
            if (!t.isEmpty()) temp = roundTemp(t);
            String text = n.optString("text", "");
            if (!text.isEmpty()) desc = text;
            code = qwCodeOf(n.optString("icon", ""));
            String hum = n.optString("humidity", "");
            humidity = hum.isEmpty() ? "" : hum + "%";
            String wd = n.optString("windDir", "");
            String ws = n.optString("windScale", "");
            wind = wd.isEmpty() ? "" : (ws.isEmpty() ? wd : wd + ws + "级");
            feelsLike = n.optString("feelsLike", "");
            precip = n.optString("precip", "");
            visibility = n.optString("vis", "");
            pressure = n.optString("pressure", "");
            cloud = n.optString("cloud", "");
            dew = n.optString("dew", "");
            quality = "";
            notice = "";

            JSONObject fc = qwGet(qwHost + "/v7/weather/3d?lang=zh&location="
                    + URLEncoder.encode(loc, "UTF-8"));
            if (fc != null) {
                JSONArray daily = fc.optJSONArray("daily");
                if (daily != null) {
                    for (int i = 0; i < 3 && i < daily.length(); i++) {
                        JSONObject d = daily.optJSONObject(i);
                        if (d == null) continue;
                        dayMax[i] = parseTemp(d.optString("tempMax", ""));
                        dayMin[i] = parseTemp(d.optString("tempMin", ""));
                        dayCode[i] = qwCodeOf(d.optString("iconDay", ""));
                        dayName[i] = i == 0 ? "今天" : i == 1 ? "明天" : "后天";
                        if (i == 0) {
                            uvToday = d.optString("uvIndex", "");
                            popToday = d.optString("pop", "");
                            precipToday = d.optString("precip", "");
                            sunrise = d.optString("sunrise", "");
                            sunset = d.optString("sunset", "");
                        } else if (i == 1) {
                            precipTomorrow = d.optString("precip", "");
                        }
                        dayText[i] = d.optString("textDay", "");
                    }
                }
            }
            // 空气质量单独接口；免费账号没有权限时静默跳过
            try {
                JSONObject air = qwGet(qwHost + "/v7/air/now?lang=zh&location="
                        + URLEncoder.encode(loc, "UTF-8"));
                JSONObject a = air == null ? null : air.optJSONObject("now");
                if (a != null) {
                    airAqi = a.optString("aqi", "");
                    airCategory = a.optString("category", "");
                    airPrimary = a.optString("primary", "");
                }
            } catch (Throwable ignored) { }
            source = "和风天气";
            updatedAt = System.currentTimeMillis();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** 和风请求：有 JWT 用 Bearer，否则用 X-QW-Api-Key（都不把 key 放 URL 里）。 */
    private JSONObject qwGet(String url) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(6000);
            conn.setRequestProperty("User-Agent", "MarginHome/3.0");
            String bearer = QWeatherJwt.authorization(appCtx);
            if (bearer != null) {
                conn.setRequestProperty("Authorization", bearer);
            } else if (qwKey != null && !qwKey.isEmpty()) {
                conn.setRequestProperty("X-QW-Api-Key", qwKey);
            }
            StringBuilder sb = new StringBuilder();
            BufferedReader r = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
            r.close();
            JSONObject o = new JSONObject(sb.toString());
            return "200".equals(o.optString("code", "")) ? o : null;
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** 和风图标码 → 本面板的天气码。 */
    private static int qwCodeOf(String icon) {
        int i;
        try { i = Integer.parseInt(icon); } catch (Exception e) { return -1; }
        if (i == 100 || i == 150) return 0;                 // 晴
        if (i >= 101 && i <= 104) return 2;                 // 多云
        if (i >= 151 && i <= 154) return 2;                 // 夜间多云
        if (i == 300 || i == 301 || i == 350) return 61;    // 阵雨
        if (i >= 302 && i <= 304) return 95;                // 雷阵雨
        if (i >= 305 && i <= 312) return 63;                // 各种雨
        if (i >= 313 && i <= 318) return 75;                // 冻雨/雪
        if (i >= 400 && i <= 407) return 71;                // 雪
        if (i >= 408 && i <= 410) return 75;                // 暴雪
        if (i >= 500 && i <= 502) return 45;                // 雾霾
        if (i >= 503 && i <= 508) return 45;                // 沙尘
        return 2;
    }

    // ---------------- 中国天气网 ----------------

    private boolean refreshCn() {
        if (cityCode.isEmpty()) return false;
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(CN_BASE + cityCode).openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(6000);
            conn.setRequestProperty("User-Agent", "MarginHome/3.0");
            StringBuilder sb = new StringBuilder();
            BufferedReader r = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
            r.close();

            JSONObject root = new JSONObject(sb.toString());
            JSONObject data = root.optJSONObject("data");
            if (data == null) return false;

            String wendu = data.optString("wendu", "");
            if (!wendu.isEmpty()) temp = roundTemp(wendu);
            String type = data.optString("type", "");
            if (!type.isEmpty()) {
                desc = type;
                code = codeOf(type);
            }

            JSONObject cityInfo = root.optJSONObject("cityInfo");
            if (cityInfo != null) {
                String cn = cityInfo.optString("city", "");
                if (!cn.isEmpty()) city = cn;
            }

            humidity = data.optString("shidu", "");
            quality = data.optString("quality", "");
            notice = data.optString("notice", "");

            JSONArray forecast = data.optJSONArray("forecast");
            if (forecast != null) {
                for (int i = 0; i < 3 && i < forecast.length(); i++) {
                    JSONObject f = forecast.optJSONObject(i);
                    if (f == null) continue;
                    dayMax[i] = parseTemp(f.optString("high", ""));
                    dayMin[i] = parseTemp(f.optString("low", ""));
                    String t = f.optString("type", "");
                    dayCode[i] = codeOf(t);
                    dayName[i] = i == 0 ? "今天" : i == 1 ? "明天" : f.optString("week", "后天");
                    if (i == 0) {
                        String fx = f.optString("fengxiang", "");
                        String fl = f.optString("fengli", "")
                                .replace("<![CDATA[", "").replace("]]>", "")
                                .replace("<", "").replace(">", "");
                        wind = fx.isEmpty() ? fl : (fl.isEmpty() ? fx : fx + fl);
                    }
                    if (i == 0 && ("--".equals(desc) || desc.isEmpty()) && !t.isEmpty()) {
                        desc = t;
                        code = codeOf(t);
                    }
                }
            }
            source = "中国天气网";
            updatedAt = System.currentTimeMillis();
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    // ---------------- Open-Meteo ----------------

    private boolean refreshOpenMeteo() {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(String.format(Locale.US, OM_URL, lat, lon));
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(6000);
            conn.setRequestProperty("User-Agent", "MarginHome/3.0");
            StringBuilder sb = new StringBuilder();
            BufferedReader r = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
            r.close();
            JSONObject root = new JSONObject(sb.toString());
            JSONObject cw = root.optJSONObject("current_weather");
            if (cw != null) {
                double t = cw.optDouble("temperature", Double.NaN);
                if (!Double.isNaN(t)) temp = String.format(Locale.US, "%d°", Math.round(t));
                code = cw.optInt("weathercode", -1);
                desc = textOf(code);
            }
            JSONObject daily = root.optJSONObject("daily");
            if (daily != null) {
                JSONArray mins = daily.optJSONArray("temperature_2m_min");
                JSONArray maxs = daily.optJSONArray("temperature_2m_max");
                JSONArray codes = daily.optJSONArray("weathercode");
                for (int i = 0; i < 3; i++) {
                    dayMin[i] = mins != null ? (float) mins.optDouble(i, 0) : 0;
                    dayMax[i] = maxs != null ? (float) maxs.optDouble(i, 0) : 0;
                    dayCode[i] = codes != null ? codes.optInt(i, -1) : -1;
                    dayName[i] = i == 0 ? "今天" : i == 1 ? "明天" : "后天";
                }
            }
            humidity = "";
            wind = "";
            quality = "";
            notice = "";
            source = "Open-Meteo";
            updatedAt = System.currentTimeMillis();
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** 地名 → 经纬度（Open-Meteo 地理编码，按人口排序取最像的那个）。 */
    public static double[] geocode(String name) {
        HttpURLConnection conn = null;
        try {
            String url = "https://geocoding-api.open-meteo.com/v1/search?count=5&language=zh"
                    + "&format=json&name=" + URLEncoder.encode(name, "UTF-8");
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);
            conn.setRequestProperty("User-Agent", "MarginHome/3.0");
            StringBuilder sb = new StringBuilder();
            BufferedReader r = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
            r.close();
            JSONArray arr = new JSONObject(sb.toString()).optJSONArray("results");
            if (arr == null || arr.length() == 0) return null;
            JSONObject best = null;
            long bestPop = -1;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                long pop = o.optLong("population", 0);
                if (pop > bestPop) { bestPop = pop; best = o; }
            }
            if (best == null) return null;
            return new double[]{best.optDouble("latitude", 0), best.optDouble("longitude", 0)};
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** 温度统一成整数：`-0.3` → `0°`，避免出现小数点。 */
    public static String roundTemp(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "--°";
        try {
            double d = Double.parseDouble(raw.replaceAll("[^0-9.\\-]", ""));
            return Math.round(d) + "°";
        } catch (Exception e) {
            return raw.contains("°") ? raw : raw + "°";
        }
    }

    private static float parseTemp(String s) {
        try {
            String digits = s.replaceAll("[^0-9\\-]", "");
            return Float.parseFloat(digits);
        } catch (Exception e) {
            return 0;
        }
    }

    public String summary() {
        if (updatedAt == 0L) refresh();
        StringBuilder sb = new StringBuilder();
        sb.append(city).append("当前").append(desc).append(" ").append(temp);
        if (dayMax[0] != 0 || dayMin[0] != 0) {
            sb.append("，今天 ").append(Math.round(dayMin[0])).append("~")
                    .append(Math.round(dayMax[0])).append("°");
        }
        if (dayMax[1] != 0 || dayMin[1] != 0) {
            sb.append("，明天 ").append(Math.round(dayMin[1])).append("~")
                    .append(Math.round(dayMax[1])).append("°");
        }
        return sb.toString();
    }

    /** 给语音助手用的详细天气：体感/湿度/风/降水概率/紫外线/空气质量/日出日落。 */
    public String detailSummary() {
        if (updatedAt == 0L) refresh();
        StringBuilder sb = new StringBuilder();
        sb.append(city).append("当前").append(desc).append(" ").append(temp);
        if (!feelsLike.isEmpty() && !feelsLike.equals(temp.replace("°", ""))) {
            sb.append("，体感").append(feelsLike).append("°");
        }
        if (!humidity.isEmpty()) sb.append("，湿度").append(humidity);
        if (!wind.isEmpty()) sb.append("，").append(wind);
        if (dayMax[0] != 0 || dayMin[0] != 0) {
            sb.append("；今天 ").append(Math.round(dayMin[0])).append("~")
                    .append(Math.round(dayMax[0])).append("°");
        }
        if (dayMax[1] != 0 || dayMin[1] != 0) {
            sb.append("，明天 ").append(Math.round(dayMin[1])).append("~")
                    .append(Math.round(dayMax[1])).append("°");
        }
        if (!popToday.isEmpty()) sb.append("，降水概率").append(popToday).append("%");
        if (!precipToday.isEmpty() && !"0.0".equals(precipToday) && !"0".equals(precipToday)) {
            sb.append("，今天降水量").append(precipToday).append("毫米");
        }
        if (dayText[0] != null && !dayText[0].isEmpty()) sb.append("，白天").append(dayText[0]);
        if (!precipTomorrow.isEmpty() && !"0.0".equals(precipTomorrow) && !"0".equals(precipTomorrow)) {
            sb.append("，明天降水量").append(precipTomorrow).append("毫米");
        }
        if (dayText[1] != null && !dayText[1].isEmpty()) sb.append("，明天白天").append(dayText[1]);
        if (!uvToday.isEmpty()) sb.append("，紫外线指数").append(uvToday);
        if (!airCategory.isEmpty()) {
            sb.append("，空气质量").append(airCategory);
            if (!airAqi.isEmpty()) sb.append("（AQI ").append(airAqi).append("）");
        }
        if (!sunrise.isEmpty() && !sunset.isEmpty()) {
            sb.append("，日出").append(sunrise).append(" 日落").append(sunset);
        }
        if (!visibility.isEmpty()) sb.append("，能见度").append(visibility).append("km");
        return sb.toString();
    }

    private static int codeOf(String text) {
        if (text == null) return -1;
        if (text.contains("雷")) return 95;
        if (text.contains("雪")) return text.contains("大") ? 75 : 71;
        if (text.contains("雨")) {
            if (text.contains("暴") || text.contains("大")) return 65;
            if (text.contains("中")) return 63;
            return 61;
        }
        if (text.contains("雾") || text.contains("霾")) return 45;
        if (text.contains("阴")) return 3;
        if (text.contains("云")) return 2;
        if (text.contains("晴")) return 0;
        return -1;
    }

    private static String textOf(int code) {
        if (code == 0) return "晴";
        if (code <= 2) return "多云";
        if (code == 3) return "阴";
        if (code == 45 || code == 48) return "雾";
        if (code >= 51 && code <= 67) return "小雨";
        if (code >= 71 && code <= 77) return "小雪";
        if (code >= 80 && code <= 82) return "阵雨";
        if (code >= 95) return "雷阵雨";
        return "多云";
    }
}
