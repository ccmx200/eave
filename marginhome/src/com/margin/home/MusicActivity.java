package com.margin.home;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.Locale;

/** ColorOS 风格的全屏播放页：封面取色、磨砂背景、流光进度、流体波纹、脉动光晕。 */
public class MusicActivity extends Activity {

    private final Handler handler = new Handler(Looper.getMainLooper());
    private ImageView cover, bg;
    private View coverRing;
    private ImageView seekDot;
    private GlowView glow;
    private WaveView wave;
    private TextView title, artist, pos, dur, mode;
    private SeekBar seek;
    private ImageButton play;
    private MediaController mc;
    private boolean demo = false;
    private int demoPos = 0;
    private int accent = 0xFF3A7BD5;
    private boolean dragging = false;

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            update();
            handler.postDelayed(this, 500);
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        setContentView(R.layout.activity_music);

        cover = (ImageView) findViewById(R.id.cover);
        coverRing = findViewById(R.id.cover_ring);
        seekDot = (ImageView) findViewById(R.id.seek_dot);
        bg = (ImageView) findViewById(R.id.music_bg);
        glow = (GlowView) findViewById(R.id.glow);
        wave = (WaveView) findViewById(R.id.wave);
        title = (TextView) findViewById(R.id.music_title);
        artist = (TextView) findViewById(R.id.music_artist);
        pos = (TextView) findViewById(R.id.music_pos);
        dur = (TextView) findViewById(R.id.music_dur);
        mode = (TextView) findViewById(R.id.music_mode);
        seek = (SeekBar) findViewById(R.id.music_seek);
        play = (ImageButton) findViewById(R.id.music_play);

        title.setTypeface(Fonts.serif(this));
        artist.setTypeface(Fonts.sans(this));

