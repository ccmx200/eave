package com.margin.home;

import android.content.Context;
import android.util.Base64;
import android.util.Log;

import java.nio.charset.Charset;

/**
 * 和风天气 JWT（EdDSA / Ed25519）签名。
 *
 * 需要四个值（都在和风控制台）：开发者 ID(iss)、项目 ID(sub)、凭据 ID(kid)、Ed25519 私钥。
 * Token 缓存 10 分钟，避免每次请求都签。
 */
public final class QWeatherJwt {

    private static final String TAG = "QWeatherJwt";
    private static final Charset UTF8 = Charset.forName("UTF-8");

    private static String cached;
    private static long cachedAt;
    private static String cacheKeySig;

    private QWeatherJwt() { }

    public static boolean configured(Context c) {
        return !ApiConfig.qwJwtKey(c).isEmpty()
                && !ApiConfig.qwJwtIss(c).isEmpty()
                && !ApiConfig.qwJwtSub(c).isEmpty()
                && !ApiConfig.qwJwtKid(c).isEmpty();
    }

    /** 返回 "Bearer xxx"；没配置或签名失败返回 null。 */
    public static String authorization(Context c) {
        if (!configured(c)) return null;
        String iss = ApiConfig.qwJwtIss(c);
        String sub = ApiConfig.qwJwtSub(c);
        String kid = ApiConfig.qwJwtKid(c);
        String pem = ApiConfig.qwJwtKey(c);

        String sig = iss + "|" + sub + "|" + kid + "|" + pem.hashCode();
        long now = System.currentTimeMillis();
        if (cached != null && sig.equals(cacheKeySig) && now - cachedAt < 10 * 60 * 1000L) {
            return "Bearer " + cached;
        }
        try {
            byte[] seed = Ed25519.seedFromPkcs8(decodePem(pem));
            if (seed == null) return null;
            long iat = now / 1000L - 30;
            long exp = iat + 900;
            String header = "{\"alg\":\"EdDSA\",\"kid\":\"" + kid + "\"}";
            String payload = "{\"iss\":\"" + iss + "\",\"sub\":\"" + sub
                    + "\",\"iat\":" + iat + ",\"exp\":" + exp + "}";
            String h64 = b64(header.getBytes(UTF8));
            String p64 = b64(payload.getBytes(UTF8));
            String data = h64 + "." + p64;
            byte[] signature = Ed25519.sign(seed, data.getBytes(UTF8));
            String token = data + "." + b64(signature);
            cached = token;
            cachedAt = now;
            cacheKeySig = sig;
            return "Bearer " + token;
        } catch (Throwable t) {
            Log.w(TAG, "sign failed", t);
            return null;
        }
    }

    private static String b64(byte[] b) {
        return Base64.encodeToString(b, Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP);
    }

    /** PEM 去掉头尾和换行，按 DER 解。 */
    private static byte[] decodePem(String pem) {
        String body = pem.replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replaceAll("\\s", "");
        return Base64.decode(body, Base64.DEFAULT);
    }
}
