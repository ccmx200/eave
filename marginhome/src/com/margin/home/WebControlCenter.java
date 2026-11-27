package com.margin.home;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.media.AudioManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;

/**
 * WebView 版控制中心（ColorOS 风格）。
 *
 * 原生 ControlService 负责：截屏 + RenderScript 模糊 → 作为背板贴在 WebView 下方；
 * 面板的版式、动画、圆角、图标、滑条全部由 assets/cc 下的 HTML/CSS/JS 渲染。
 *
 * Java ↔ JS 桥：
 *   JS → Java：Eave.ready / closed / close / setVolume / setBrightness /
 *               music / toggle / open / log
 *   Java → JS：CC.update(stateJson) / CC.show() / CC.hide()
 *
 * 面板对象由 ControlService 缓存复用：WebView 只创建一次，开关面板不再重新加载页面。
 */
public class WebControlCenter extends ControlPanel {

    private static final String TAG = "WebCC";
    private static final String URL = "file:///android_asset/cc/index.html";
    private static final int ACCENT = 0xFF0080FF;

    private final Context ctx;
    private final ImageView backdrop;
    private final WebView web;
    private final Handler main = new Handler(Looper.getMainLooper());
    private HandlerThread io;
    private Handler ioHandler;
    private volatile boolean fetching;
    private boolean destroyed;
    private boolean pageReady;
    private boolean opened;
    private boolean pendingShow;
    private boolean closing;
    private boolean webVisible;

    private OnHide onHide;

    private int volume, volumeMax = 100, brightness = 50;
    private String title = "", artist = "", artUrl = "", artData = "";
    private boolean playing;
    private long pos, dur;
    private boolean nightVol, autoQueue, dimOn, assistantOn;
    private String lastPushedArt = null;
    private int tickCount;