        final float radius = dp(34);
        cover.setClipToOutline(true);
        cover.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius);
            }
        });

        findViewById(R.id.music_close).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        play.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (demo) { demoPos = 0; return; }
                if (mc != null) {
                    PlaybackState ps = mc.getPlaybackState();
                    if (ps != null && ps.getState() == PlaybackState.STATE_PLAYING) {
                        mc.getTransportControls().pause();
                    } else {
                        mc.getTransportControls().play();
                    }
                }
                update();
            }
        });
        findViewById(R.id.music_prev).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (mc != null) mc.getTransportControls().skipToPrevious();
            }
        });
        findViewById(R.id.music_next).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (mc != null) mc.getTransportControls().skipToNext();
            }
        });
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) { }
            @Override public void onStartTrackingTouch(SeekBar sb) { dragging = true; }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                dragging = false;
                if (mc != null) {
                    long d = duration();
                    if (d > 0) mc.getTransportControls().seekTo(d * sb.getProgress() / 100L);
                }
            }
        });

        bind();
        startPulse();
    }

    @Override protected void onResume() {
        super.onResume();
        handler.removeCallbacks(ticker);
        handler.post(ticker);
    }

    @Override protected void onPause() {
        super.onPause();
        handler.removeCallbacks(ticker);
    }

    private void bind() {
        mc = MediaListener.current(this);
        Bitmap art = null;
        if (mc != null) {
            MediaMetadata md = mc.getMetadata();
            if (md != null) {
                art = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
                if (art == null) art = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
                title.setText(text(md.getText(MediaMetadata.METADATA_KEY_TITLE), "未知曲目"));
                artist.setText(text(md.getText(MediaMetadata.METADATA_KEY_ARTIST), mc.getPackageName()));
            } else {
                title.setText("未知曲目");
                artist.setText(mc.getPackageName());
            }
            mode.setText("NOW PLAYING");
        } else {
            demo = true;
            mode.setText("DEMO · 无播放器");
            title.setText("演示曲目");
            artist.setText("打开一个音乐 App 后会自动接管");
            art = demoArt();
        }
        if (art == null) art = demoArt();
        cover.setImageBitmap(art);
        bg.setImageBitmap(blur(art));
        accent = PaletteUtil.dominant(art);
        glow.setAccent(accent);
        wave.setAccent(accent);
        seek.setProgressTintList(ColorStateList.valueOf(accent));
        seek.setThumbTintList(ColorStateList.valueOf(accent));
        applyAccents();
        update();
    }

    private void applyAccents() {
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.RECTANGLE);
        ring.setCornerRadius(dp(36));
        ring.setStroke((int) dp(1.6f), PaletteUtil.withAlpha(accent, 0.95f));
        ring.setColor(Color.TRANSPARENT);
        coverRing.setBackground(ring);

        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        dot.setGradientRadius(dp(13));
        dot.setColors(new int[]{PaletteUtil.withAlpha(accent, 0.95f), PaletteUtil.withAlpha(accent, 0f)});
        seekDot.setBackground(dot);
    }

    private void startPulse() {
        android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(0.2f, 1f);
        a.setDuration(1600);
        a.setRepeatMode(android.animation.ValueAnimator.REVERSE);
        a.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        a.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(android.animation.ValueAnimator anim) {
                float v = (float) anim.getAnimatedValue();
                glow.setPulse(v);
                cover.setScaleX(1f + 0.012f * v);
                cover.setScaleY(1f + 0.012f * v);
                coverRing.setAlpha((int) (70 + 160 * v));
            }
        });
        a.start();
    }

    private void update() {
        boolean playing = false;
        long position = 0, duration = 0;
        if (demo) {
            demoPos = (demoPos + 1) % 100;
            position = demoPos * 1000L;
            duration = 100000L;
            playing = true;
            wave.setEnergy(0.7f + 0.3f * (float) Math.sin(demoPos / 6.0));
        } else if (mc != null) {
            PlaybackState ps = mc.getPlaybackState();
            playing = ps != null && ps.getState() == PlaybackState.STATE_PLAYING;
            position = ps != null ? ps.getPosition() : 0;
            duration = duration();
            wave.setEnergy(playing ? 1f : 0.25f);
        } else {
            wave.setEnergy(0.2f);
        }
        play.setImageResource(playing ? R.drawable.ic_pause : R.drawable.ic_play);
        if (!dragging && duration > 0) {
            seek.setProgress((int) Math.min(100L, position * 100L / duration));
        }
        moveDot(seek.getProgress());
        pos.setText(fmt(position));
        dur.setText(fmt(duration));
    }

    private void moveDot(int progress) {
        int w = seek.getWidth();
        if (w <= 0) return;
        float x = w * progress / 100f;
        seekDot.setTranslationX(x - seekDot.getWidth() / 2f);
    }

    private long duration() {
        if (mc == null) return 0;
        MediaMetadata md = mc.getMetadata();
        if (md == null) return 0;
        return md.getLong(MediaMetadata.METADATA_KEY_DURATION);
    }

    private String text(CharSequence cs, String fallback) {
        return cs == null || cs.length() == 0 ? fallback : cs.toString();
    }

    private String fmt(long ms) {
        long s = ms / 1000;
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    /** 缩小再放大做近似磨砂，避免 RenderScript 依赖。 */
    private Bitmap blur(Bitmap src) {
        int sw = Math.max(24, src.getWidth() / 28);
        int sh = Math.max(24, src.getHeight() / 28);
        Bitmap small = Bitmap.createScaledBitmap(src, sw, sh, true);
        int[] px = new int[sw * sh];
        small.getPixels(px, 0, sw, 0, 0, sw, sh);
        int[] out = new int[px.length];
        for (int y = 0; y < sh; y++) {
            for (int x = 0; x < sw; x++) {
                int r = 0, g = 0, b = 0, n = 0;
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        int xx = x + dx, yy = y + dy;
                        if (xx < 0 || yy < 0 || xx >= sw || yy >= sh) continue;
                        int c = px[yy * sw + xx];
                        r += Color.red(c); g += Color.green(c); b += Color.blue(c); n++;
                    }
                }
                out[y * sw + x] = Color.rgb(r / n, g / n, b / n);
            }
        }
        Bitmap blurred = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888);
        blurred.setPixels(out, 0, sw, 0, 0, sw, sh);
        return Bitmap.createScaledBitmap(blurred, getResources().getDisplayMetrics().widthPixels,
                getResources().getDisplayMetrics().heightPixels, true);
    }

    private Bitmap demoArt() {
        int size = 600;
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0, 0, size, size,
                new int[]{0xFF1B3B6F, 0xFF2E6FA7, 0xFF7ED0E8}, null, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, size, size, p);
        p.setShader(null);
        p.setColor(0x33FFFFFF);
        c.drawCircle(size * 0.32f, size * 0.30f, size * 0.22f, p);
        p.setColor(0x22FFFFFF);
        c.drawCircle(size * 0.72f, size * 0.68f, size * 0.30f, p);
        return bmp;
    }
}
