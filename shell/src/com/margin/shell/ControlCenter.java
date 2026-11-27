package com.margin.shell;

import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.net.Uri;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 控制中心面板（v6）。
 *
 * 版式（1280×800，30dp 边距，竖条右沿对齐 1240）：
 *   00:17  11月23日 星期一              ⚙  ✕
 *   ┌──────────────────────────┐ ┃ ┃
 *   │ 封面  正在播放            │ ┃ ┃
 *   │       歌名 / 歌手  ◀ ▶ ▶▶│ ┃ ┃
 *   │ 0:00 ─────────────── 3:42│ ☀ ♪
 *   └──────────────────────────┘
 *   圆磁贴 ×4
 *   圆磁贴 ×4
 *
 * 设计约束：克制圆角、浅色玻璃、单一蓝色强调、单色字形图标。
 */
public class ControlCenter extends ControlPanel {

    private static final String TAG = "ControlCenter";

    private ShellState theme;
    private TextView modeBtn;
    private final List<TileRef> tiles = new ArrayList<TileRef>();

    private static final class TileRef {
        LinearLayout btn;
        ImageView icon;
        TextView cap;
        int idx = -1;
        boolean on;
    }

    private final Context ctx;
    private final LinearLayout sheet;
    private ImageView backdrop;
    private final ImageView cover;
    private final ImageView coverEmpty;
    private final TextView eyebrow;
    private final TextView trackTitle, trackArtist;
    private final ImageView playBtn;
    private final PillSlider brightness, volume;
    private final ProgressBar progress;
    private final TextView elapsed, total;

    private float sheetHeight;
    private boolean opened;
    private OnHide onHide;
    private static Bitmap artCache;
    private static String artCacheUrl;
    private String currentArtUrl = "";

    /** 面板打开期间的实时刷新（媒体进度 / 音量 / 亮度）。 */
    private final android.os.Handler main =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private android.os.HandlerThread io;
    private android.os.Handler ioHandler;
    private volatile boolean fetching;
    private boolean playing;
    private long lastPos, lastDur, lastDataAt;
    private int tickCount;

    @Override public void setOnHide(OnHide cb) { onHide = cb; }

    public ControlCenter(Context c, ShellState initialState) {
        super(c);
        this.ctx = c;
        this.theme = initialState == null ? ShellState.defaults() : initialState;
        setLayoutParams(new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        setVisibility(GONE);

        backdrop = new ImageView(c);
        backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        backdrop.setBackgroundColor(theme.scrim());
        backdrop.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { hide(); }
        });
        addView(backdrop, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        sheet = new LinearLayout(c);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setClipChildren(false);
        sheet.setClipToPadding(false);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(theme.surface());
        bg.setCornerRadii(new float[]{0, 0, 0, 0, dp(24), dp(24), dp(24), dp(24)});
        sheet.setBackground(bg);
        sheet.setPadding(dp(30), dp(16), dp(30), dp(16));
        addView(sheet, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP));

