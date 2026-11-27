package com.margin.shell;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

/** B1 原型控制中心：媒体、亮度、音量、快捷入口；独立于首页。 */
public class ControlPanelView extends FrameLayout {

    private final Context ctx;
    private final Runnable onClose;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final TextView time, date, mediaTitle, mediaArtist;
    private final ImageView playBtn;
    private final HSlider brightness, volume;
    private boolean playing;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            refreshMedia();
            handler.postDelayed(this, 1000);
        }
    };

    public ControlPanelView(Context c, Runnable close) {
        super(c);
        this.ctx = c;
        this.onClose = close;
        setBackgroundColor(0x66000000);
        setClickable(true);
        setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { close(); }
        });

        LinearLayout panel = new LinearLayout(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(26), dp(22), dp(26), dp(24));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFFFFFFFF);
        bg.setCornerRadius(dp(28));
        panel.setBackground(bg);
        panel.setElevation(dp(10));
        panel.setClickable(true);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        plp.leftMargin = dp(28);
        plp.rightMargin = dp(28);
        plp.topMargin = dp(26);
        addView(panel, plp);

        // 顶部小把手
        View handle = new View(c);
        GradientDrawable hb = new GradientDrawable();
        hb.setColor(0xFFE5E7EB);
        hb.setCornerRadius(dp(3));
        handle.setBackground(hb);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(42), dp(4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = dp(16);
        panel.addView(handle, hlp);

        // 标题行
        LinearLayout head = new LinearLayout(c);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout clock = new LinearLayout(c);
        clock.setOrientation(LinearLayout.VERTICAL);
        time = new TextView(c);
        time.setTextSize(34);
        time.setTextColor(0xFF17181A);
        time.setTypeface(Typeface.create(Typeface.SERIF, Typeface.NORMAL));
        clock.addView(time);
        date = new TextView(c);
        date.setTextSize(13);
        date.setTextColor(0xFF6B7280);
        clock.addView(date);
        head.addView(clock, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        ImageView closeBtn = new ImageView(c);
        closeBtn.setImageResource(R.drawable.ic_close);
        closeBtn.setColorFilter(0xFF4B5563);
        closeBtn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        closeBtn.setPadding(dp(10), dp(10), dp(10), dp(10));
        GradientDrawable cb = new GradientDrawable();
        cb.setColor(0xFFF1F3F5);
        cb.setCornerRadius(dp(14));
        closeBtn.setBackground(cb);
        closeBtn.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { close(); }
        });
        head.addView(closeBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));
        panel.addView(head, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // 媒体行
        LinearLayout media = new LinearLayout(c);
        media.setOrientation(LinearLayout.HORIZONTAL);
        media.setGravity(Gravity.CENTER_VERTICAL);
        media.setPadding(dp(16), dp(12), dp(16), dp(12));
        GradientDrawable mb = new GradientDrawable();
        mb.setColor(0xFFF6F7F8);
        mb.setCornerRadius(dp(18));
        media.setBackground(mb);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        mlp.topMargin = dp(18);
        panel.addView(media, mlp);

        ImageView art = new ImageView(c);
        art.setImageResource(R.drawable.ic_music);
        art.setColorFilter(0xFF0080FF);
        art.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        art.setPadding(dp(12), dp(12), dp(12), dp(12));
        GradientDrawable ab = new GradientDrawable();
        ab.setColor(0xFFFFFFFF);
        ab.setCornerRadius(dp(14));
        art.setBackground(ab);
        media.addView(art, new LinearLayout.LayoutParams(dp(56), dp(56)));

        LinearLayout mt = new LinearLayout(c);
        mt.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams mtlp = new LinearLayout.LayoutParams(
                0, LayoutParams.WRAP_CONTENT, 1f);
        mtlp.leftMargin = dp(14);
        media.addView(mt, mtlp);
        mediaTitle = new TextView(c);
        mediaTitle.setTextSize(16);
        mediaTitle.setTextColor(0xFF17181A);
        mediaTitle.setSingleLine(true);
        mediaTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        mt.addView(mediaTitle);
        mediaArtist = new TextView(c);
        mediaArtist.setTextSize(12);
        mediaArtist.setTextColor(0xFF6B7280);
        mediaArtist.setSingleLine(true);
        mediaArtist.setEllipsize(android.text.TextUtils.TruncateAt.END);
        mt.addView(mediaArtist);

        ImageView prev = mediaBtn(R.drawable.ic_prev);
        prev.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { music("prev"); }
        });
        media.addView(prev, new LinearLayout.LayoutParams(dp(36), dp(36)));
        playBtn = mediaBtn(R.drawable.ic_pause);
        playBtn.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { music(playing ? "pause" : "resume"); }
        });
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(dp(40), dp(40));
        pl.leftMargin = dp(4);
        pl.rightMargin = dp(4);
        media.addView(playBtn, pl);
        ImageView next = mediaBtn(R.drawable.ic_next);
        next.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { music("next"); }
        });
        media.addView(next, new LinearLayout.LayoutParams(dp(36), dp(36)));

        // 滑条
        brightness = new HSlider(c, "亮度");
        brightness.setAccent(0xFF0080FF);
        brightness.setValue(readBrightness());
        brightness.setOnChange(new HSlider.OnChange() {
            @Override public void onChange(int v) { writeBrightness(v); }
        });
        LinearLayout.LayoutParams blp2 = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        blp2.topMargin = dp(18);
        panel.addView(brightness, blp2);

        volume = new HSlider(c, "音量");
        volume.setAccent(0xFF0080FF);
        volume.setValue(readVolume());
        volume.setOnChange(new HSlider.OnChange() {
            @Override public void onChange(int v) { writeVolume(v); }
        });
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        vlp.topMargin = dp(4);
        panel.addView(volume, vlp);

        // 快捷磁贴
        LinearLayout tiles = new LinearLayout(c);
        tiles.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(18);
        panel.addView(tiles, tlp);
        tiles.addView(tile(R.drawable.ic_settings, "设置", new View.OnClickListener() {
            @Override public void onClick(View v) { launchSettings(); }
        }), tileLp(0));
        tiles.addView(tile(R.drawable.ic_apps, "应用", new View.OnClickListener() {
            @Override public void onClick(View v) { launchHome("apps"); }
        }), tileLp(8));
        tiles.addView(tile(R.drawable.ic_music, "音乐", new View.OnClickListener() {
            @Override public void onClick(View v) { launchMusic(); }
        }), tileLp(8));
        tiles.addView(tile(R.drawable.ic_assistant, "小布", new View.OnClickListener() {
            @Override public void onClick(View v) { launchHome("wake"); }
        }), tileLp(8));

        refreshClock();
        refreshMedia();
    }

    public void show() {
        refreshClock();
        refreshMedia();
        handler.removeCallbacks(tick);
        handler.post(tick);
    }

    public void close() {
        handler.removeCallbacks(tick);
        if (onClose != null) onClose.run();
    }

    @Override protected void onDetachedFromWindow() {
        handler.removeCallbacks(tick);
        super.onDetachedFromWindow();
    }

    private ImageView mediaBtn(int res) {
        ImageView v = new ImageView(ctx);
        v.setImageResource(res);
        v.setColorFilter(0xFF374151);
        v.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        v.setPadding(dp(8), dp(8), dp(8), dp(8));
        GradientDrawable d = new GradientDrawable();
        d.setColor(0xFFFFFFFF);
        d.setCornerRadius(dp(12));
        v.setBackground(d);
        return v;
    }

    private View tile(int iconRes, String label, View.OnClickListener l) {
        LinearLayout v = new LinearLayout(ctx);
        v.setOrientation(LinearLayout.HORIZONTAL);
        v.setGravity(Gravity.CENTER);
        v.setClickable(true);
        v.setPadding(dp(12), dp(12), dp(12), dp(12));
        GradientDrawable d = new GradientDrawable();
        d.setColor(0xFFF1F3F5);
        d.setCornerRadius(dp(16));
        v.setBackground(d);
        ImageView icon = new ImageView(ctx);
        icon.setImageResource(iconRes);
        icon.setColorFilter(0xFF374151);
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        v.addView(icon, new LinearLayout.LayoutParams(dp(22), dp(22)));
        TextView cap = new TextView(ctx);
        cap.setText(label);
        cap.setTextSize(13);
        cap.setTextColor(0xFF374151);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        clp.leftMargin = dp(8);
        v.addView(cap, clp);
        v.setOnClickListener(l);
        return v;
    }

    private LinearLayout.LayoutParams tileLp(int leftMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, dp(54), 1f);
        lp.leftMargin = dp(leftMargin);
        return lp;
    }

    private void refreshClock() {
        time.setText(android.text.format.DateFormat.format("HH:mm", System.currentTimeMillis()));
        date.setText(android.text.format.DateFormat.format("M月d日 EEEE", System.currentTimeMillis()));
    }

    private void refreshMedia() {
        new Thread(new Runnable() {
            @Override public void run() {
                String title = "", artist = "";
                boolean p = false;
                try {
                    android.database.Cursor c = ctx.getContentResolver().query(
                            Uri.parse("content://com.md3music.md3music.tv.nowplaying/now"),
                            new String[]{"json"}, null, null, null);
                    if (c != null) {
                        try {
                            if (c.moveToFirst()) {
                                JSONObject o = new JSONObject(c.getString(0));
                                title = o.optString("title", "");
                                artist = o.optString("artist", "");
                                p = o.optBoolean("playing", false);
                            }
                        } finally { c.close(); }
                    }
                } catch (Throwable ignored) { }
                final String ft = title, fa = artist;
                final boolean fp = p;
                handler.post(new Runnable() {
                    @Override public void run() {
                        playing = fp;
                        mediaTitle.setText(ft.isEmpty() ? "未在播放" : ft);
                        mediaArtist.setText(ft.isEmpty() ? "点按播放 / 暂停" : fa);
                        playBtn.setImageResource(fp ? R.drawable.ic_pause : R.drawable.ic_play);
                    }
                });
            }
        }).start();
    }

    private void music(final String cmd) {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    android.database.Cursor c = ctx.getContentResolver().query(
                            Uri.parse("content://com.md3music.md3music.tv.skill/control?cmd=" + cmd),
                            null, null, null, null);
                    if (c != null) c.close();
                } catch (Throwable ignored) { }
                handler.postDelayed(new Runnable() {
                    @Override public void run() { refreshMedia(); }
                }, 600);
            }
        }).start();
    }

    private int readBrightness() {
        try {
            int b = Settings.System.getInt(ctx.getContentResolver(),
                    Settings.System.SCREEN_BRIGHTNESS, 128);
            return Math.round(b * 100f / 255f);
        } catch (Throwable t) { return 50; }
    }

    private void writeBrightness(int pct) {
        try {
            int b = Math.max(1, Math.round(pct * 255f / 100f));
            Settings.System.putInt(ctx.getContentResolver(),
                    Settings.System.SCREEN_BRIGHTNESS, b);
            try {
                java.lang.reflect.Method m = Class.forName("android.os.PowerManager")
                        .getMethod("setBacklightBrightness", int.class);
                Object pm = ctx.getSystemService(Context.POWER_SERVICE);
                if (pm != null) m.invoke(pm, b);
            } catch (Throwable ignored) { }
        } catch (Throwable ignored) { }
    }

    private int readVolume() {
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return 50;
        int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        return max <= 0 ? 0 : Math.round(am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100f / max);
    }

    private void writeVolume(int pct) {
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return;
        int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        am.setStreamVolume(AudioManager.STREAM_MUSIC,
                Math.round(Math.max(0, Math.min(100, pct)) * max / 100f), 0);
    }

    private void launchSettings() {
        try { ctx.startActivity(new Intent(Settings.ACTION_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Throwable ignored) { }
        close();
    }

    private void launchHome(String extra) {
        try {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.setClassName("com.margin.home", "com.margin.home.MainActivity");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if ("apps".equals(extra)) i.putExtra("apps", true);
            if ("wake".equals(extra)) i.putExtra("wake", true);
            ctx.startActivity(i);
        } catch (Throwable ignored) { }
        close();
    }

    private void launchMusic() {
        try {
            Intent i = ctx.getPackageManager().getLaunchIntentForPackage(
                    "com.md3music.md3music.tv");
            if (i != null) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
            }
        } catch (Throwable ignored) { }
        close();
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