    public WebControlCenter(Context c) {
        super(c);
        this.ctx = c;
        setLayoutParams(new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        setVisibility(GONE);

        backdrop = new ImageView(c);
        backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        backdrop.setBackgroundColor(0x8C000000);
        backdrop.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { hide(); }
        });
        addView(backdrop, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        web = new WebView(c);
        web.setBackgroundColor(Color.TRANSPARENT);
        web.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        web.setAlpha(0f);
        web.setVerticalScrollBarEnabled(false);
        web.setHorizontalScrollBarEnabled(false);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.setLongClickable(false);
        web.setFocusable(false);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowFileAccessFromFileURLs(true);
        s.setAllowUniversalAccessFromFileURLs(true);
        s.setBlockNetworkImage(true);
        s.setTextZoom(100);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        web.addJavascriptInterface(new Bridge(), "Eave");
        web.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView v, String url) {
                Log.i(TAG, "page finished");
            }
            @Override public void onReceivedError(WebView v, int code, String desc, String failingUrl) {
                Log.e(TAG, "web error " + code + " " + desc + " " + failingUrl);
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onConsoleMessage(android.webkit.ConsoleMessage m) {
                Log.i(TAG, "js " + m.message() + " @" + m.lineNumber());
                return true;
            }
        });
        addView(web, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        readTiles();
        readLevels();
        web.loadUrl(URL);
    }

    @Override public void setOnHide(OnHide cb) { onHide = cb; }

    // ── 生命周期 ────────────────────────────────────────────────

    @Override public void show() {
        if (opened) return;
        opened = true;
        closing = false;
        setVisibility(VISIBLE);
        backdrop.setAlpha(0f);
        backdrop.animate().alpha(1f).setDuration(180).start();
        startIo();
        readTiles();
        readLevels();
        main.removeCallbacks(tick);
        main.post(tick);
        refreshNowPlaying();
        if (pageReady) {
            showSheet();
            pushState(true);
        } else {
            pendingShow = true;
        }
    }

    @Override public void hide() {
        if (!opened) return;
        opened = false;
        closing = true;
        main.removeCallbacks(tick);
        if (pageReady) {
            eval("CC.hide()");
            main.postDelayed(hideDone, 360);
        } else {
            hideDone.run();
        }
    }

    private final Runnable hideDone = new Runnable() {
        @Override public void run() {
            if (!closing) return;
            closing = false;
            main.removeCallbacks(hideDone);
            setVisibility(GONE);
            stopIo();
            if (onHide != null) onHide.onHide();
        }
    };

    @Override protected void onDetachedFromWindow() {
        main.removeCallbacks(tick);
        super.onDetachedFromWindow();
    }

    /** 由 ControlService 在销毁时调用（真正回收 WebView）。 */
    public void destroyPanel() {
        destroyed = true;
        opened = false;
        main.removeCallbacksAndMessages(null);
        stopIo();
        try { web.removeJavascriptInterface("Eave"); } catch (Throwable ignored) { }
        try { web.stopLoading(); } catch (Throwable ignored) { }
        try { web.loadUrl("about:blank"); } catch (Throwable ignored) { }
        try { web.destroy(); } catch (Throwable ignored) { }
    }

    @Override public void setBackdrop(final Bitmap bm) {
        if (bm == null) return;
        post(new Runnable() {
            @Override public void run() {
                backdrop.setImageBitmap(bm);
                backdrop.setColorFilter(0x26000000);
            }
        });
    }

    private void showSheet() {
        if (!webVisible) {
            webVisible = true;
            web.animate().alpha(1f).setDuration(160).start();
        }
        eval("CC.show()");
    }

    private void startIo() {
        if (io == null) {
            io = new HandlerThread("cc-web-io");
            io.start();
            ioHandler = new Handler(io.getLooper());
        }
        fetching = false;
    }

    private void stopIo() {
        if (io != null) {
            try { io.quitSafely(); } catch (Throwable ignored) { }
            io = null;
            ioHandler = null;
        }
        fetching = false;
    }

    private void eval(String js) {
        if (destroyed) return;
        try { web.evaluateJavascript(js, null); } catch (Throwable t) { Log.w(TAG, "eval fail", t); }
    }

    // ── 状态轮询 ────────────────────────────────────────────────

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!opened) return;
            tickCount++;
            boolean dirty = readLevels();
            if ((tickCount & 1) == 0) dirty = readTiles() || dirty;
            if (dirty) pushState(false);
            if (ioHandler != null && !fetching) fetchNowPlaying();
            main.postDelayed(this, 1000);
        }
    };

    private boolean readLevels() {
        boolean dirty = false;
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                volumeMax = Math.max(1, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
                int v = am.getStreamVolume(AudioManager.STREAM_MUSIC);
                if (v != volume) { volume = v; dirty = true; }
            }
        } catch (Throwable ignored) { }
        try {
            int b = android.provider.Settings.System.getInt(ctx.getContentResolver(),
                    android.provider.Settings.System.SCREEN_BRIGHTNESS, -1);
            if (b >= 0) {
                int pct = Math.round(b * 100f / 255f);
                if (pct != brightness) { brightness = pct; dirty = true; }
            }
        } catch (Throwable ignored) { }
        return dirty;
    }

    private boolean readTiles() {
        boolean nv = Settings.getBool(ctx, Settings.KEY_MUSIC_NIGHT_VOL, false);
        boolean aq = Settings.getBool(ctx, Settings.KEY_MUSIC_AUTO_QUEUE, true);
        boolean dm = Settings.getInt(ctx, "dim_after_sec", 300) > 0;
        boolean as = WakeService.isRunning();
        boolean dirty = nv != nightVol || aq != autoQueue || dm != dimOn || as != assistantOn;
        nightVol = nv; autoQueue = aq; dimOn = dm; assistantOn = as;
        return dirty;
    }

    private void pushState(boolean withArt) {
        if (!pageReady || destroyed) return;
        try {
            JSONObject o = new JSONObject();
            o.put("volume", volume);
            o.put("volumeMax", volumeMax);
            o.put("brightness", brightness);
            JSONObject m = new JSONObject();
            m.put("title", title);
            m.put("artist", artist);
            m.put("playing", playing);
            m.put("pos", pos);
            m.put("dur", dur);
            String art = withArt || !safe(artData).equals(safe(lastPushedArt)) ? artData : null;
            if (art != null) {
                m.put("art", art);
                lastPushedArt = artData;
            }
            o.put("music", m);
            JSONObject t = new JSONObject();
            t.put("nightVol", nightVol);
            t.put("autoQueue", autoQueue);
            t.put("dim", dimOn);
            t.put("assistant", assistantOn);
            o.put("tiles", t);
            eval("CC.update(" + o.toString() + ")");
        } catch (Throwable t) {
            Log.w(TAG, "push state failed", t);
        }
    }

    private static String safe(String s) { return s == null ? "" : s; }

    private void refreshNowPlaying() { fetchNowPlaying(); }

    private void fetchNowPlaying() {
        final Handler h = ioHandler;
        if (h == null || fetching) return;
        fetching = true;
        h.post(new Runnable() {
            @Override public void run() {
                String json = null;
                android.database.Cursor c = null;
                try {
                    c = ctx.getApplicationContext().getContentResolver().query(
                            android.net.Uri.parse(
                                    "content://com.md3music.md3music.tv.nowplaying/now"),
                            null, null, null, null);
                    if (c != null && c.moveToFirst()) json = c.getString(0);
                } catch (Throwable ignored) {
                } finally {
                    if (c != null) try { c.close(); } catch (Throwable ignored) { }
                }
                if (json == null) { fetching = false; return; }
                try {
                    final JSONObject o = new JSONObject(json);
                    final String t = o.optString("title", "");
                    final String a = o.optString("artist", "");
                    final String art = o.optString("art", "");
                    final boolean pl = o.optBoolean("playing", false);
                    final long p = o.optLong("position", 0L);
                    final long d = o.optLong("duration", 0L);
                    if (!art.equals(artUrl)) {
                        artUrl = art;
                        artData = art.isEmpty() ? "" : loadArtData(art);
                    }
                    main.post(new Runnable() {
                        @Override public void run() {
                            title = t;
                            artist = a;
                            playing = pl;
                            pos = p;
                            dur = d;
                            fetching = false;
                            if (opened) pushState(false);
                        }
                    });
                } catch (Throwable t) {
                    fetching = false;
                }
            }
        });
    }

    /** 下载封面 → 240px JPEG → base64 data URI（只随切歌推一次）。 */
    private String loadArtData(String url) {
        try {
            java.net.HttpURLConnection conn = (java.net.HttpURLConnection)
                    new java.net.URL(url).openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(6000);
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inSampleSize = 2;
            Bitmap bm = BitmapFactory.decodeStream(conn.getInputStream(), null, o);
            conn.disconnect();
            if (bm == null) return "";
            int w = bm.getWidth(), h = bm.getHeight();
            int max = 240;
            if (w > max || h > max) {
                float k = Math.min(max / (float) w, max / (float) h);
                Bitmap small = Bitmap.createScaledBitmap(bm,
                        Math.max(1, Math.round(w * k)), Math.max(1, Math.round(h * k)), true);
                if (small != bm) bm = small;
            }
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            bm.compress(Bitmap.CompressFormat.JPEG, 82, bos);
            byte[] data = bos.toByteArray();
            return "data:image/jpeg;base64," + Base64.encodeToString(data, Base64.NO_WRAP);
        } catch (Throwable t) {
            Log.w(TAG, "art failed", t);
            return "";
        }
    }

    // ── JS 桥 ──────────────────────────────────────────────────

    public final class Bridge {

        @JavascriptInterface public void ready() {
            main.post(new Runnable() {
                @Override public void run() {
                    pageReady = true;
                    Log.i(TAG, "page ready");
                    readTiles();
                    readLevels();
                    if (pendingShow || opened) {
                        pendingShow = false;
                        showSheet();
                        pushState(true);
                    }
                }
            });
        }

        @JavascriptInterface public void closed() {
            main.post(hideDone);
        }

        @JavascriptInterface public void close() {
            main.post(new Runnable() {
                @Override public void run() { hide(); }
            });
        }

        @JavascriptInterface public void setVolume(final int v) {
            main.post(new Runnable() {
                @Override public void run() {
                    int val = Math.max(0, Math.min(volumeMax, v));
                    volume = val;
                    try {
                        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
                        if (am != null) am.setStreamVolume(AudioManager.STREAM_MUSIC, val, 0);
                    } catch (Throwable ignored) { }
                }
            });
        }

        @JavascriptInterface public void setBrightness(final int v) {
            main.post(new Runnable() {
                @Override public void run() {
                    int pct = Math.max(1, Math.min(100, v));
                    brightness = pct;
                    try {
                        int b = Math.max(12, Math.round(pct * 255f / 100f));
                        android.provider.Settings.System.putInt(ctx.getContentResolver(),
                                android.provider.Settings.System.SCREEN_BRIGHTNESS, b);
                        java.lang.reflect.Method m = Class.forName("android.os.PowerManager")
                                .getMethod("setBacklightBrightness", int.class);
                        Object pm = ctx.getSystemService(Context.POWER_SERVICE);
                        if (pm != null) m.invoke(pm, b);
                    } catch (Throwable t) {
                        Log.w(TAG, "brightness failed", t);
                    }
                }
            });
        }

        @JavascriptInterface public void music(final String cmd) {
            new Thread(new Runnable() {
                @Override public void run() {
                    android.database.Cursor c = null;
                    try {
                        c = ctx.getApplicationContext().getContentResolver().query(
                                android.net.Uri.parse("content://com.md3music.md3music.tv.skill/control?cmd="
                                        + cmd), null, null, null, null);
                        if (c != null) while (c.moveToNext()) { /* drain */ }
                    } catch (Throwable t) {
                        Log.w(TAG, "music cmd failed", t);
                    } finally {
                        if (c != null) try { c.close(); } catch (Throwable ignored) { }
                    }
                    main.postDelayed(new Runnable() {
                        @Override public void run() { refreshNowPlaying(); }
                    }, 400);
                }
            }, "cc-web-cmd").start();
        }

        @JavascriptInterface public void toggle(final String key, final boolean on) {
            main.post(new Runnable() {
                @Override public void run() {
                    if ("nightVol".equals(key)) Settings.setBool(ctx, Settings.KEY_MUSIC_NIGHT_VOL, on);
                    else if ("autoQueue".equals(key)) Settings.setBool(ctx, Settings.KEY_MUSIC_AUTO_QUEUE, on);
                    else if ("dim".equals(key)) {
                        ctx.getSharedPreferences("margin_home", Context.MODE_PRIVATE)
                                .edit().putInt("dim_after_sec", on ? 300 : 0).apply();
                    }
                    readTiles();
                    pushState(false);
                }
            });
        }

        @JavascriptInterface public void open(final String what) {
            main.post(new Runnable() {
                @Override public void run() {
                    if ("close".equals(what)) { hide(); return; }
                    if ("engine-native".equals(what)) {
                        Settings.setString(ctx, "cc.engine", "native");
                        android.widget.Toast.makeText(ctx, "已切到原生版控制中心（重开生效）",
                                android.widget.Toast.LENGTH_SHORT).show();
                        hide();
                        return;
                    }
                    if ("music".equals(what)) { openApps("com.md3music.md3music.tv"); return; }
                    if ("settings".equals(what)) { openApps("com.android.settings"); return; }
                    if ("apps".equals(what) || "about".equals(what)) {
                        hide();
                        try {
                            Intent i = new Intent(ctx, MainActivity.class)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    .putExtra(what, true);
                            ctx.startActivity(i);
                        } catch (Throwable ignored) { }
                        return;
                    }
                    if ("assistant".equals(what)) {
                        hide();
                        try { Assistant.start(ctx.getApplicationContext()); }
                        catch (Throwable t) { Log.w(TAG, "assistant failed", t); }
                    }
                }
            });
        }

        @JavascriptInterface public void log(String msg) {
            Log.i(TAG, "js: " + msg);
        }
    }

    private void openApps(String pkg) {
        try {
            Intent i = ctx.getPackageManager().getLaunchIntentForPackage(pkg);
            if (i != null) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
                hide();
            }
        } catch (Throwable ignored) { }
    }
}