        // ── 顶部：时间 / 日期 ······ 设置 / 收起 ──
        LinearLayout head = new LinearLayout(c);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.BOTTOM);

        TextView time = new TextView(c);
        time.setText(android.text.format.DateFormat.format("HH:mm", System.currentTimeMillis()));
        time.setTextSize(34);
        time.setTextColor(theme.ink());
        time.setIncludeFontPadding(false);
        time.setTypeface(Fonts.sans(c), Typeface.BOLD);
        time.setTag("text:ink");
        head.addView(time);

        TextView dateTv = new TextView(c);
        dateTv.setText(android.text.format.DateFormat.format("M月d日 EEEE",
                System.currentTimeMillis()));
        dateTv.setTextSize(14);
        dateTv.setTextColor(theme.sub());
        dateTv.setTag("text:sub");
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        dlp.leftMargin = dp(16);
        dlp.bottomMargin = dp(3);
        head.addView(dateTv, dlp);

        modeBtn = new TextView(c);
        modeBtn.setTextSize(13);
        modeBtn.setPadding(dp(12), dp(6), dp(12), dp(6));
        modeBtn.setTypeface(Fonts.sans(c));
        modeBtn.setTag("mode:button");
        modeBtn.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                Bridge.setNightMode(ctx, ShellState.nextMode(theme.mode));
            }
        });
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        mlp.leftMargin = dp(12);
        mlp.bottomMargin = dp(3);
        head.addView(modeBtn, mlp);

        head.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1f));

        head.addView(circleIcon(R.drawable.ic_settings, new OnClickListener() {
            @Override public void onClick(View v) { openApps("com.android.settings"); }
        }));
        head.addView(circleIcon(R.drawable.ic_close, new OnClickListener() {
            @Override public void onClick(View v) { hide(); }
        }));

        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        hl.bottomMargin = dp(12);
        sheet.addView(head, hl);

        // ── 媒体卡 + 亮度 / 音量竖条 ──
        LinearLayout hero = new LinearLayout(c);
        hero.setOrientation(LinearLayout.HORIZONTAL);
        hero.setGravity(Gravity.CENTER_VERTICAL);
        hero.setClipChildren(false);
        hero.setClipToPadding(false);

        LinearLayout music = new LinearLayout(c);
        music.setOrientation(LinearLayout.VERTICAL);
        music.setPadding(dp(24), dp(22), dp(24), dp(18));
        music.setBackground(roundBg(theme.card(), 18));
        music.setTag("bg:card");
        music.setElevation(dp(6));

        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        cover = new ImageView(c);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable cb = new GradientDrawable();
        cb.setCornerRadius(dp(14));
        cb.setColor(theme.coverPlaceholder());
        cover.setBackground(cb);
        cover.setClipToOutline(true);
        cover.setTag("bg:cover");
        android.widget.FrameLayout coverBox = new android.widget.FrameLayout(c);
        coverBox.addView(cover, new android.widget.FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        coverEmpty = new ImageView(c);
        coverEmpty.setImageResource(R.drawable.ic_music);
        coverEmpty.setColorFilter(theme.coverEmptyIcon());
        coverEmpty.setScaleType(ImageView.ScaleType.CENTER);
        coverEmpty.setPadding(dp(32), dp(32), dp(32), dp(32));
        coverEmpty.setTag("icon:coverEmpty");
        coverBox.addView(coverEmpty, new android.widget.FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        row.addView(coverBox, new LinearLayout.LayoutParams(dp(120), dp(120)));

        LinearLayout texts = new LinearLayout(c);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                0, LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(20);
        tlp.rightMargin = dp(18);

        eyebrow = new TextView(c);
        eyebrow.setText("MD3Music");
        eyebrow.setTextSize(15);
        eyebrow.setTextColor(theme.sub());
        eyebrow.setTypeface(Fonts.sans(c));
        eyebrow.setTag("text:eyebrow");
        texts.addView(eyebrow);

        trackTitle = new TextView(c);
        trackTitle.setTextSize(24);
        trackTitle.setTextColor(theme.ink());
        trackTitle.setTypeface(Fonts.sans(c), Typeface.BOLD);
        trackTitle.setText("未播放");
        trackTitle.setSingleLine(true);
        trackTitle.setTag("text:ink");
        trackTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams ttlp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        ttlp.topMargin = dp(7);
        texts.addView(trackTitle, ttlp);

        trackArtist = new TextView(c);
        trackArtist.setTextSize(13);
        trackArtist.setTextColor(theme.sub());
        trackArtist.setText("MD3Music");
        trackArtist.setSingleLine(true);
        trackArtist.setTag("text:sub");
        trackArtist.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tap = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        tap.topMargin = dp(5);
        texts.addView(trackArtist, tap);
        row.addView(texts, tlp);

        LinearLayout controls = new LinearLayout(c);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        controls.addView(circleIconBtn(R.drawable.ic_prev, 44, 38, false, new OnClickListener() {
            @Override public void onClick(View v) { musicCmd("prev"); }
        }), new LinearLayout.LayoutParams(dp(44), dp(38)));
        playBtn = circleIconBtn(R.drawable.ic_pause, 58, 48, true, new OnClickListener() {
            @Override public void onClick(View v) {
                bounce(playBtn);
                musicCmd(playing ? "pause" : "resume");
            }
        });
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(58), dp(48));
        plp.leftMargin = dp(10);
        controls.addView(playBtn, plp);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(dp(44), dp(38));
        nlp.leftMargin = dp(10);
        controls.addView(circleIconBtn(R.drawable.ic_next, 44, 38, false, new OnClickListener() {
            @Override public void onClick(View v) { musicCmd("next"); }
        }), nlp);
        row.addView(controls);

        music.addView(row, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout prow = new LinearLayout(c);
        prow.setOrientation(LinearLayout.HORIZONTAL);
        prow.setGravity(Gravity.CENTER_VERTICAL);
        elapsed = new TextView(c);
        elapsed.setText("0:00");
        elapsed.setTextSize(10);
        elapsed.setTextColor(theme.sub());
        elapsed.setTypeface(Typeface.MONOSPACE);
        elapsed.setGravity(Gravity.RIGHT);
        elapsed.setTag("text:sub");
        prow.addView(elapsed, new LinearLayout.LayoutParams(dp(40),
                LayoutParams.WRAP_CONTENT));

        progress = new ProgressBar(c, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(1000);
        progress.setProgress(0);
        progress.setPadding(0, 0, 0, 0);
        try {
            progress.setProgressTintList(ColorStateList.valueOf(theme.accent()));
            progress.setProgressBackgroundTintList(ColorStateList.valueOf(theme.track()));
        } catch (Throwable ignored) { }
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(0, dp(4), 1f);
        glp.leftMargin = dp(12);
        glp.rightMargin = dp(12);
        prow.addView(progress, glp);

        total = new TextView(c);
        total.setText("0:00");
        total.setTextSize(10);
        total.setTextColor(theme.sub());
        total.setTypeface(Typeface.MONOSPACE);
        total.setGravity(Gravity.LEFT);
        total.setTag("text:sub");
        prow.addView(total, new LinearLayout.LayoutParams(dp(40),
                LayoutParams.WRAP_CONTENT));

        LinearLayout.LayoutParams prlp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        prlp.topMargin = dp(14);
        music.addView(prow, prlp);

        // 整张卡可点：打开MD3Music（按钮自己会先吃掉点击）
        music.setClickable(true);
        music.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { openApps("com.md3music.md3music.tv"); }
        });

        hero.addView(music, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));

        brightness = new PillSlider(c);
        brightness.setIconType(PillSlider.ICON_SUN);
        brightness.setMax(100);
        brightness.setSuffix("%");
        brightness.setVertical(true);
        brightness.setThickness(84, 12);
        brightness.setAccent(theme.night ? theme.icon() : 0xFFFFFFFF);
        brightness.setTrackColor(theme.track());
        brightness.setValueColor(theme.sub());
        try {
            int sysB = android.provider.Settings.System.getInt(c.getContentResolver(),
                    android.provider.Settings.System.SCREEN_BRIGHTNESS, 180);
            brightness.setValue(Math.round(sysB * 100f / 255f));
        } catch (Throwable ignored) { }
        brightness.setOnChange(new PillSlider.OnChange() {
            @Override public void onChange(int v, boolean fromUser) {
                if (!fromUser) return;
                try {
                    int b = Math.max(12, Math.round(v * 255f / 100f));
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

        volume = new PillSlider(c);
        volume.setIconType(PillSlider.ICON_VOLUME);
        volume.setSuffix("%");
        volume.setVertical(true);
        volume.setThickness(84, 12);
        volume.setAccent(theme.night ? theme.icon() : 0xFFFFFFFF);
        volume.setTrackColor(theme.track());
        volume.setValueColor(theme.sub());
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        if (am != null) {
            volume.setMax(am.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
            volume.setValue(am.getStreamVolume(AudioManager.STREAM_MUSIC));
        }
        volume.setOnChange(new PillSlider.OnChange() {
            @Override public void onChange(int v, boolean fromUser) {
                if (!fromUser) return;
                AudioManager a = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
                if (a != null) a.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0);
            }
        });

        // 两条滑条单独成列，紧贴右边；媒体卡拿回更大的宽度
        LinearLayout controlCard = new LinearLayout(c);
        controlCard.setOrientation(LinearLayout.HORIZONTAL);
        controlCard.setGravity(Gravity.CENTER_VERTICAL);
        controlCard.setClipChildren(false);
        controlCard.setClipToPadding(false);
        controlCard.addView(brightness, new LinearLayout.LayoutParams(dp(84), LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(dp(84), LayoutParams.MATCH_PARENT);
        vLp.leftMargin = dp(16);
        controlCard.addView(volume, vLp);

        LinearLayout.LayoutParams cclp = new LinearLayout.LayoutParams(dp(184), LayoutParams.MATCH_PARENT);
        cclp.leftMargin = dp(12);
        hero.addView(controlCard, cclp);

        LinearLayout.LayoutParams heroLp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, dp(270));
        heroLp.bottomMargin = dp(14);
        sheet.addView(hero, heroLp);

        // ── 圆形磁贴：两排共 9 个 ──
        sheet.addView(tileRow(
                new String[]{"夜间轻音", "自动续歌", "待机变暗", "画面唤醒", "小布"},
                new int[]{R.drawable.ic_moon, R.drawable.ic_loop,
                        R.drawable.ic_dim, R.drawable.ic_camwake, R.drawable.ic_assistant},
                new boolean[]{
                        theme.nightVol,
                        theme.autoQueue,
                        theme.dim,
                        theme.camwake,
                        Bridge.wakeRunning(c)},
                new int[]{0, 0, 0, 0, 2}, true));
        sheet.addView(tileRow(
                new String[]{"音乐", "设置", "应用", "关于"},
                new int[]{R.drawable.ic_music, R.drawable.ic_settings,
                        R.drawable.ic_apps, R.drawable.ic_about},
                new boolean[]{false, false, false, false},
                new int[]{1, 1, 1, 1}, false));
        applyTheme(theme);
    }

    /** 一排 4 个圆角长方形磁贴：图标和文字都写在按钮里面。 */
    private LinearLayout tileRow(String[] labels, int[] icons, boolean[] on,
                                 int[] modes, boolean gapAfter) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < labels.length; i++) {
            final LinearLayout cell = new LinearLayout(ctx);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setPadding(dp(6), 0, dp(6), 0);

            final LinearLayout btn = new LinearLayout(ctx);
            btn.setOrientation(LinearLayout.HORIZONTAL);
            btn.setGravity(Gravity.CENTER);
            btn.setClickable(true);
            btn.setPadding(dp(14), 0, dp(14), 0);
            btn.setBackground(circleBg(on[i]));

            final ImageView icon = new ImageView(ctx);
            icon.setImageResource(icons[i]);
            icon.setColorFilter(theme.icon());
            icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            icon.setPadding(dp(2), dp(2), dp(2), dp(2));
            btn.addView(icon, new LinearLayout.LayoutParams(dp(24), dp(24)));

            final TextView cap = new TextView(ctx);
            cap.setText(labels[i]);
            cap.setTextSize(13);
            cap.setTextColor(theme.muted());
            cap.setGravity(Gravity.CENTER);
            cap.setSingleLine(true);
            cap.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            clp.leftMargin = dp(8);
            btn.addView(cap, clp);

            cell.addView(btn, new LinearLayout.LayoutParams(
                    LayoutParams.MATCH_PARENT, dp(64)));

            TileRef ref = new TileRef();
            ref.btn = btn;
            ref.icon = icon;
            ref.cap = cap;
            ref.on = on[i];
            ref.idx = modes[i] == 0 ? i : -1;
            tiles.add(ref);

            if (modes[i] == 2) bindAssistant(btn, icon, cap);
            else if (modes[i] == 1) bindAction(btn, labels[i]);
            else bindToggle(ref);

            row.addView(cell, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        if (gapAfter) lp.bottomMargin = dp(18);
        row.setLayoutParams(lp);
        return row;
    }

    private void bindToggle(final TileRef ref) {
        ref.btn.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                boolean now = !ref.on;
                ref.on = now;
                applyTile(ref);
                bounce(ref.btn);
                if (ref.idx == 0) {
                    Bridge.setNightVolume(ctx, now);
                } else if (ref.idx == 1) {
                    Bridge.setAutoQueue(ctx, now);
                } else if (ref.idx == 2) {
                    Bridge.setDim(ctx, now);
                    android.widget.Toast.makeText(ctx,
                            now ? "待机 5 分钟后自动变暗" : "已关闭待机变暗",
                            android.widget.Toast.LENGTH_SHORT).show();
                } else if (ref.idx == 3) {
                    Bridge.setMotionWake(ctx, now);
                    android.widget.Toast.makeText(ctx,
                            now ? "画面唤醒已开启" : "画面唤醒已关闭",
                            android.widget.Toast.LENGTH_SHORT).show();
                }
            }
        });
    }

    private void applyTile(TileRef ref) {
        ref.btn.setBackground(circleBg(ref.on));
        ref.icon.setColorFilter(theme.icon());
        ref.cap.setTextColor(theme.muted());
    }

    private void bindAssistant(final LinearLayout btn, final ImageView icon, final TextView cap) {
        btn.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                bounce(btn);
                hide();
                postDelayed(new Runnable() {
                    @Override public void run() {
                        try { Bridge.startAssistant(ctx.getApplicationContext()); }
                        catch (Throwable t) { Log.w(TAG, "assistant failed", t); }
                    }
                }, 200);
            }
        });
    }

    private void bindAction(LinearLayout col, String label) {
        col.setOnClickListener(null);
        if ("音乐".equals(label)) {
            col.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) { openApps("com.md3music.md3music.tv"); }
            });
        } else if ("设置".equals(label)) {
            col.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) { openApps("com.android.settings"); }
            });
        } else if ("应用".equals(label)) {
            col.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    hide();
                    Bridge.openHome(ctx, true, false);
                }
            });
        } else {
            col.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    hide();
                    Bridge.openHome(ctx, false, true);
                }
            });
        }
    }

    private void bounce(View v) {
        v.setScaleX(0.92f);
        v.setScaleY(0.92f);
        v.animate().scaleX(1f).scaleY(1f).setDuration(160)
                .setInterpolator(new android.view.animation.OvershootInterpolator(2f))
                .start();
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

    private GradientDrawable circleBg(boolean on) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(dp(20));
        d.setColor(on ? theme.chipOn() : theme.chipOff());
        d.setStroke(dp(1), theme.chipStroke());
        return d;
    }

    private ImageView circleIcon(int res, OnClickListener l) {
        ImageView t = new ImageView(ctx);
        t.setImageResource(res);
        t.setColorFilter(theme.icon());
        t.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        t.setPadding(dp(13), dp(9), dp(13), dp(9));
        t.setBackground(roundBg(theme.chipOff(), 12));
        t.setOnClickListener(l);
        t.setTag("chip:icon");
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(48), dp(40));
        lp.leftMargin = dp(10);
        t.setLayoutParams(lp);
        return t;
    }

    private ImageView circleIconBtn(int res, int wDp, int hDp, boolean primary,
                                    OnClickListener l) {
        ImageView t = new ImageView(ctx);
        t.setImageResource(res);
        t.setColorFilter(primary ? theme.accent() : theme.icon());
        t.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        t.setPadding(dp(primary ? 17 : 12), dp(primary ? 13 : 10),
                dp(primary ? 17 : 12), dp(primary ? 13 : 10));
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(dp(primary ? 16 : 13));
        d.setColor(primary ? theme.chipOn() : theme.chipOff());
        d.setStroke(dp(1), theme.chipStroke());
        if (primary) t.setElevation(dp(3));
        t.setBackground(d);
        t.setOnClickListener(l);
        t.setTag(primary ? "btn:primary" : "btn:icon");
        t.setLayoutParams(new LinearLayout.LayoutParams(dp(wDp), dp(hDp)));
        return t;
    }

    private GradientDrawable roundBg(int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    /** 桌面状态变化时重绘整张面板；不重建 View，避免闪烁。 */
    public void applyTheme(ShellState next) {
        theme = next == null ? ShellState.defaults() : next;
        if (sheet.getBackground() instanceof GradientDrawable) {
            ((GradientDrawable) sheet.getBackground()).setColor(theme.surface());
        }
        backdrop.setBackgroundColor(theme.scrim());
        if (backdrop.getDrawable() != null) backdrop.setColorFilter(theme.backdropTint());
        else backdrop.clearColorFilter();

        modeBtn.setText("夜航 · " + ShellState.modeLabel(theme.mode));
        modeBtn.setTextColor(theme.night && ShellState.MODE_NIGHT.equals(theme.mode)
                ? theme.accent() : theme.muted());
        GradientDrawable modeBg = new GradientDrawable();
        modeBg.setCornerRadius(dp(12));
        modeBg.setColor(theme.chipOff());
        modeBg.setStroke(dp(1), theme.chipStroke());
        modeBtn.setBackground(modeBg);

        brightness.setAccent(theme.night ? theme.icon() : 0xFFFFFFFF);
        brightness.setTrackColor(theme.track());
        brightness.setValueColor(theme.sub());
        volume.setAccent(theme.night ? theme.icon() : 0xFFFFFFFF);
        volume.setTrackColor(theme.track());
        volume.setValueColor(theme.sub());
        try {
            progress.setProgressTintList(ColorStateList.valueOf(theme.accent()));
            progress.setProgressBackgroundTintList(ColorStateList.valueOf(theme.track()));
        } catch (Throwable ignored) { }

        for (TileRef r : tiles) {
            if (r.idx == 0) r.on = theme.nightVol;
            else if (r.idx == 1) r.on = theme.autoQueue;
            else if (r.idx == 2) r.on = theme.dim;
            applyTile(r);
        }
        paintTags(this);
    }

    private void paintTags(View v) {
        if (v instanceof TextView) {
            TextView t = (TextView) v;
            Object tag = t.getTag();
            if ("text:ink".equals(tag)) t.setTextColor(theme.ink());
            else if ("text:sub".equals(tag)) t.setTextColor(theme.sub());
            else if ("text:muted".equals(tag)) t.setTextColor(theme.muted());
            else if ("text:eyebrow".equals(tag)) {
                t.setTextColor(playing ? theme.accent() : theme.sub());
            }
        } else if (v instanceof ImageView) {
            ImageView im = (ImageView) v;
            Object tag = im.getTag();
            if ("icon:coverEmpty".equals(tag)) {
                im.setColorFilter(theme.coverEmptyIcon());
            } else if ("btn:primary".equals(tag)) {
                im.setColorFilter(theme.accent());
                setIconBg(im, theme.chipOn(), 16);
            } else if ("btn:icon".equals(tag)) {
                im.setColorFilter(theme.icon());
                setIconBg(im, theme.chipOff(), 13);
            } else if ("chip:icon".equals(tag)) {
                im.setColorFilter(theme.icon());
                setIconBg(im, theme.chipOff(), 12);
            }
        }
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) paintTags(g.getChildAt(i));
        }
        if ("bg:card".equals(v.getTag()) && v.getBackground() instanceof GradientDrawable) {
            ((GradientDrawable) v.getBackground()).setColor(theme.card());
        } else if ("bg:cover".equals(v.getTag()) && v.getBackground() instanceof GradientDrawable) {
            ((GradientDrawable) v.getBackground()).setColor(theme.coverPlaceholder());
        }
    }

    private void setIconBg(ImageView v, int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(dp(radiusDp));
        d.setColor(color);
        d.setStroke(dp(1), theme.chipStroke());
        v.setBackground(d);
    }

    // ── 媒体控制 ────────────────────────────────────────────────

    /** 后台线程调 Skill Provider：它可能阻塞数秒（冷启动预热），绝不能占主线程。 */
    private void musicCmd(final String action) {
        final Context app = ctx.getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                android.database.Cursor c = null;
                try {
                    c = app.getContentResolver().query(android.net.Uri.parse(
                            "content://com.md3music.md3music.tv.skill/control?cmd=" + action),
                            null, null, null, null);
                    if (c != null) while (c.moveToNext()) { /* drain */ }
                } catch (Throwable t) {
                    Log.w(TAG, "music cmd failed", t);
                } finally {
                    if (c != null) try { c.close(); } catch (Throwable ignored) { }
                }
                postDelayed(new Runnable() {
                    @Override public void run() { refreshNowPlaying(); }
                }, 500);
            }
        }, "cc-cmd").start();
    }

    /** 读 nowplaying 的 JSON，刷新卡片。IPC 放后台线程，避免面板卡顿。 */
    public void refreshNowPlaying() { fetchNowPlaying(); }

    /** 面板打开时每秒：推进进度、同步系统音量/亮度、拉取最新播放信息。 */
    private final Runnable liveTick = new Runnable() {
        @Override public void run() {
            if (!opened) return;
            tickCount++;
            if (playing && lastDur > 0 && lastDataAt > 0) {
                long now = android.os.SystemClock.elapsedRealtime();
                showProgress(Math.min(lastDur, lastPos + (now - lastDataAt)), lastDur);
            }
            syncSystemLevels();
            if (ioHandler != null && !fetching) fetchNowPlaying();
            main.postDelayed(this, 1000);
        }
    };

    private void showProgress(long pos, long dur) {
        elapsed.setText(fmt(pos));
        total.setText(fmt(dur));
        progress.setProgress(dur > 0 ? (int) Math.min(1000L, pos * 1000L / dur) : 0);
    }

    /** 硬件音量键、别的 App 改亮度时，面板里的滑条跟着走。 */
    private void syncSystemLevels() {
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                int v = am.getStreamVolume(AudioManager.STREAM_MUSIC);
                if (v != volume.getValue()) volume.setValue(v);
            }
        } catch (Throwable ignored) { }
        if ((tickCount & 1) == 0) {
            try {
                int b = android.provider.Settings.System.getInt(ctx.getContentResolver(),
                        android.provider.Settings.System.SCREEN_BRIGHTNESS, -1);
                if (b >= 0) {
                    int pct = Math.round(b * 100f / 255f);
                    if (pct != brightness.getValue()) brightness.setValue(pct);
                }
            } catch (Throwable ignored) { }
        }
    }

    private void fetchNowPlaying() {
        final android.os.Handler h = ioHandler;
        if (h == null || fetching) return;
        fetching = true;
        h.post(new Runnable() {
            @Override public void run() {
                String json = null;
                android.database.Cursor c = null;
                try {
                    c = ctx.getApplicationContext().getContentResolver().query(Uri.parse(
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
                    final String title = o.optString("title", "");
                    final String artist = o.optString("artist", "");
                    final String art = o.optString("art", "");
                    final boolean isPlaying = o.optBoolean("playing", false);
                    final long pos = o.optLong("position", 0L);
                    final long dur = o.optLong("duration", 0L);
                    post(new Runnable() {
                        @Override public void run() {
                            applyNow(title, artist, art, isPlaying, pos, dur);
                            fetching = false;
                        }
                    });
                } catch (Throwable t) {
                    fetching = false;
                }
            }
        });
    }

    private void applyNow(String title, String artist, String art,
                          boolean isPlaying, long pos, long dur) {
        boolean hasTrack = title != null && !title.isEmpty();
        trackTitle.setText(hasTrack ? title : "未播放");
        trackArtist.setText(hasTrack
                ? (artist == null || artist.isEmpty() ? "MD3Music" : artist)
                : "点按卡片打开播放器");
        playing = isPlaying;
        lastPos = pos;
        lastDur = dur;
        lastDataAt = android.os.SystemClock.elapsedRealtime();
        playBtn.setImageResource(playing ? R.drawable.ic_pause : R.drawable.ic_play);
        if (playing) {
            if (!"Now playing".contentEquals(eyebrow.getText())) {
                eyebrow.setText("Now playing");
                eyebrow.setTextColor(theme.accent());
                eyebrow.setTypeface(Typeface.create(Typeface.SERIF, Typeface.ITALIC));
            }
        } else if (hasTrack) {
            if (!"已暂停".contentEquals(eyebrow.getText())) {
                eyebrow.setText("已暂停");
                eyebrow.setTextColor(theme.sub());
                eyebrow.setTypeface(Fonts.sans(ctx));
            }
        } else {
            if (!"MD3Music".contentEquals(eyebrow.getText())) {
                eyebrow.setText("MD3Music");
                eyebrow.setTextColor(theme.sub());
                eyebrow.setTypeface(Fonts.sans(ctx));
            }
        }
        showProgress(pos, dur);
        if (art == null || art.isEmpty()) {
            cover.setImageDrawable(null);
            coverEmpty.setVisibility(VISIBLE);
            currentArtUrl = "";
        } else {
            loadArt(art);
        }
    }

    private static String fmt(long ms) {
        if (ms <= 0) return "0:00";
        long s = ms / 1000L;
        long m = s / 60L;
        long r = s % 60L;
        return m + ":" + (r < 10 ? "0" + r : String.valueOf(r));
    }

    private void loadArt(final String url) {
        if (url == null || url.isEmpty()) return;
        if (url.equals(currentArtUrl) && cover.getDrawable() != null) return;
        currentArtUrl = url;
        if (artCache != null && url.equals(artCacheUrl)) {
            cover.setImageBitmap(artCache);
            coverEmpty.setVisibility(GONE);
            return;
        }
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    java.net.HttpURLConnection conn = (java.net.HttpURLConnection)
                            new java.net.URL(url).openConnection();
                    conn.setConnectTimeout(5000);
                    conn.setReadTimeout(5000);
                    final Bitmap bm = BitmapFactory.decodeStream(conn.getInputStream());
                    if (bm != null) {
                        artCache = bm;
                        artCacheUrl = url;
                        post(new Runnable() {
                            @Override public void run() {
                                cover.setImageBitmap(bm);
                                coverEmpty.setVisibility(GONE);
                            }
                        });
                    }
                } catch (Throwable ignored) { }
            }
        }, "cc-art").start();
    }

    /** 设置模糊后的背景图（服务截屏 + RenderScript 模糊）。 */
    public void setBackdrop(final Bitmap bm) {
        if (bm == null) return;
        post(new Runnable() {
            @Override public void run() {
                backdrop.setImageBitmap(bm);
                backdrop.setColorFilter(theme.backdropTint());
            }
        });
    }

    public boolean isOpen() { return opened && getVisibility() == VISIBLE; }

    public void show() {
        if (isOpen()) return;
        opened = true;
        setVisibility(VISIBLE);
        backdrop.setAlpha(0f);
        backdrop.animate().alpha(1f).setDuration(180).start();
        sheet.post(new Runnable() {
            @Override public void run() {
                sheetHeight = sheet.getHeight();
                sheet.setTranslationY(-Math.max(sheetHeight, dp(320)));
                sheet.animate().translationY(0f).setDuration(300)
                        .setInterpolator(new android.view.animation.PathInterpolator(
                                0.22f, 0.61f, 0.36f, 1f))
                        .start();
            }
        });
        if (io == null) {
            io = new android.os.HandlerThread("cc-io");
            io.start();
            ioHandler = new android.os.Handler(io.getLooper());
        }
        main.removeCallbacks(liveTick);
        main.post(liveTick);
        refreshNowPlaying();
    }

    private void stopIo() {
        if (io != null) {
            try { io.quitSafely(); } catch (Throwable ignored) { }
            io = null;
            ioHandler = null;
        }
    }

    @Override protected void onDetachedFromWindow() {
        main.removeCallbacks(liveTick);
        stopIo();
        super.onDetachedFromWindow();
    }

    public void hide() {
        if (!opened) return;
        opened = false;
        main.removeCallbacks(liveTick);
        sheet.animate().translationY(-Math.max(sheetHeight, dp(320))).setDuration(220)
                .setInterpolator(new android.view.animation.PathInterpolator(
                        0.3f, 0f, 0.6f, 1f))
                .withEndAction(new Runnable() {
                    @Override public void run() {
                        setVisibility(GONE);
                        if (onHide != null) onHide.onHide();
                        stopIo();
                    }
                }).start();
    }

    public void toggle() { if (isOpen()) hide(); else show(); }
}
