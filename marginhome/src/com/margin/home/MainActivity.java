package com.margin.home;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.media.session.MediaController;
import android.media.MediaMetadata;
import android.media.session.PlaybackState;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.provider.Settings;
import android.view.View;
import android.view.WindowManager;
import android.view.MotionEvent;
import android.view.animation.DecelerateInterpolator;
import android.widget.AdapterView;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {

    private static final long WEATHER_INTERVAL = 10 * 60 * 1000L;

    /** 控制中心是同一进程里的 Service，用它来即时同步待机变暗/夜间音量设置。 */
    private static java.lang.ref.WeakReference<MainActivity> current;

    private final Handler handler = new Handler(Looper.getMainLooper());
    /** 待机变暗默认 5 分钟；可在扫码设置里改（0 = 关闭）。 */
    private static final long IDLE_TIMEOUT_DEFAULT = 300000L;
    /** 两分钟没人碰：屏幕变暗（不再拉起相框）。 */
    private final Runnable idleRunnable = new Runnable() {
        @Override public void run() { maybeDim(); }
    };
    private final SimpleDateFormat timeFmt = new SimpleDateFormat("HH:mm", Locale.CHINA);
    private final SimpleDateFormat dateFmt = new SimpleDateFormat("M月d日 EEEE", Locale.CHINA);
    private final SimpleDateFormat topFmt = new SimpleDateFormat("yyyy.MM.dd", Locale.CHINA);
    private final Weather weather = new Weather();

    private TextView clock, date, topdate;
    private AuroraView aurora;
    private boolean bgReceiverRegistered;
    private final BroadcastReceiver bgSettingsReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (intent != null && com.margin.home.Settings.ACTION_CHANGED.equals(intent.getAction())) {
                applyBackgroundSettings();
            }
        }
    };
    private View minuteLine;
    /** 自适应强调色：跟随当前封面（ColorOS adaptive color sync）。 */
    private int accentNow = 0xFF00AEEC;
    private int tickCount = 0;
    private TextView weatherTemp, weatherDesc, weatherCity, weatherMeta, weatherHiLo;
    private TextView wxChip1, wxChip2, wxChip3;
    private View wxChipsRow;
    private TextView fpToday, fpWeek, fpStreak, fpRange, fpHint;
    private ConfigServer configServer;
    private View qrOverlay;
    private View reminderOverlay;
    private View ambientScrim;
    /** 上一条过程胶囊，避免重复添加。 */
    private String lastStepLabel;
    private SpacePanel spacePanel;
    private CardPanel cardPanel;
    /** 首页是否在前台：决定唤醒时用内置面板还是悬浮窗。 */
    static volatile boolean isForeground = false;
    private TextView suggestChip;
    private java.util.TreeMap<String, Integer> usageDays;
    private int footprintMode = 0;
    private static final String PREFS = "margin_home";
    private WeatherIconView weatherIcon;
    private final WeatherIconView[] dayIcons = new WeatherIconView[3];
    private final TempBarView[] dayBars = new TempBarView[3];
    private final TextView[] dayNames = new TextView[3];
    private final TextView[] dayTemps = new TextView[3];
    private ProgressBar mediaProgress;
    private TextView footer;
    private ImageView mediaCover;
    private EqualizerView mediaEq;
    private TextView greeting, greetingSub;
    private TextView voiceTitle, voiceSub;
    private View voiceDot;
    private WakePanel wakePanel;

    private long lastWakeAt = 0L;
    private android.content.BroadcastReceiver assistantReceiver;
    private android.content.BroadcastReceiver wakeReceiver;
    /** 任何来源点亮屏幕（电源键/CamWake/语音）都退出待机遮罩，避免“亮了但很暗”。 */
    private final android.content.BroadcastReceiver screenOnReceiver =
            new android.content.BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) {
                    String a = i == null ? null : i.getAction();
                    if (Intent.ACTION_SCREEN_ON.equals(a)
                            || Intent.ACTION_USER_PRESENT.equals(a)) {
                        exitAmbient();
                        handler.removeCallbacks(idleRunnable);
                        long ms = idleMs();
                        if (ms > 0) handler.postDelayed(idleRunnable, ms);
                    } else if (Intent.ACTION_SCREEN_OFF.equals(a)) {
                        handler.removeCallbacks(idleRunnable);
                    }
                }
            };
    /** 等播报真正结束再收面板（最多等 40 秒）。 */
    private final Runnable wakeDismissWhenTtsDone = new Runnable() {
        @Override public void run() {
            try {
                if (CloudTts.isBusy()) {
                    handler.postDelayed(this, 300);
                    return;
                }
            } catch (Throwable ignored) { }
            handler.postDelayed(wakeDismiss, 900);
        }
    };

    private final Runnable wakeDismiss = new Runnable() {
        @Override public void run() {
            // 连续对话期间 Assistant.busy 会一直为 true；不能因为面板开了 60 秒
            // 就把正在等待/播报的会话 cancel 掉。
            if (Assistant.isBusy()) {
                handler.postDelayed(this, 5000);
                return;
            }
            hideWakeOverlay();
        }
    };
    private String lastArtKey = "";
    /** 上次尝试下载封面的时间：失败后 60s 内不重试，避免每秒重新拉图把主线程拖死。 */
    private long lastArtAt = 0L;
    private boolean lastArtFailed = false;
    private Bitmap coverBitmap;
    private FootprintView footprint;
    private TextView segYear, segMonth;
    private TextView mediaState, mediaTitle, mediaArtist;
    private View overlay;
    private AppAdapter adapter;
    private boolean appsLoaded = false;
    private long lastWeatherAt = 0L;
    private volatile boolean weatherRefreshing = false;

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            Date now = new Date();
            String t = timeFmt.format(now);
            if (!t.equals(clock.getText().toString())) {
                clock.setText(t);
                clock.setTranslationY(dp(16));
                clock.setAlpha(0.25f);
                clock.animate().translationY(0f).alpha(1f).setDuration(260)
                        .setInterpolator(new android.view.animation.PathInterpolator(0.2f, 0.8f, 0.2f, 1f))
                        .start();
            }
            // 日期 / 页脚只在真正变化时 setText，避免每秒触发整棵树 requestLayout
            String td = topFmt.format(now);
            if (!td.equals(topdate.getText().toString())) {
                topdate.setText(td);
                footer.setText("桌面软件 · EAVE 3.4 — NO. 300 · " + td);
            }
            String dl = dateLine(now).toString();
            if (!dl.equals(date.getText().toString())) date.setText(dl);
            if (minuteLine != null) {
                float frac = (now.getSeconds() + (System.currentTimeMillis() % 1000) / 1000f) / 60f;
                minuteLine.setPivotX(0f);
                minuteLine.setScaleX(frac);
            }
            tickCount++;
            if (tickCount % 60 == 0) applyBackgroundSettings();
            if (tickCount % 10 == 0) {
                updateMedia();
                if (System.currentTimeMillis() - lastWeatherAt > WEATHER_INTERVAL) refreshWeather();
            }
            if (tickCount % 15 == 0) updateSuggestChip();
            if (tickCount % 30 == 0) updateGreeting();
            handler.postDelayed(this, 1000);
        }
    };


    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        current = new java.lang.ref.WeakReference<MainActivity>(this);
        NavService.ensureEnabled(this);
        // 桌面启动时拉起独立 Shell（如果已安装）；普通 App 的 BOOT_COMPLETED 会被 ROM skip
        try {
            startForegroundService(new Intent().setClassName(
                    "com.margin.shell", "com.margin.shell.ShellService"));
        } catch (Throwable ignored) { }
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                WindowManager.LayoutParams.FLAG_FULLSCREEN);
        // 首页是常亮屏：系统 30s 屏幕超时/变暗不能再插手，待机变暗只由应用自己的遮罩控制
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        try {
            IntentFilter sf = new IntentFilter();
            sf.addAction(Intent.ACTION_SCREEN_ON);
            sf.addAction(Intent.ACTION_SCREEN_OFF);
            sf.addAction(Intent.ACTION_USER_PRESENT);
            registerReceiver(screenOnReceiver, sf);
        } catch (Throwable ignored) { }
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        setContentView(R.layout.activity_main);

        clock = (TextView) findViewById(R.id.clock);
        date = (TextView) findViewById(R.id.date);
        topdate = (TextView) findViewById(R.id.topdate);
        aurora = (AuroraView) findViewById(R.id.aurora);
        applyBackgroundSettings();
        greeting = (TextView) findViewById(R.id.greeting);
        greetingSub = (TextView) findViewById(R.id.greeting_sub);
        voiceDot = findViewById(R.id.voice_dot);
        voiceTitle = (TextView) findViewById(R.id.voice_title);
        voiceSub = (TextView) findViewById(R.id.voice_sub);
        // 圆点保持静态：60fps 属性动画会让整窗每帧重合成，白烧一个核
        minuteLine = findViewById(R.id.minute_line);
        weatherTemp = (TextView) findViewById(R.id.weather_temp);
        weatherDesc = (TextView) findViewById(R.id.weather_desc);
        weatherCity = (TextView) findViewById(R.id.weather_city);
        weatherMeta = (TextView) findViewById(R.id.weather_meta);
        weatherHiLo = (TextView) findViewById(R.id.weather_hi_lo);
        wxChip1 = (TextView) findViewById(R.id.wx_chip_1);
        wxChip2 = (TextView) findViewById(R.id.wx_chip_2);
        wxChip3 = (TextView) findViewById(R.id.wx_chip_3);
        wxChipsRow = findViewById(R.id.wx_chips_row);
        fpToday = (TextView) findViewById(R.id.fp_today);
        fpWeek = (TextView) findViewById(R.id.fp_week);
        fpStreak = (TextView) findViewById(R.id.fp_streak);
        fpRange = (TextView) findViewById(R.id.fp_range);
        fpHint = (TextView) findViewById(R.id.fp_hint);
        applySavedCity();
        applySavedQWeather();
        weatherCity.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showQrConfig(); }
        });
        weatherCity.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) { showQrConfig(); return true; }
        });
        View weatherCardView = findViewById(R.id.card_weather);
        if (weatherCardView != null) {
            weatherCardView.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(View v) { showQrConfig(); return true; }
            });
        }
        View fpCard = findViewById(R.id.card_footprint);
        if (fpCard != null) {
            fpCard.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(View v) {
                    if (!UsageTracker.hasPermission(MainActivity.this)) {
                        try {
                            startActivity(new Intent(
                                    android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS));
                        } catch (Exception ignored) { }
                        return true;
                    }
                    loadUsageAsync();
                    return true;
                }
            });
        }
        startMemoryJanitor();
        handleLaunchExtras(getIntent());
        loadUsageAsync();
        weatherIcon = (WeatherIconView) findViewById(R.id.weather_icon);
        dayIcons[0] = (WeatherIconView) findViewById(R.id.day_icon_0);
        dayIcons[1] = (WeatherIconView) findViewById(R.id.day_icon_1);
        dayIcons[2] = (WeatherIconView) findViewById(R.id.day_icon_2);
        dayBars[0] = (TempBarView) findViewById(R.id.day_bar_0);
        dayBars[1] = (TempBarView) findViewById(R.id.day_bar_1);
        dayBars[2] = (TempBarView) findViewById(R.id.day_bar_2);
        dayNames[0] = (TextView) findViewById(R.id.day_name_0);
        dayNames[1] = (TextView) findViewById(R.id.day_name_1);
        dayNames[2] = (TextView) findViewById(R.id.day_name_2);
        dayTemps[0] = (TextView) findViewById(R.id.day_temp_0);
        dayTemps[1] = (TextView) findViewById(R.id.day_temp_1);
        dayTemps[2] = (TextView) findViewById(R.id.day_temp_2);
        mediaProgress = (ProgressBar) findViewById(R.id.media_progress);
        mediaCover = (ImageView) findViewById(R.id.media_cover);
        mediaEq = (EqualizerView) findViewById(R.id.media_eq);
        mediaEq.setAccent(0xFF00AEEC);
        mediaCover.setClipToOutline(true);
        mediaCover.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(12));
            }
        });
        footer = (TextView) findViewById(R.id.footer);
        applyBackgroundSettings();
        footprint = (FootprintView) findViewById(R.id.footprint);
        segYear = (TextView) findViewById(R.id.seg_year);
        segMonth = (TextView) findViewById(R.id.seg_month);
        segYear.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { setFootprintMode(false); }
        });
        segMonth.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { setFootprintMode(true); }
        });
        // 首次 applyBackgroundSettings 时 segYear/segMonth 尚未绑定，这里补一次让分段控件跟上夜间模式
        applyBackgroundSettings();
        android.widget.ImageView askOrb = (android.widget.ImageView) findViewById(R.id.ask_orb);
        if (askOrb != null) {
            try {
                askOrb.setImageBitmap(android.graphics.BitmapFactory.decodeStream(
                        getAssets().open("xiaobu.png")));
            } catch (Throwable ignored) { }
        }
        View askBubble = findViewById(R.id.ask_bubble);
        if (askBubble != null) {
            askBubble.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    exitAmbient();
                    showWakeOverlay();
                    Assistant.start(MainActivity.this);
                }
            });
        }
        suggestChip = (TextView) findViewById(R.id.suggest_chip);
        if (suggestChip != null) {
            suggestChip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showSpace(); }
            });
        }
        findViewById(R.id.nav_space).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showSpace(); }
        });
        findViewById(R.id.nav_apps).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showApps(); }
        });
        findViewById(R.id.nav_back).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { navKey("back"); }
        });
        findViewById(R.id.nav_home).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { navKey("home"); }
        });
        mediaState = (TextView) findViewById(R.id.media_state);
        mediaTitle = (TextView) findViewById(R.id.media_title);
        mediaArtist = (TextView) findViewById(R.id.media_artist);
        overlay = findViewById(R.id.overlay);

        applyFonts();

        findViewById(R.id.btn_apps).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showApps(); }
        });
        findViewById(R.id.btn_settings).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { startActivity(new Intent(Settings.ACTION_SETTINGS)); } catch (Exception ignored) { }
            }
        });
        findViewById(R.id.btn_about).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { about(); }
        });
        findViewById(R.id.overlay_close).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { overlay.setVisibility(View.GONE); }
        });
        findViewById(R.id.media_card).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { launchMusic(); }
        });
        findViewById(R.id.media_card).setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                if (!MediaListener.toggle(MainActivity.this)) {
                    android.media.AudioManager am =
                            (android.media.AudioManager) getSystemService(Context.AUDIO_SERVICE);
                    am.dispatchMediaKeyEvent(new android.view.KeyEvent(
                            android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE));
                    am.dispatchMediaKeyEvent(new android.view.KeyEvent(
                            android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE));
                }
                updateMedia();
                return true;
            }
        });
        findViewById(R.id.btn_music).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { launchMusic(); }
        });

        GridView appgrid = (GridView) findViewById(R.id.appgrid);
        adapter = new AppAdapter(this);
        appgrid.setAdapter(adapter);
        appgrid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> parent, View view, int pos, long id) {
                AppInfo info = (AppInfo) adapter.getItem(pos);
                Intent i = getPackageManager().getLaunchIntentForPackage(info.packageName);
                if (i != null) {
                    overlay.setVisibility(View.GONE);
                    try { startActivity(i); } catch (Exception ignored) { }
                }
            }
        });

        if (checkSelfPermission("android.permission.READ_EXTERNAL_STORAGE")
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.READ_EXTERNAL_STORAGE"}, 1);
        }
        animateIn(findViewById(R.id.clock), 0);
        animateIn(date, 40);
        animateIn(findViewById(R.id.bottom_row), 120);
        pressScale(findViewById(R.id.media_card));
        pressScale(findViewById(R.id.btn_apps));
        pressScale(findViewById(R.id.btn_settings));
        pressScale(findViewById(R.id.btn_about));
        loadApps();
        refreshWeather();
        ensureWakePermission();
        handleWakeIntent(getIntent());
    }

    private void ensureWakePermission() {
        if (checkSelfPermission("android.permission.RECORD_AUDIO")
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.RECORD_AUDIO"}, 2);
        } else {
            startWakeService();
        }
    }

    private void startWakeService() {
        if (WakeService.isRunning()) return;
        try {
            startService(new Intent(this, WakeService.class));
        } catch (Exception e) {
            android.util.Log.e("MainActivity", "start WakeService failed", e);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == 2 && results.length > 0
                && results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            startWakeService();
        }
    }


    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    private int dpi(float v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    /** 参考项目 ease-out 的入场：淡入 + 上浮（cubic-bezier(.2,.8,.2,1)）。 */
    private void animateIn(final View v, long delay) {
        if (v == null) return;
        v.setAlpha(0f);
        v.setTranslationY(dp(10));
        v.animate().alpha(1f).translationY(0f)
                .setStartDelay(delay).setDuration(500)
                .setInterpolator(new android.view.animation.PathInterpolator(0.2f, 0.8f, 0.2f, 1f))
                .start();
    }

    /** 卡片按下时轻微收缩，抬手回弹。 */
    private void pressScale(final View v) {
        if (v == null) return;
        v.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View view, MotionEvent e) {
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    view.animate().scaleX(0.985f).scaleY(0.985f).setDuration(90).start();
                } else if (e.getActionMasked() == MotionEvent.ACTION_UP
                        || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                    view.animate().scaleX(1f).scaleY(1f).setDuration(150).start();
                }
                return false;
            }
        });
    }

    private void applyFonts() {
        clock.setTypeface(Fonts.serif(this));
        date.setTypeface(Fonts.sans(this));
        weatherTemp.setTypeface(Fonts.sans(this), android.graphics.Typeface.BOLD);
        weatherDesc.setTypeface(Fonts.sans(this));
        mediaTitle.setTypeface(Fonts.sans(this), android.graphics.Typeface.BOLD);
        mediaArtist.setTypeface(Fonts.sans(this));
    }

    @Override public boolean dispatchTouchEvent(MotionEvent ev) {
        handler.removeCallbacks(idleRunnable);
        long ms = idleMs();
        if (ms > 0) handler.postDelayed(idleRunnable, ms);
        if (ev.getActionMasked() == MotionEvent.ACTION_DOWN && aurora != null
                && !AuroraView.MODE_OFF.equals(aurora.getMode())) {
            aurora.explode(ev.getX(), ev.getY());
        }
        return super.dispatchTouchEvent(ev);
    }

    @Override protected void onResume() {
        super.onResume();
        isForeground = true;
        if (aurora != null) aurora.setPaused(false);
        registerWakeReceiver();
        registerAssistantReceiver();
        registerBackgroundReceiver();
        exitAmbient();
        playEntrance();
        updateGreeting();
        updateSuggestChip();
        handler.removeCallbacks(ticker);
        handler.post(ticker);
        handler.removeCallbacks(idleRunnable);
        long ms = idleMs();
        if (ms > 0) handler.postDelayed(idleRunnable, ms);
    }

    @Override protected void onPause() {
        super.onPause();
        isForeground = false;
        if (aurora != null) aurora.setPaused(true);
        unregisterWakeReceiver();
        unregisterAssistantReceiver();
        unregisterBackgroundReceiver();
        handler.removeCallbacks(ticker);
        handler.removeCallbacks(idleRunnable);
    }

    @Override protected void onDestroy() {
        if (current != null && current.get() == this) current.clear();
        handler.removeCallbacksAndMessages(null);
        unregisterWakeReceiver();
        unregisterAssistantReceiver();
        unregisterBackgroundReceiver();
        try { unregisterReceiver(screenOnReceiver); } catch (Throwable ignored) { }
        if (configServer != null) configServer.stop();
        super.onDestroy();
    }

    private void applyBackgroundSettings() {
        if (aurora == null) return;
        int intensity = com.margin.home.Settings.getInt(this,
                com.margin.home.Settings.KEY_HOME_BG_INTENSITY, 100);
        String effective = NightMode.effectiveBackground(this);
        aurora.setIntensity(Math.max(0, Math.min(100, intensity)) / 100f);
        aurora.setMode(effective);
        applyNightForeground(NightMode.isNightMode(effective));
        ShellStateNotifier.sendIfChanged(this);
    }

    private static boolean isNightMode(String mode) {
        return NightMode.isNightMode(mode);
    }

    /** 在 id 对应的视图上在两套背景资源之间切换。 */
    private void swapBackground(int id, boolean night, int darkRes, int lightRes) {
        View v = findViewById(id);
        if (v != null) v.setBackgroundResource(night ? darkRes : lightRes);
    }

    /** 单色图标着色；彩色位图（问小布光晕、专辑封面）不要走这里。 */
    private void tintIcon(int id, boolean night) {
        android.widget.ImageView v = (android.widget.ImageView) findViewById(id);
        if (v == null) return;
        if (night) v.setColorFilter(Colors.icon(), android.graphics.PorterDuff.Mode.SRC_IN);
        else v.clearColorFilter();
    }

    private void applyNightForeground(boolean night) {
        // 先同步全局语义色，之后新建的面板/列表会直接拿到正确颜色。
        Colors.setNight(night);
        int primary = Colors.primary();
        int secondary = Colors.secondary();
        int faint = Colors.faint();
        if (clock != null) clock.setTextColor(primary);
        if (greeting != null) greeting.setTextColor(primary);
        if (date != null) date.setTextColor(secondary);
        if (topdate != null) topdate.setTextColor(faint);
        if (footer != null) footer.setTextColor(faint);

        // 三张普通主卡片；天气卡由 paintWeatherCard 统一管理（带随天气变色的天空 tint）
        int[] cardIds = {R.id.card_footprint, R.id.card_quick, R.id.media_card};
        for (int id : cardIds) {
            swapBackground(id, night, R.drawable.card_dark, R.drawable.card_light);
        }

        // Quick 四个按钮 + 问小布胶囊 + 各类 chip / 轨道 / 导航栏
        int[] quickIds = {R.id.btn_music, R.id.btn_apps, R.id.btn_settings, R.id.btn_about};
        for (int id : quickIds) {
            swapBackground(id, night, R.drawable.quick_row_dark, R.drawable.quick_row_light);
        }
        swapBackground(R.id.ask_bubble, night, R.drawable.ask_bubble_dark, R.drawable.ask_bubble);
        swapBackground(R.id.weather_city, night, R.drawable.city_chip_dark, R.drawable.city_chip);
        int[] wxChips = {R.id.wx_chip_1, R.id.wx_chip_2, R.id.wx_chip_3};
        for (int id : wxChips) {
            swapBackground(id, night, R.drawable.city_chip_dark, R.drawable.city_chip);
        }
        swapBackground(R.id.suggest_chip, night, R.drawable.suggest_chip_dark, R.drawable.suggest_chip);
        swapBackground(R.id.seg_track, night, R.drawable.seg_track_dark, R.drawable.seg_track);
        swapBackground(R.id.nav_pill, night, R.drawable.pill_light_dark, R.drawable.pill_light);
        swapBackground(R.id.overlay_close, night, R.drawable.pill_light_dark, R.drawable.pill_light);
        swapBackground(R.id.media_cover, night, R.drawable.cover_round_dark, R.drawable.cover_round);
        int[] navIds = {R.id.nav_back, R.id.nav_home, R.id.nav_space, R.id.nav_apps};
        for (int id : navIds) {
            swapBackground(id, night, R.drawable.nav_icon_bg_dark, R.drawable.nav_icon_bg);
            tintIcon(id, night);
        }

        // 分段控件：按当前选中项重设，避免夜间切换把选中态冲掉
        if (segYear != null && segMonth != null) {
            boolean monthMode = footprintMode == 1;
            segYear.setBackgroundResource(monthMode ? R.drawable.seg_off
                    : (night ? R.drawable.seg_on_dark : R.drawable.seg_on));
            segMonth.setBackgroundResource(monthMode
                    ? (night ? R.drawable.seg_on_dark : R.drawable.seg_on)
                    : R.drawable.seg_off);
            segYear.setTextColor(monthMode ? Colors.muted() : Colors.primary());
            segMonth.setTextColor(monthMode ? Colors.primary() : Colors.muted());
        }

        // 应用列表全屏页背景
        View ov = findViewById(R.id.overlay);
        if (ov != null) ov.setBackgroundColor(night ? 0xFF14161A : 0xFFF2F5F4);

        // 天气卡内的无 id 分隔线（纯 View + ColorDrawable）
        View weatherCard = findViewById(R.id.card_weather);
        if (weatherCard instanceof android.view.ViewGroup) {
            applyDivider((android.view.ViewGroup) weatherCard, night);
        }

        // 文字 + TextView 的 drawableStart/drawableRight（Quick 图标都走这里）
        android.view.View contentView = findViewById(android.R.id.content);
        if (contentView != null) applyNightText(contentView);

        // 天气卡背景由 paintWeatherCard 统一重建（含天空 tint），避免被上面覆盖成纯色
        paintWeatherCard();
        // 自绘 View 在 onDraw 里读 Colors，切换后必须手动重绘，否则要等 10 分钟天气刷新才更新
        if (weatherIcon != null) weatherIcon.invalidate();
        for (int i = 0; i < 3; i++) {
            if (dayIcons[i] != null) dayIcons[i].invalidate();
            if (dayBars[i] != null) dayBars[i].invalidate();
        }
        if (footprint != null) footprint.invalidate();

        // 卡片自身已是深色，不再整屏压黑蒙层（会盖掉浅色文字）
        try {
            android.widget.FrameLayout content =
                    (android.widget.FrameLayout) findViewById(android.R.id.content);
            if (content != null) content.setForeground(null);
        } catch (Throwable ignored) { }

        // 深色背景需要浅色状态栏图标
        if (android.os.Build.VERSION.SDK_INT >= 23) {
            android.view.View decor = getWindow().getDecorView();
            int flags = decor.getSystemUiVisibility();
            if (night) flags &= ~android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            else flags |= android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            decor.setSystemUiVisibility(flags);
        }
    }

    /** 只处理无 id 的纯占位 View，避开有 id 的分钟线 / 分段轨道等。 */
    private void applyDivider(android.view.ViewGroup group, boolean night) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View v = group.getChildAt(i);
            if (v.getId() == View.NO_ID && v.getClass() == View.class
                    && v.getBackground() instanceof android.graphics.drawable.ColorDrawable) {
                v.setBackgroundColor(Colors.divider());
            }
            if (v instanceof android.view.ViewGroup) applyDivider((android.view.ViewGroup) v, night);
        }
    }

    private void applyNightText(View view) {
        if (view instanceof TextView) {
            TextView text = (TextView) view;
            int color = text.getCurrentTextColor();
            int mapped = Colors.map(color);
            if (mapped != color) text.setTextColor(mapped);
            // Quick 按钮的 drawableStart / drawableRight 是深色 vector，需跟随模式
            android.graphics.drawable.Drawable[] ds = text.getCompoundDrawables();
            for (int i = 0; i < ds.length; i++) {
                if (ds[i] == null) continue;
                if (Colors.isNight()) {
                    ds[i].setColorFilter(Colors.icon(), android.graphics.PorterDuff.Mode.SRC_IN);
                } else {
                    ds[i].clearColorFilter();
                }
            }
        }
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                applyNightText(group.getChildAt(i));
            }
        }
    }

    private void registerBackgroundReceiver() {
        if (bgReceiverRegistered) return;
        try {
            registerReceiver(bgSettingsReceiver,
                    new IntentFilter(com.margin.home.Settings.ACTION_CHANGED));
            bgReceiverRegistered = true;
        } catch (Throwable ignored) { }
    }

    private void unregisterBackgroundReceiver() {
        if (!bgReceiverRegistered) return;
        try { unregisterReceiver(bgSettingsReceiver); } catch (Throwable ignored) { }
        bgReceiverRegistered = false;
    }

    /** CamWake 点亮屏幕或请求熄屏时同步待机遮罩，避免亮了仍罩一层黑。 */
    public static void onCamWakeEvent(final String event) {
        MainActivity a = current == null ? null : current.get();
        if (a == null) return;
        a.handler.post(new Runnable() {
            @Override public void run() {
                MainActivity a2 = current == null ? null : current.get();
                if (a2 == null) return;
                if ("WAKE".equals(event)) {
                    a2.exitAmbient();
                } else if ("SLEEP_REQUESTED".equals(event)) {
                    a2.enterAmbient();
                }
            }
        });
    }

    /** 控制中心改完“待机变暗”后立即同步：关掉就收起遮罩，打开就重排计时。 */
    public static void onDimPrefsChanged() {
        MainActivity a = current == null ? null : current.get();
        if (a == null) return;
        a.handler.post(new Runnable() {
            @Override public void run() {
                MainActivity a2 = current == null ? null : current.get();
                if (a2 != null) a2.applyDimPrefs();
            }
        });
    }

    /** 控制中心改完“夜间音量”后立即跑一次，避免最多等 2 分钟才恢复音量。 */
    public static void onNightVolumeChanged() {
        MainActivity a = current == null ? null : current.get();
        if (a == null) return;
        a.handler.removeCallbacks(a.nightVolumeTick);
        a.handler.post(a.nightVolumeTick);
    }

    /** Shell 改了夜航模式：桌面重算背景并把新快照推给 Shell。 */
    public static void onNightModeSettingChanged(Context c) {
        MainActivity a = current == null ? null : current.get();
        if (a != null) {
            a.handler.post(new Runnable() {
                @Override public void run() {
                    MainActivity a2 = current == null ? null : current.get();
                    if (a2 != null) a2.applyBackgroundSettings();
                }
            });
        } else if (c != null) {
            ShellStateNotifier.send(c);
        }
    }

    /** 给 Shell 的强调色留出跟随桌面封面的入口；目前用默认蓝。 */
    public static int currentAccent() {
        MainActivity a = current == null ? null : current.get();
        return a == null ? 0xFF00AEEC : a.accentNow;
    }

    private void applyDimPrefs() {
        handler.removeCallbacks(idleRunnable);
        long ms = idleMs();
        if (ms <= 0) {
            if (ambientScrim != null && ambientScrim.getVisibility() == View.VISIBLE) {
                exitAmbient();
            }
            return;
        }
        handler.postDelayed(idleRunnable, ms);
    }

    @Override public void onBackPressed() {
        if (spacePanel != null) {
            hideSpace();
            return;
        }
        if (overlay.getVisibility() == View.VISIBLE) {
            overlay.setVisibility(View.GONE);
        } else {
            super.onBackPressed();
        }
    }

    /** 调试：全屏播一段 assets 里的视频（用来确认素材内容）。 */
    private void showVideoProbe(final String asset) {
        final android.widget.FrameLayout content =
                (android.widget.FrameLayout) findViewById(android.R.id.content);
        if (content == null) return;
        final android.view.TextureView tv = new android.view.TextureView(this);
        final android.widget.FrameLayout holder = new android.widget.FrameLayout(this);
        holder.setBackgroundColor(0xFF000000);
        holder.addView(tv, new android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT));
        content.addView(holder, new android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT));
        holder.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { ((android.view.ViewGroup) v.getParent()).removeView(v); } catch (Exception ignored) { }
            }
        });
        tv.setSurfaceTextureListener(new android.view.TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(android.graphics.SurfaceTexture st, int w, int h) {
                try {
                    android.media.MediaPlayer mp = new android.media.MediaPlayer();
                    android.content.res.AssetFileDescriptor afd = getAssets().openFd(asset);
                    mp.setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getLength());
                    mp.setSurface(new android.view.Surface(st));
                    mp.setLooping(true);
                    mp.setVolume(0f, 0f);
                    mp.prepare();
                    mp.start();
                } catch (Exception e) {
                    android.util.Log.e("VideoProbe", "play fail", e);
                }
            }
            @Override public void onSurfaceTextureSizeChanged(android.graphics.SurfaceTexture st, int w, int h) { }
            @Override public boolean onSurfaceTextureDestroyed(android.graphics.SurfaceTexture st) { return true; }
            @Override public void onSurfaceTextureUpdated(android.graphics.SurfaceTexture st) { }
        });
    }

    private final android.content.BroadcastReceiver spaceReceiver = new android.content.BroadcastReceiver() {
        @Override public void onReceive(android.content.Context c, final android.content.Intent i) {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    if (i != null && ("com.margin.home.CARD".equals(i.getAction())
                            || "com.margin.home.TEST_CARD".equals(i.getAction()))) {
                        String js = i.getStringExtra("json");
                        if (js == null) {
                            String b64 = i.getStringExtra("json_b64");
                            if (b64 != null) {
                                try {
                                    js = new String(android.util.Base64.decode(b64, android.util.Base64.NO_WRAP), "UTF-8");
                                } catch (Exception ignored) { }
                            }
                        }
                        showCard(js);
                    } else if (i != null && "com.margin.home.TEST_SPEAK".equals(i.getAction())) {
                        // 调试：弹面板 + 播一段长文本，用来验证「说完才收」
                        String text = i.getStringExtra("text");
                        if (text == null || text.isEmpty()) {
                            text = "这是一段用来测试的长文本，用来确认小布在把整段话说完之后，"
                                    + "面板才会收起来，而不是说到一半就消失。";
                        }
                        showWakeOverlay();
                        if (wakePanel != null) {
                            wakePanel.setState("speaking");
                            wakePanel.typeReply(text);
                        }
                        CloudTts.speak(MainActivity.this, text);
                        handler.removeCallbacks(wakeDismissWhenTtsDone);
                        handler.postDelayed(wakeDismissWhenTtsDone, 400);
                    } else if (i != null && "com.margin.home.TEST_SCHED".equals(i.getAction())) {
                        String off = i.getStringExtra("off");
                        String on = i.getStringExtra("on");
                        try {
                            int[] o = new int[]{23, 0};
                            int[] n = new int[]{7, 0};
                            if (off != null && off.contains(":")) {
                                String[] p = off.split(":");
                                o = new int[]{Integer.parseInt(p[0]), Integer.parseInt(p[1])};
                            }
                            if (on != null && on.contains(":")) {
                                String[] p = on.split(":");
                                n = new int[]{Integer.parseInt(p[0]), Integer.parseInt(p[1])};
                            }
                            PowerSchedule.save(MainActivity.this, o[0], o[1], n[0], n[1], true);
                        } catch (Throwable ignored) { }
                    } else if (i != null && "com.margin.home.TEST_VIDEO".equals(i.getAction())) {
                        showVideoProbe("xb_demo.mp4");
                    } else {
                        showSpace();
                    }
                }
            });
        }
    };

    private void registerAssistantReceiver() {
        if (assistantReceiver != null) return;
        android.content.IntentFilter sf = new android.content.IntentFilter("com.margin.home.OPEN_SPACE");
        sf.addAction("com.margin.home.TEST_VIDEO");
        sf.addAction("com.margin.home.TEST_SCHED");
        sf.addAction("com.margin.home.TEST_SPEAK");
        sf.addAction("com.margin.home.CARD");
        sf.addAction("com.margin.home.TEST_CARD");
        registerReceiver(spaceReceiver, sf);
        assistantReceiver = new android.content.BroadcastReceiver() {
            @Override public void onReceive(android.content.Context c, android.content.Intent i) {
                final String state = i.getStringExtra("state");
                final String text = i.getStringExtra("text");
                runOnUiThread(new Runnable() {
                    @Override public void run() { applyAssistantState(state, text); }
                });
            }
        };
        registerReceiver(assistantReceiver,
                new android.content.IntentFilter(Assistant.ACTION_STATE));
        try {
            registerReceiver(settingsReceiver,
                    new android.content.IntentFilter(com.margin.home.Settings.ACTION_CHANGED));
        } catch (Throwable ignored) { }
    }

    private void unregisterAssistantReceiver() {
        try { unregisterReceiver(spaceReceiver); } catch (Exception ignored) { }
        try { unregisterReceiver(settingsReceiver); } catch (Exception ignored) { }
        if (assistantReceiver == null) return;
        try { unregisterReceiver(assistantReceiver); } catch (Exception ignored) { }
        assistantReceiver = null;
    }

    /** 云端处理期间：状态胶囊 + 文案 + 工具提示交给 WakePanel。 */
    private void applyAssistantState(String state, String text) {
        if (wakePanel == null) return;
        handler.removeCallbacks(wakeDismiss);
        wakePanel.setState(state);
        if ("user".equals(state)) {
            wakePanel.clearSteps();
            lastStepLabel = null;
            wakePanel.setUser(text);
        }
        else if ("reply".equals(state)) wakePanel.typeReply(text);
        else if ("thinking".equals(state)) {
            // 过程感：思考也显示一颗胶囊（不重复加）
            if (lastStepLabel == null || !lastStepLabel.startsWith("思考")) {
                wakePanel.addStep("思考中");
                lastStepLabel = "思考中";
            }
        }
        else if ("tool".equals(state)) {
            wakePanel.setTool(text);
            // 执行过程胶囊：调用音乐 / 天气…
            if (text != null && !text.trim().isEmpty()) {
                wakePanel.addStep(text.trim());
                lastStepLabel = text.trim();
            }
        }
        else if ("done".equals(state)) {
            wakePanel.setTool("");
            wakePanel.clearChatLater(2600);
            handler.postDelayed(wakeDismissWhenTtsDone, 400);
        }
        if (!"done".equals(state)) handler.postDelayed(wakeDismiss, 60000);
    }

    private void registerWakeReceiver() {
        if (wakeReceiver != null) return;
        wakeReceiver = new android.content.BroadcastReceiver() {
            @Override public void onReceive(android.content.Context c, android.content.Intent i) {
                wakeAndListen();
            }
        };
        registerReceiver(wakeReceiver, new android.content.IntentFilter(WakeService.ACTION_WAKE));
    }

    private void unregisterWakeReceiver() {
        if (wakeReceiver == null) return;
        try { unregisterReceiver(wakeReceiver); } catch (Exception ignored) { }
        wakeReceiver = null;
    }

    private void handleWakeIntent(android.content.Intent intent) {
        if (intent == null) return;
        if (intent.getBooleanExtra("wake", false)) {
            intent.removeExtra("wake");
            wakeAndListen();
        }
        final String ask = intent.getStringExtra("ask_text");
        if (ask != null && !ask.isEmpty()) {
            intent.removeExtra("ask_text");
            showWakeOverlay();
            handler.postDelayed(new Runnable() {
                @Override public void run() { Assistant.testChat(MainActivity.this, ask); }
            }, 400);
        }
    }

    /** 处理开机 / 从通知等外部入口带进来的 reminder、space、briefing。 */
    private void handleLaunchExtras(android.content.Intent intent) {
        if (intent == null) return;
        final String reminder = intent.getStringExtra("reminder");
        if (reminder != null && !reminder.isEmpty()) {
            intent.removeExtra("reminder");
            handler.postDelayed(new Runnable() {
                @Override public void run() { showReminder(reminder); }
            }, 600);
        }
        if (intent.getBooleanExtra("space", false)) {
            intent.removeExtra("space");
            handler.postDelayed(new Runnable() {
                @Override public void run() { showSpace(); }
            }, 400);
        }
        if (intent.getBooleanExtra("briefing", false)) {
            intent.removeExtra("briefing");
            handler.postDelayed(new Runnable() {
                @Override public void run() { showBriefing(); }
            }, 800);
        }
        if (intent.getBooleanExtra("apps", false)) {
            intent.removeExtra("apps");
            handler.postDelayed(new Runnable() {
                @Override public void run() { showApps(); }
            }, 350);
        }
        if (intent.getBooleanExtra("about", false)) {
            intent.removeExtra("about");
            handler.postDelayed(new Runnable() {
                @Override public void run() { about(); }
            }, 350);
        }
    }

    @Override protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleWakeIntent(intent);
        handleLaunchExtras(intent);
    }

    private static final String DEFAULT_CITY_NAME = "本溪";
    private static final String DEFAULT_CITY_CODE = "101070501";
    private static final float DEFAULT_CITY_LAT = 41.2940f;
    private static final float DEFAULT_CITY_LON = 123.7650f;

    /** 从本地配置恢复城市（默认本溪）。 */
    private void applySavedCity() {
        android.content.SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        String code = sp.getString("city_code", DEFAULT_CITY_CODE);
        String name = sp.getString("city_name", DEFAULT_CITY_NAME);
        float lat = sp.getFloat("city_lat", DEFAULT_CITY_LAT);
        float lon = sp.getFloat("city_lon", DEFAULT_CITY_LON);
        weather.setCity(code, name, lat, lon);
        if (weatherCity != null) weatherCity.setText(name);
    }

    /** 和风天气 Key / Host：存在本地配置里，扫码后台页可改。 */
    private void applySavedQWeather() {
        android.content.SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        // 旧版本把和风 Key 存在 margin_home，迁移到 margin_api 统一管理
        if (ApiConfig.qwKey(this).isEmpty()) {
            String oldKey = sp.getString("qw_key", "");
            if (!oldKey.isEmpty()) {
                ApiConfig.put(this, "qw_key", oldKey);
                ApiConfig.put(this, "qw_host", sp.getString("qw_host", ""));
            }
        }
        Weather.appCtx = getApplicationContext();
        CityIndex.init(this);
        weather.setQWeather(ApiConfig.qwKey(this), ApiConfig.qwHost(this));
        applyCardLayout();
        startControlService();
        handler.removeCallbacks(nightVolumeTick);
        handler.postDelayed(nightVolumeTick, 5000);
        try { PowerSchedule.apply(this); } catch (Throwable ignored) { }
    }

    private String qwKey() {
        return ApiConfig.qwKey(this);
    }

    private String qwHost() {
        return ApiConfig.qwHost(this);
    }

    private void saveQWeather(String key, String host) {
        ApiConfig.put(this, "qw_key", key);
        ApiConfig.put(this, "qw_host", host);
    }

    /** 读取系统「使用情况」并刷新足迹卡（后台线程，结果回主线程）。 */
    private void loadUsageAsync() {
        new Thread(new Runnable() {
            @Override public void run() {
                final java.util.TreeMap<String, Integer> map = UsageTracker.load(MainActivity.this);
                final int[] year = UsageTracker.recentMinutes(map, 182);
                final int[] month = UsageTracker.recentMinutes(map, 30);
                final int today = UsageTracker.today(map);
                final int week = UsageTracker.last7(map);
                final int streak = UsageTracker.streak(map);
                final boolean granted = UsageTracker.hasPermission(MainActivity.this);
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        usageDays = map;
                        if (footprint != null) footprint.setData(year, month);
                        if (fpToday != null) fpToday.setText(UsageTracker.formatDuration(today));
                        if (fpWeek != null) fpWeek.setText(UsageTracker.formatDuration(week));
                        if (fpStreak != null) fpStreak.setText(streak > 0 ? streak + " \u5929" : "--");
                        if (fpHint != null) {
                            int filled = 0;
                            for (int v : year) if (v > 0) filled++;
                            if (!granted) {
                                fpHint.setText("\u957f\u6309\u5361\u7247\u5f00\u542f\u300c\u4f7f\u7528\u60c5\u51b5\u300d\u6743\u9650");
                            } else if (filled < 3) {
                                fpHint.setText("\u4eca\u5929\u5f00\u59cb\u8bb0\u5f55 \u00b7 \u6570\u636e\u4f1a\u9010\u65e5\u7d2f\u79ef");
                            } else {
                                fpHint.setText("\u6bcf\u5929\u4e00\u683c \u00b7 \u4eae\u5c4f\u65f6\u957f");
                            }
                        }
                    }
                });
            }
        }, "usage-load").start();
    }

    /** 提醒到点。 */
    private void showReminder(String text) {
        showNotice("\u63d0\u9192", text, true);
    }

    /** 每日播报：先补一次天气，再拼天气/备忘/提醒，卡片 + TTS。 */
    private void showBriefing() {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    if (System.currentTimeMillis() - weather.updatedAt > 30 * 60 * 1000L) {
                        weather.refresh();
                    }
                } catch (Throwable ignored) { }
                final String text = composeBriefing();
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        showNotice("\u65e9\u95f4\u64ad\u62a5", text, false);
                    }
                });
            }
        }, "briefing-compose").start();
    }

    private String composeBriefing() {
        StringBuilder sb = new StringBuilder();
        int hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        String hello = hour < 5 ? "\u591c\u6df1\u4e86" : hour < 9 ? "\u65e9\u4e0a\u597d"
                : hour < 12 ? "\u4e0a\u5348\u597d" : hour < 14 ? "\u4e2d\u5348\u597d"
                : hour < 18 ? "\u4e0b\u5348\u597d" : "\u665a\u4e0a\u597d";
        sb.append(hello).append("\u3002");
        String temp = weather.temp == null ? "" : weather.temp.trim();
        String desc = weather.desc == null ? "" : weather.desc.trim();
        if (!temp.isEmpty() && !temp.startsWith("--")) {
            sb.append("\u5ba4\u5916 ").append(desc).append(" ").append(temp);
            if (weather.dayMin[0] != 0 || weather.dayMax[0] != 0) {
                sb.append("\uff0c\u4eca\u5929 ")
                  .append(Math.round(weather.dayMin[0])).append("~")
                  .append(Math.round(weather.dayMax[0])).append("\u00b0");
            }
            sb.append("\u3002");
        }
        String reminders = Reminders.describe(this);
        if (!reminders.isEmpty()) {
            sb.append("\u4eca\u5929\u6709\u63d0\u9192\uff1a").append(reminders).append("\u3002");
        }
        try {
            org.json.JSONArray arr = new org.json.JSONArray(
                    getSharedPreferences("margin_memo", MODE_PRIVATE).getString("items", "[]"));
            if (arr.length() > 0) {
                sb.append("\u5907\u5fd8 ").append(arr.length()).append(" \u6761\uff1a")
                  .append(arr.optJSONObject(0) == null ? "" : arr.optJSONObject(0).optString("t", ""))
                  .append("\u3002");
            }
        } catch (Exception ignored) { }
        String brief = Briefing.describe(this);
        if (!brief.isEmpty()) sb.append(brief).append("\u3002");
        sb.append("\u5f00\u5fc3\u4e00\u5929\u3002");
        return sb.toString();
    }

    /** 通用通知卡片：标题 + 内容 + 知道了（提醒多一个「再睡 5 分钟」）。 */
    private void showNotice(final String titleText, final String bodyText, boolean snooze) {
        if (reminderOverlay != null) hideReminder();
        android.widget.FrameLayout content =
                (android.widget.FrameLayout) findViewById(android.R.id.content);
        if (content == null) return;

        android.widget.FrameLayout root = new android.widget.FrameLayout(this);
        root.setBackgroundColor(0xD9000000);
        root.setClickable(true);
        root.setOnClickListener(new android.view.View.OnClickListener() {
            @Override public void onClick(android.view.View v) { hideReminder(); }
        });

        android.widget.LinearLayout card = new android.widget.LinearLayout(this);
        card.setOrientation(android.widget.LinearLayout.VERTICAL);
        card.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(Colors.card());
        bg.setCornerRadius(dpi(30));
        card.setBackground(bg);
        card.setPadding(dpi(40), dpi(34), dpi(40), dpi(30));
        card.setElevation(dpi(16));
        android.widget.FrameLayout.LayoutParams clp = new android.widget.FrameLayout.LayoutParams(
                dpi(620), android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.CENTER);
        root.addView(card, clp);

        if ("\u63d0\u9192".equals(titleText)) {
            android.widget.ImageView bell = new android.widget.ImageView(this);
            bell.setImageResource(R.drawable.ic_bell);
            bell.setColorFilter(Colors.primary());
            bell.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
            card.addView(bell, new android.widget.LinearLayout.LayoutParams(dpi(44), dpi(44)));
        } else {
            // 播报用面板自绘的天气图标，比 emoji 更统一
            WeatherIconView icon = new WeatherIconView(this);
            icon.setCode(weather.code);
            android.widget.LinearLayout.LayoutParams ilp =
                    new android.widget.LinearLayout.LayoutParams(dpi(56), dpi(56));
            card.addView(icon, ilp);
        }

        android.widget.TextView label = new android.widget.TextView(this);
        label.setText(titleText);
        label.setTextSize(13);
        label.setLetterSpacing(0.3f);
        label.setTextColor(Colors.muted());
        android.widget.LinearLayout.LayoutParams llp = new android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.topMargin = dpi(8);
        card.addView(label, llp);

        android.widget.TextView msg = new android.widget.TextView(this);
        msg.setText(bodyText);
        msg.setTextSize(22);
        msg.setGravity(android.view.Gravity.CENTER);
        msg.setTextColor(Colors.primary());
        msg.setLineSpacing(dp(7), 1f);
        android.widget.LinearLayout.LayoutParams mlp = new android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = dpi(12);
        card.addView(msg, mlp);

        android.widget.LinearLayout row = new android.widget.LinearLayout(this);
        row.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER);
        android.widget.LinearLayout.LayoutParams rlp = new android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dpi(24);
        card.addView(row, rlp);

        if (snooze) {
            android.widget.TextView later = new android.widget.TextView(this);
            later.setText("\u518d\u7761 5 \u5206\u949f");
            later.setTextSize(15);
            later.setGravity(android.view.Gravity.CENTER);
            later.setTextColor(Colors.primary());
            android.graphics.drawable.GradientDrawable lb = new android.graphics.drawable.GradientDrawable();
            lb.setColor(Colors.chip());
            lb.setCornerRadius(dpi(26));
            later.setBackground(lb);
            android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(
                    dpi(200), dpi(50));
            lp.rightMargin = dpi(12);
            row.addView(later, lp);
            later.setOnClickListener(new android.view.View.OnClickListener() {
                @Override public void onClick(android.view.View v) {
                    Reminders.add(MainActivity.this, System.currentTimeMillis() + 5 * 60 * 1000L,
                            bodyText);
                    hideReminder();
                }
            });
        }

        android.widget.TextView ok = new android.widget.TextView(this);
        ok.setText("\u77e5\u9053\u4e86");
        ok.setTextSize(15);
        ok.setGravity(android.view.Gravity.CENTER);
        ok.setTextColor(0xFFFFFFFF);
        android.graphics.drawable.GradientDrawable okBg = new android.graphics.drawable.GradientDrawable();
        okBg.setColor(0xFF00AEEC);
        okBg.setCornerRadius(dpi(26));
        ok.setBackground(okBg);
        android.widget.LinearLayout.LayoutParams okLp = new android.widget.LinearLayout.LayoutParams(
                dpi(180), dpi(50));
        ok.setOnClickListener(new android.view.View.OnClickListener() {
            @Override public void onClick(android.view.View v) { hideReminder(); }
        });
        row.addView(ok, okLp);

        reminderOverlay = root;
        content.addView(root, new android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT));
        root.setAlpha(0f);
        root.setScaleX(0.96f);
        root.setScaleY(0.96f);
        root.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(240).start();

        try {
            String spoken = "\u63d0\u9192".equals(titleText) ? "\u63d0\u9192\u4f60\uff1a" + bodyText
                    : bodyText;
            CloudTts.speak(this, spoken);
        } catch (Throwable ignored) { }
    }

    private void pauseAmbientForOverlay() {
        if (aurora != null) aurora.setPaused(true);
    }

    private void resumeAmbientAfterOverlay() {
        if (aurora != null && isForeground && wakePanel == null
                && spacePanel == null && qrOverlay == null && reminderOverlay == null) {
            aurora.setPaused(false);
        }
    }

    private void hideReminder() {
        final android.view.View old = reminderOverlay;
        reminderOverlay = null;
        if (old == null) return;
        old.animate().alpha(0f).setDuration(180).withEndAction(new Runnable() {
            @Override public void run() {
                try { ((android.view.ViewGroup) old.getParent()).removeView(old); }
                catch (Exception ignored) { }
            }
        }).start();
    }

    /** 点城市名或长按天气卡：起一个局域网小服务，屏幕显示二维码，手机扫码换城市。 */
    private void showQrConfig() {
        if (qrOverlay != null) { hideQrConfig(); return; }
        pauseAmbientForOverlay();
        if (configServer == null) configServer = new ConfigServer();
        configServer.attach(this);
        final int port = configServer.start(new ConfigServer.Hook() {
            @Override public String currentCityName() { return weather.city; }
            @Override public boolean applyCity(String code, String name, double lat, double lon) {
                if (name == null || name.isEmpty()) return false;
                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                        .putString("city_code", code == null ? "" : code)
                        .putString("city_name", name)
                        .putFloat("city_lat", (float) lat)
                        .putFloat("city_lon", (float) lon)
                        .apply();
                weather.setCity(code, name, lat, lon);
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        weatherCity.setText(weather.city);
                        refreshWeather();
                    }
                });
                return true;
            }
            @Override public String statusLine() {
                return "\u5f53\u524d\u57ce\u5e02\uff1a" + weather.city
                        + " \u00b7 " + weather.temp + " " + weather.desc;
            }
            @Override public String qweatherKey() { return qwKey(); }
            @Override public String qweatherHost() { return qwHost(); }
            @Override public void saveQWeather(String key, String host) {
                MainActivity.this.saveQWeather(key, host);
            }
            @Override public String qwJwtIss() { return ApiConfig.qwJwtIss(MainActivity.this); }
            @Override public String qwJwtSub() { return ApiConfig.qwJwtSub(MainActivity.this); }
            @Override public String qwJwtKid() { return ApiConfig.qwJwtKid(MainActivity.this); }
            @Override public String qwJwtKey() { return ApiConfig.qwJwtKey(MainActivity.this); }
            @Override public void saveQWeatherJwt(String iss, String sub, String kid, String key) {
                ApiConfig.put(MainActivity.this, "qw_jwt_iss", iss);
                ApiConfig.put(MainActivity.this, "qw_jwt_sub", sub);
                ApiConfig.put(MainActivity.this, "qw_jwt_kid", kid);
                ApiConfig.put(MainActivity.this, "qw_jwt_key", key);
            }
            @Override public String versionName() {
                try {
                    return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
                } catch (Throwable t) {
                    return "3.1";
                }
            }
            @Override public void clearLearnedPrefs() {
                try { Prefs.clear(MainActivity.this); } catch (Throwable ignored) { }
            }
            @Override public int dimSeconds() {
                return getSharedPreferences(PREFS, MODE_PRIVATE).getInt("dim_after_sec", 300);
            }
            @Override public void saveDim(int seconds) {
                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                        .putInt("dim_after_sec", seconds).apply();
                handler.removeCallbacks(idleRunnable);
                long ms = idleMs();
                if (ms > 0) handler.postDelayed(idleRunnable, ms);
            }
            @Override public String doubaoKey() {
                return ApiConfig.doubaoKey(MainActivity.this);
            }
            @Override public String doubaoAppId() {
                return ApiConfig.doubaoAppId(MainActivity.this);
            }
            @Override public String ttsVoice() {
                return ApiConfig.ttsVoice(MainActivity.this);
            }
            @Override public String asrResource() {
                return ApiConfig.asrResource(MainActivity.this);
            }
            @Override public void saveDoubao(String appId, String key, String voice, String asrRes) {
                ApiConfig.put(MainActivity.this, "db_appid", appId);
                ApiConfig.put(MainActivity.this, "db_key", key);
                ApiConfig.put(MainActivity.this, "db_voice", voice);
                ApiConfig.put(MainActivity.this, "db_asr_res", asrRes);
            }
            @Override public String deepseekKey() {
                return ApiConfig.dsKey(MainActivity.this);
            }
            @Override public String deepseekBase() {
                return ApiConfig.dsBaseRaw(MainActivity.this);
            }
            @Override public void saveDeepSeek(String key, String base) {
                ApiConfig.put(MainActivity.this, "ds_key", key);
                ApiConfig.put(MainActivity.this, "ds_base", base);
            }
        });
        String ip = ConfigServer.localIpAddress();
        String url = port > 0 && ip != null ? ConfigServer.url(ip, port) : "";

        android.widget.FrameLayout root = new android.widget.FrameLayout(this);
        root.setBackgroundColor(0xC0000000);
        root.setClickable(true);
        root.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { hideQrConfig(); }
        });

        android.widget.LinearLayout card = new android.widget.LinearLayout(this);
        card.setOrientation(android.widget.LinearLayout.VERTICAL);
        card.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(Colors.card());
        bg.setCornerRadius(dpi(28));
        card.setBackground(bg);
        card.setPadding(dpi(28), dpi(24), dpi(28), dpi(22));
        card.setElevation(dpi(12));
        android.widget.FrameLayout.LayoutParams clp = new android.widget.FrameLayout.LayoutParams(
                dpi(420), android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.CENTER);
        root.addView(card, clp);

        android.widget.TextView title = new android.widget.TextView(this);
        title.setText("扫码配置");
        title.setTextSize(20);
        title.setTypeface(Fonts.serif(this), android.graphics.Typeface.ITALIC);
        title.setTextColor(Colors.primary());
        card.addView(title);

        android.widget.TextView sub = new android.widget.TextView(this);
        sub.setText("手机连同一个 Wi-Fi，扫码后点城市即时生效");
        sub.setTextSize(12);
        sub.setTextColor(Colors.faint());
        sub.setGravity(android.view.Gravity.CENTER);
        android.widget.LinearLayout.LayoutParams slp = new android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dpi(6);
        card.addView(sub, slp);

        final android.widget.ImageView qr = new android.widget.ImageView(this);
        qr.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        android.widget.LinearLayout.LayoutParams qlp = new android.widget.LinearLayout.LayoutParams(
                dpi(280), dpi(280));
        qlp.topMargin = dpi(14);
        card.addView(qr, qlp);

        final android.widget.TextView addr = new android.widget.TextView(this);
        addr.setText(url.isEmpty() ? "没拿到局域网 IP，请检查 Wi-Fi" : url);
        addr.setTextSize(13);
        addr.setTextColor(0xFF00AEEC);
        addr.setGravity(android.view.Gravity.CENTER);
        addr.setTypeface(android.graphics.Typeface.MONOSPACE);
        android.widget.LinearLayout.LayoutParams alp = new android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.topMargin = dpi(10);
        card.addView(addr, alp);

        android.widget.TextView tip = new android.widget.TextView(this);
        tip.setText("长按任意处关闭");
        tip.setTextSize(11);
        tip.setTextColor(0xFF9A9CA2);
        tip.setGravity(android.view.Gravity.CENTER);
        android.widget.LinearLayout.LayoutParams tlp = new android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dpi(8);
        card.addView(tip, tlp);

        qrOverlay = root;
        android.widget.FrameLayout content =
                (android.widget.FrameLayout) findViewById(android.R.id.content);
        content.addView(root, new android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT));
        root.setAlpha(0f);
        root.animate().alpha(1f).setDuration(200).start();
        if (!url.isEmpty()) loadQrBitmap(url, qr, addr);
    }

    private void hideQrConfig() {
        final View old = qrOverlay;
        qrOverlay = null;
        if (configServer != null) configServer.stop();
        if (old != null) {
            old.animate().alpha(0f).setDuration(160).withEndAction(new Runnable() {
                @Override public void run() {
                    try { ((android.view.ViewGroup) old.getParent()).removeView(old); }
                    catch (Exception ignored) { }
                    resumeAmbientAfterOverlay();
                }
            }).start();
        } else {
            resumeAmbientAfterOverlay();
        }
    }

    /** 用在线二维码服务生成图（设备有网；失败就退回显示地址）。 */
    private void loadQrBitmap(final String target, final android.widget.ImageView iv,
                              final android.widget.TextView fallback) {
        new Thread(new Runnable() {
            @Override public void run() {
                Bitmap bm = null;
                try {
                    String q = "https://api.qrserver.com/v1/create-qr-code/?size=440x440&margin=0&data="
                            + java.net.URLEncoder.encode(target, "UTF-8");
                    java.net.HttpURLConnection c =
                            (java.net.HttpURLConnection) new java.net.URL(q).openConnection();
                    c.setConnectTimeout(6000);
                    c.setReadTimeout(6000);
                    java.io.InputStream in = c.getInputStream();
                    java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[4096];
                    int n;
                    while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                    in.close();
                    byte[] data = bos.toByteArray();
                    bm = android.graphics.BitmapFactory.decodeByteArray(data, 0, data.length);
                } catch (Exception ignored) { }
                final Bitmap out = bm;
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (out != null) {
                            iv.setImageBitmap(out);
                        } else if (fallback != null) {
                            fallback.setText(target + "\n\uff08\u4e8c\u7ef4\u7801\u751f\u6210\u5931\u8d25\uff0c\u624b\u52a8\u8f93\u5165\u4e0a\u9762\u5730\u5740\uff09");
                        }
                    }
                });
            }
        }, "qr-load").start();
    }

    /**
     * 后台清理：定时回收用不到的后台进程。
     *
     * 这台机器只有 1G 内存，系统设置/相机/爱奇艺这些常驻缓存进程各占 80-100MB，
     * 放着不管就会把可用内存挤到几十兆、把音乐 App 挤进 swap。
     * 只 kill 后台进程（用户正在用的/前台服务不受影响）。
     */
    private void startMemoryJanitor() {
        final String[] pkgs = {
                "com.android.settings",
                "com.mediatek.camera",
                "com.qiyi.video.speaker",
                "com.baidu.duershow.camera",
                "com.estrongs.android.pop",
                "com.dangbeimarket"
        };
        handler.postDelayed(new Runnable() {
            @Override public void run() {
                try {
                    android.app.ActivityManager am =
                            (android.app.ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
                    for (String pkg : pkgs) {
                        try { am.killBackgroundProcesses(pkg); } catch (Throwable ignored) { }
                    }
                } catch (Throwable ignored) { }
                handler.postDelayed(this, 30 * 60 * 1000L);
            }
        }, 5 * 60 * 1000L);
    }

    /** 首页那条主动建议（天气驱动）。 */
    private void updateSuggestChip() {
        if (suggestChip == null) return;
        if (weather.updatedAt == 0L) {
            suggestChip.setVisibility(View.GONE);
            return;
        }
        String text = Suggestions.chipText(this, weather);
        if (text.isEmpty()) {
            suggestChip.setVisibility(View.GONE);
            return;
        }
        if (!text.contentEquals(suggestChip.getText())) suggestChip.setText(text);
        suggestChip.setVisibility(View.VISIBLE);
    }

    /** 小布空间页：建议 / 待办 / 备忘 / 记忆 / 正在听。 */
    private void showSpace() {
        if (spacePanel != null) {
            // 引用还在但已经从窗口摘掉（Activity 重建等）：当作已关闭
            if (spacePanel.getParent() != null) return;
            spacePanel = null;
        }
        pauseAmbientForOverlay();
        SpacePanel.Data d = new SpacePanel.Data();
        d.suggestions = Suggestions.compute(this, weather);
        java.util.List<Reminders.Item> rs = Reminders.load(this);
        java.util.TreeMap<Long, String> sorted = new java.util.TreeMap<Long, String>();
        for (Reminders.Item it : rs) {
            if (it.at > System.currentTimeMillis()) sorted.put(it.at, it.text);
        }
        for (java.util.Map.Entry<Long, String> e : sorted.entrySet()) {
            SpacePanel.Todo td = new SpacePanel.Todo();
            td.label = new java.text.SimpleDateFormat("HH:mm", java.util.Locale.CHINA)
                    .format(new java.util.Date(e.getKey())) + "\u3000" + e.getValue();
            td.at = e.getKey();
            td.reminder = true;
            d.todoItems.add(td);
        }
        try {
            org.json.JSONArray memo = new org.json.JSONArray(
                    getSharedPreferences("margin_memo", MODE_PRIVATE).getString("items", "[]"));
            for (int i = 0; i < memo.length() && i < 4; i++) {
                org.json.JSONObject o = memo.optJSONObject(i);
                if (o == null) continue;
                SpacePanel.Todo td = new SpacePanel.Todo();
                td.label = "\u00b7 " + o.optString("t", "");
                td.memoIndex = i;
                td.reminder = false;
                d.todoItems.add(td);
            }
        } catch (Exception ignored) { }
        d.cover = coverBitmap;
        d.onTodoDone = new SpacePanel.OnTodoDone() {
            @Override public void done(SpacePanel.Todo td) {
                if (td.reminder) {
                    Reminders.cancelAt(MainActivity.this, td.at);
                } else {
                    removeMemoAt(td.memoIndex);
                }
            }
        };
        d.onIgnoreSuggestion = new SpacePanel.OnSuggestionIgnore() {
            @Override public void ignore(String id) {
                Suggestions.ignore(MainActivity.this, id);
            }
        };
        d.prefs = Prefs.items(this, 4);
        d.weather = weather;
        d.songTitle = mediaTitle == null ? "" : mediaTitle.getText().toString();
        d.songArtist = mediaArtist == null ? "" : mediaArtist.getText().toString();
        d.onClose = new Runnable() {
            @Override public void run() { hideSpace(); }
        };
        d.onAsk = new Runnable() {
            @Override public void run() {
                hideSpace();
                handler.postDelayed(new Runnable() {
                    @Override public void run() { Assistant.start(MainActivity.this); }
                }, 260);
            }
        };
        d.onPlay = new Runnable() {
            @Override public void run() {
                hideSpace();
                handler.postDelayed(new Runnable() {
                    @Override public void run() {
                        Assistant.testChat(MainActivity.this, "\u653e\u70b9\u97f3\u4e50");
                    }
                }, 240);
            }
        };
        d.onWeather = new Runnable() {
            @Override public void run() {
                hideSpace();
                handler.postDelayed(new Runnable() {
                    @Override public void run() {
                        Assistant.testChat(MainActivity.this, "\u4eca\u5929\u5929\u6c14\u600e\u4e48\u6837");
                    }
                }, 240);
            }
        };

        final SpacePanel panel = new SpacePanel(this, d);
        spacePanel = panel;
        android.widget.FrameLayout content =
                (android.widget.FrameLayout) findViewById(android.R.id.content);
        content.addView(panel, new android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT));
        panel.setAlpha(0f);
        panel.setTranslationY(dp(18));
        panel.animate().alpha(1f).translationY(0f).setDuration(320).start();
        panel.playIntro();
    }

    /** 勾选完成备忘：从 JSON 里摘掉那一条。 */
    private void removeMemoAt(int index) {
        try {
            android.content.SharedPreferences sp = getSharedPreferences("margin_memo", MODE_PRIVATE);
            org.json.JSONArray old = new org.json.JSONArray(sp.getString("items", "[]"));
            org.json.JSONArray out = new org.json.JSONArray();
            for (int i = 0; i < old.length(); i++) {
                if (i == index) continue;
                org.json.JSONObject o = old.optJSONObject(i);
                if (o != null) out.put(o);
            }
            sp.edit().putString("items", out.toString()).apply();
        } catch (Exception ignored) { }
    }

    /** 百变卡片：JSON → CardPanel。 */
    private void showCard(String json) {
        if (json == null || json.isEmpty()) return;
        try {
            final org.json.JSONObject spec = new org.json.JSONObject(json);
            cardPanel = new CardPanel(this, spec, new CardPanel.ActionHandler() {
                @Override public void onAction(String action, String arg) {
                    if ("close".equals(action)) {
                        if (cardPanel != null) cardPanel.dismiss();
                        return;
                    }
                    if ("speak".equals(action)) { CloudTts.speak(MainActivity.this, arg); return; }
                    if (cardPanel != null) cardPanel.dismiss();
                    if (arg != null && !arg.isEmpty()) Assistant.testChat(MainActivity.this, arg);
                }
            });
            android.widget.FrameLayout content =
                    (android.widget.FrameLayout) findViewById(android.R.id.content);
            if (content == null) return;
            content.addView(cardPanel, new android.widget.FrameLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT));
            cardPanel.playIntro();
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString("last_card", json).apply();
        } catch (Exception ignored) { }
    }

    private void hideSpace() {
        final SpacePanel old = spacePanel;
        spacePanel = null;
        if (old == null) { resumeAmbientAfterOverlay(); return; }
        old.animate().alpha(0f).setDuration(200).withEndAction(new Runnable() {
            @Override public void run() {
                try { ((android.view.ViewGroup) old.getParent()).removeView(old); }
                catch (Exception ignored) { }
                resumeAmbientAfterOverlay();
            }
        }).start();
    }

    private long idleMs() {
        int sec = getSharedPreferences(PREFS, MODE_PRIVATE).getInt("dim_after_sec", 300);
        if (sec <= 0) return 0L;
        return Math.max(30, sec) * 1000L;
    }

    /** 到点时先看看是不是不该打扰：面板开着、音乐在放、抽屉在开，都推迟。 */
    private void maybeDim() {
        long ms = idleMs();
        if (ms <= 0) return;
        boolean busy = (wakePanel != null) || (spacePanel != null) || (cardPanel != null)
                || isMusicPlaying() || !MainActivity.isForeground;
        if (busy) {
            handler.postDelayed(idleRunnable, 30000L);
            return;
        }
        enterAmbient();
    }

    /** 以音乐 App 自己报的 playing 为准：AudioManager.isMusicActive 在暂停后仍可能为 true。 */
    private boolean isMusicPlaying() {
        try {
            android.database.Cursor c = getContentResolver().query(
                    android.net.Uri.parse("content://com.md3music.md3music.tv.nowplaying/now"),
                    new String[]{"json"}, null, null, null);
            if (c == null) return false;
            try {
                if (!c.moveToFirst()) return false;
                String json = c.getString(0);
                return json != null && json.contains("\"playing\":true");
            } finally {
                c.close();
            }
        } catch (Throwable t) {
            return false;
        }
    }

    /** 待机变暗：盖一层半透明黑，轻点任意处恢复。 */
    private void enterAmbient() {
        if (aurora != null) aurora.setPaused(true);
        handler.removeCallbacks(ticker);
        // 进入待机即请 CamWake 在亮屏下开始画面监测（动态背景已暂停，帧差不被污染）；
        // 总开关关闭时跳过；有人靠近触发 WAKE 时由 CamWake 自动回收，这里超时只是兜底。
        if (com.margin.home.Settings.getBool(this, com.margin.home.Settings.KEY_MOTION_WAKE, true)) {
            try {
                CamWakeReceiver.requestMonitor(this, true,
                        CamWakeReceiver.EXTERNAL_MONITOR_DURATION_MS);
            } catch (Throwable t) {
                android.util.Log.w("CamWakeReceiver", "requestMonitor failed", t);
            }
        }
        if (ambientScrim == null) {
            ambientScrim = new View(this);
            ambientScrim.setBackgroundColor(0x66000000);
            ambientScrim.setClickable(true);
            ambientScrim.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { exitAmbient(); }
            });
            android.widget.FrameLayout content =
                    (android.widget.FrameLayout) findViewById(android.R.id.content);
            if (content == null) return;
            content.addView(ambientScrim, new android.widget.FrameLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT));
            ambientScrim.setAlpha(0f);
        }
        ambientScrim.setVisibility(View.VISIBLE);
        ambientScrim.animate().alpha(1f).setDuration(700).start();
    }

    private void exitAmbient() {
        if (ambientScrim == null || ambientScrim.getVisibility() != View.VISIBLE) return;
        if (aurora != null) aurora.setPaused(false);
        // 退出待机（用户轻点或 WAKE 事件）：立即撤回外部监测请求，释放相机。
        try {
            CamWakeReceiver.requestMonitor(this, false, 0L);
        } catch (Throwable t) {
            android.util.Log.w("CamWakeReceiver", "requestMonitor(false) failed", t);
        }
        ambientScrim.animate().alpha(0f).setDuration(260).withEndAction(new Runnable() {
            @Override public void run() {
                if (ambientScrim != null) ambientScrim.setVisibility(View.GONE);
            }
        }).start();
        handler.removeCallbacks(idleRunnable);
        long ms = idleMs();
        if (ms > 0) handler.postDelayed(idleRunnable, ms);
        handler.removeCallbacks(ticker);
        handler.post(ticker);
    }

    /** 首页入场：三张卡片 + 播放条依次上浮淡入，避免每次回到桌面都是硬切。 */
    /**
     * 夜间自动音量：进入时段时压一次音量，时段结束恢复。
     *
     * 修过的坑：
     * 1. 音量范围不是 0-15 而是 0-100（MTK），按 0-15 硬写会把声音压到几乎静音；
     * 2. 之前每 2 分钟都重新压一次，用户手动调大又被压回去，感觉「音量自己变小」。
     *    现在只在进入时段时压一次，用户手动改过就不再管。
     */
    private final Runnable nightVolumeTick = new Runnable() {
        @Override public void run() {
            try {
                android.content.SharedPreferences p =
                        getSharedPreferences("margin_home", MODE_PRIVATE);
                boolean enabled = com.margin.home.Settings.getBool(MainActivity.this,
                        com.margin.home.Settings.KEY_MUSIC_NIGHT_VOL, false);
                int level = com.margin.home.Settings.getInt(MainActivity.this,
                        com.margin.home.Settings.KEY_MUSIC_NIGHT_VOLUME, 4);
                String startS = NightMode.start(MainActivity.this);
                String endS = NightMode.end(MainActivity.this);

                android.media.AudioManager am =
                        (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
                if (am == null) { handler.postDelayed(this, 120000); return; }

                int max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC);
                int cur = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC);
                java.util.Calendar now = java.util.Calendar.getInstance();
                int minutes = now.get(java.util.Calendar.HOUR_OF_DAY) * 60
                        + now.get(java.util.Calendar.MINUTE);
                int sMin = parseHm(startS, 22 * 60);
                int eMin = parseHm(endS, 7 * 60);
                boolean inRange = sMin > eMin
                        ? (minutes >= sMin || minutes < eMin)
                        : (minutes >= sMin && minutes < eMin);

                boolean applied = p.getBoolean("night_vol_applied", false);
                int target = (int) Math.max(1, Math.round(max * (level / 16f)));

                if (!enabled) {
                    if (applied) {
                        // 关了开关就把音量还回去；但用户已经手动静音/改过音量时别乱恢复
                        int prev = p.getInt("night_vol_prev", -1);
                        int t = p.getInt("night_vol_target", target);
                        if (prev >= 0 && cur > 0 && cur == t) {
                            am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, prev, 0);
                        }
                        p.edit().remove("night_vol_applied").remove("night_vol_prev")
                                .remove("night_vol_target").apply();
                        android.util.Log.i("NightVolume", "disabled, restored=" + prev);
                    }
                } else if (inRange && !applied) {
                    // 用户手动静音时不要自动把音量抬到夜间档，也不要记录
                    if (cur > 0) {
                        p.edit()
                                .putBoolean("night_vol_applied", true)
                                .putInt("night_vol_prev", cur)
                                .putInt("night_vol_target", target)
                                .apply();
                        if (cur > target) {
                            am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, target, 0);
                        }
                        android.util.Log.i("NightVolume", "enter window: " + cur + " -> " + target
                                + " (max " + max + ")");
                    }
                } else if (inRange && applied) {
                    // 用户自己调过音量就别再压回去
                    int t = p.getInt("night_vol_target", target);
                    if (cur != t) {
                        p.edit().remove("night_vol_applied").remove("night_vol_prev")
                                .remove("night_vol_target").apply();
                        android.util.Log.i("NightVolume", "user changed volume to " + cur
                                + ", stop enforcing");
                    }
                } else if (!inRange && applied) {
                    int prev = p.getInt("night_vol_prev", -1);
                    int t = p.getInt("night_vol_target", target);
                    if (prev >= 0 && prev <= max && cur > 0 && cur == t) {
                        am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, prev, 0);
                    }
                    p.edit().remove("night_vol_applied").remove("night_vol_prev")
                            .remove("night_vol_target").apply();
                    android.util.Log.i("NightVolume", "exit window, restored " + prev);
                }
            } catch (Throwable t) {
                android.util.Log.w("NightVolume", "tick failed", t);
            }
            handler.postDelayed(this, 120000);
        }
    };

    private static int parseHm(String s2, int def) {
        try {
            String[] parts = s2.trim().split(":");
            return Integer.parseInt(parts[0].trim()) * 60
                    + (parts.length > 1 ? Integer.parseInt(parts[1].trim()) : 0);
        } catch (Throwable t) {
            return def;
        }
    }

    /** 按 Settings 里的卡片顺序重排 / 隐藏卡片。 */
    /** 配置改了立刻重排卡片，不用重启。 */
    private final android.content.BroadcastReceiver settingsReceiver =
            new android.content.BroadcastReceiver() {
                @Override public void onReceive(android.content.Context c, android.content.Intent i) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() { applyCardLayout(); }
                    });
                }
            };

    /** 拉起全局控制中心的服务（顶部热区 + 浮层）。 */
    private void startControlService() {
        try {
            startService(new android.content.Intent(this, ControlService.class));
        } catch (Throwable t) {
            android.util.Log.w("MainActivity", "control service failed", t);
        }
    }

    private void applyCardLayout() {
        try {
            String layout = com.margin.home.Settings.getString(this,
                    com.margin.home.Settings.KEY_CARDS, com.margin.home.Settings.DEFAULT_CARDS);
            java.util.List<String> order = new java.util.ArrayList<String>();
            for (String x : layout.split(",")) {
                if (!x.trim().isEmpty()) order.add(x.trim());
            }
            final String[][] cards = {
                    {"footprint", "card_footprint"},
                    {"weather", "card_weather"},
                    {"quick", "card_quick"},
            };
            android.view.View first = findViewById(R.id.card_footprint);
            if (first != null && first.getParent() instanceof android.widget.LinearLayout) {
                android.widget.LinearLayout row = (android.widget.LinearLayout) first.getParent();
                // 关键：卡片之间原本靠 XML 里的 14dp 占位 View 撑开，重排时不能只搬卡片，
                // 否则占位 View 留在原地，卡片就挤在一起。整行清空后按顺序重建。
                java.util.Map<String, android.view.View> views =
                        new java.util.HashMap<String, android.view.View>();
                java.util.Map<String, android.view.ViewGroup.LayoutParams> lps =
                        new java.util.HashMap<String, android.view.ViewGroup.LayoutParams>();
                for (String[] c : cards) {
                    android.view.View v = findViewById(getResources().getIdentifier(
                            c[1], "id", getPackageName()));
                    if (v == null) continue;
                    android.view.ViewGroup.LayoutParams lp = v.getLayoutParams();
                    if (lp != null) {
                        lps.put(c[0], new android.widget.LinearLayout.LayoutParams(
                                (android.widget.LinearLayout.LayoutParams) lp));
                    }
                    views.put(c[0], v);
                }
                row.removeAllViews();
                boolean firstAdded = true;
                for (String key : order) {
                    android.view.View v = views.remove(key);
                    if (v == null) continue;
                    if (!firstAdded) row.addView(makeGap(Math.round(getResources().getDisplayMetrics().density * 14)));
                    firstAdded = false;
                    android.view.ViewGroup.LayoutParams lp = lps.get(key);
                    v.setVisibility(android.view.View.VISIBLE);
                    if (lp != null) {
                        android.util.Log.i("CardLayout", key + " w=" + lp.width + " h=" + lp.height
                                + (lp instanceof android.widget.LinearLayout.LayoutParams
                                   ? (" weight=" + ((android.widget.LinearLayout.LayoutParams) lp).weight) : ""));
                        row.addView(v, lp);
                    }
                    else row.addView(v);
                }
                // 配置里没提到的卡：不显示
                for (android.view.View v : views.values()) {
                    v.setVisibility(android.view.View.GONE);
                }
            }
            android.view.View media = findViewById(R.id.media_card);
            if (media != null) {
                media.setVisibility(order.contains("media") || order.isEmpty()
                        ? android.view.View.VISIBLE : android.view.View.GONE);
            }
            android.view.View pill = findViewById(R.id.ask_bubble);
            if (pill != null) {
                pill.setVisibility(order.contains("pill") || order.isEmpty()
                        ? android.view.View.VISIBLE : android.view.View.GONE);
            }
        } catch (Throwable t) {
            android.util.Log.w("MainActivity", "applyCardLayout failed", t);
        }
    }

    /** 卡片之间的 14dp 占位（跟 XML 里的 spacer 一致）。 */
    private android.view.View makeGap(int widthPx) {
        android.view.View gap = new android.view.View(this);
        gap.setLayoutParams(new android.widget.LinearLayout.LayoutParams(widthPx, 1));
        return gap;
    }

    private void playEntrance() {
        int[] ids = {R.id.card_footprint, R.id.card_weather, R.id.card_quick, R.id.media_card};
        for (int i = 0; i < ids.length; i++) {
            View v = findViewById(ids[i]);
            if (v == null) continue;
            v.setAlpha(0f);
            v.setTranslationY(dp(16));
            v.animate().alpha(1f).translationY(0f)
                    .setStartDelay(i * 45L)
                    .setDuration(430)
                    .setInterpolator(new android.view.animation.PathInterpolator(0.2f, 0.8f, 0.2f, 1f))
                    .start();
        }
    }

    /** 右上角问候语 + 室外温度，随小时和天气变化。 */
    /** 日期 + 天气：11月22日 星期日 · 多云 -0.3° */
    private CharSequence dateLine(java.util.Date now) {
        // 天气已经在天气卡里，日期行不再重复天气。
        return dateFmt.format(now).toUpperCase(Locale.CHINA);
    }

    private void updateGreeting() {
        if (greeting == null) return;
        int hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        String g;
        if (hour < 5) g = "夜深了";
        else if (hour < 9) g = "早上好";
        else if (hour < 12) g = "上午好";
        else if (hour < 14) g = "中午好";
        else if (hour < 18) g = "下午好";
        else g = "晚上好";
        if (!g.equals(greeting.getText().toString())) greeting.setText(g);

        String temp = weatherTemp == null ? "--" : weatherTemp.getText().toString().trim();
        String desc = weatherDesc == null ? "" : weatherDesc.getText().toString().trim();
        String sub;
        if (!temp.isEmpty() && !temp.startsWith("--") && !temp.startsWith("·")) {
            sub = "室外 " + temp + (desc.isEmpty() || desc.equals("--") ? "" : " · " + desc);
        } else {
            sub = "今天也辛苦了";
        }
        if (!sub.equals(greetingSub.getText().toString())) greetingSub.setText(sub);
    }

    /** 右上角语音状态：待命 / 正在对话 / 未启动。只在状态变化时改 UI。 */
    private void updateVoiceStatus() {
        if (voiceTitle == null) return;
        boolean busy = Assistant.isBusy();
        boolean listening = WakeService.isRunning();
        String title;
        String sub;
        int color;
        if (busy) {
            title = "正在对话";
            sub = "说完自动结束";
            color = 0xFF00AEEC;
        } else if (listening) {
            title = "语音待命";
            sub = "说「小布小布」唤醒";
            color = Colors.secondary();
        } else {
            title = "语音未启动";
            sub = "检查唤醒服务";
            color = Colors.faint();
        }
        if (!title.equals(voiceTitle.getText().toString())) {
            voiceTitle.setText(title);
            voiceTitle.setTextColor(color);
        }
        if (voiceSub != null && !sub.equals(voiceSub.getText().toString())) voiceSub.setText(sub);
        if (voiceDot != null) {
            int vis = listening || busy ? View.VISIBLE : View.INVISIBLE;
            if (voiceDot.getVisibility() != vis) voiceDot.setVisibility(vis);
        }
    }

    /** 唤醒入口：同一次唤醒会被广播与 Intent 两条路各触发一次，去重后只起一次会话。 */
    private void wakeAndListen() {
        exitAmbient();
        showWakeOverlay();
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastWakeAt < 700) return;
        lastWakeAt = now;
        Assistant.start(this);
    }

    /** 唤醒后的桌面反馈：半透明柔光底 + 中央玻璃卡片（见 WakePanel）。 */
    private void showWakeOverlay() {
        android.widget.FrameLayout content =
                (android.widget.FrameLayout) findViewById(android.R.id.content);
        if (content == null) return;
        pauseAmbientForOverlay();
        handler.removeCallbacks(wakeDismiss);
        if (wakePanel != null) {
            handler.postDelayed(wakeDismiss, 60000);
            return;
        }
        WakePanel panel = new WakePanel(this);
        panel.setOnClickListener(new android.view.View.OnClickListener() {
            @Override public void onClick(android.view.View v) { hideWakeOverlay(); }
        });
        wakePanel = panel;
        content.addView(panel, new android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT));
        android.util.Log.i("WakeUI", "show panel");
        panel.show();
        handler.postDelayed(wakeDismiss, 60000);
    }

    private void hideWakeOverlay() {
        android.util.Log.i("WakeUI", "hide panel");
        handler.removeCallbacks(wakeDismiss);
        final WakePanel old = wakePanel;
        if (old == null) { resumeAmbientAfterOverlay(); return; }
        wakePanel = null;
        Assistant.cancel();
        old.dismiss(new Runnable() {
            @Override public void run() {
                try { ((android.view.ViewGroup) old.getParent()).removeView(old); } catch (Exception ignored) { }
                resumeAmbientAfterOverlay();
            }
        });
    }

    private void showApps() {
        if (!appsLoaded) loadApps();
        overlay.setVisibility(View.VISIBLE);
    }

    private void loadApps() {
        new Thread(new Runnable() {
            @Override public void run() {
                PackageManager pm = getPackageManager();
                Intent main = new Intent(Intent.ACTION_MAIN, null);
                main.addCategory(Intent.CATEGORY_LAUNCHER);
                List<ResolveInfo> ris = pm.queryIntentActivities(main, 0);
                final ArrayList<AppInfo> list = new ArrayList<AppInfo>();
                for (int i = 0; i < ris.size(); i++) {
                    ResolveInfo ri = ris.get(i);
                    String pkg = ri.activityInfo.packageName;
                    if (pkg.equals(getPackageName())) continue;
                    list.add(new AppInfo(pkg, ri.loadLabel(pm).toString(), ri.loadIcon(pm)));
                }
                Collections.sort(list, new Comparator<AppInfo>() {
                    @Override public int compare(AppInfo a, AppInfo b) {
                        return a.label.compareToIgnoreCase(b.label);
                    }
                });
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        adapter.setData(list);
                        appsLoaded = true;
                    }
                });
            }
        }).start();
    }

    /** 天气卡：白底 + 顶部一层随天气变色的天空光（颜色和空间页同一套）。 */
    private void paintWeatherCard() {
        View card = findViewById(R.id.card_weather);
        if (card == null) return;
        int sky = 0xFF6E8CB8;
        int code = weather.code;
        if (code >= 71 && code <= 77) sky = 0xFF8FA8C8;
        else if ((code >= 51 && code <= 67) || (code >= 80 && code <= 82) || code >= 95) sky = 0xFF3A5A8C;
        else if (code == 0 || code == 1) sky = 0xFF2E7FE8;
        else if (code == 2 || code == 3) sky = 0xFF6E8CB8;

        float r = dp(24);
        boolean night = aurora != null && isNightMode(aurora.getMode());
        android.graphics.drawable.GradientDrawable base =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        night ? new int[]{0xFF25282D, 0xFF1B1D21}
                                : new int[]{0xFFFFFFFF, 0xFFFCFCFA});
        base.setCornerRadius(r);
        base.setStroke((int) dp(1), night ? 0x20FFFFFF : 0x0E000000);

        android.graphics.drawable.GradientDrawable tint =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{PaletteUtil.withAlpha(sky, night ? 0.12f : 0.20f), 0x00FFFFFF});
        tint.setCornerRadius(r);

        android.graphics.drawable.LayerDrawable layers =
                new android.graphics.drawable.LayerDrawable(
                        new android.graphics.drawable.Drawable[]{base, tint});
        card.setBackground(layers);
    }

    private void refreshWeather() {
        if (weatherRefreshing) return;
        weatherRefreshing = true;
        lastWeatherAt = System.currentTimeMillis();
        setText(weatherCity, weather.city);
        new Thread(new Runnable() {
            @Override public void run() {
                final boolean ok = weather.refresh();
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        setText(weatherTemp, weather.temp);
                        setText(weatherDesc, weather.desc);
                        setText(weatherCity, weather.city);
                        weatherIcon.setCode(weather.code);
                        // 三项指标：有数据才显示，整行都为空时连行一起隐藏
                        String air = !weather.airCategory.isEmpty()
                                ? weather.airCategory
                                : (!weather.quality.isEmpty() ? weather.quality : "");
                        boolean hasHumidity = !weather.humidity.isEmpty();
                        boolean hasWind = !weather.wind.isEmpty();
                        boolean hasAir = !air.isEmpty();
                        if (wxChipsRow != null) {
                            wxChipsRow.setVisibility(
                                    (hasHumidity || hasWind || hasAir) ? View.VISIBLE : View.GONE);
                        }
                        showChip(wxChip1, hasHumidity, "\u6e7f\u5ea6 " + weather.humidity);
                        showChip(wxChip2, hasWind, "\u98ce\u529b " + weather.wind);
                        showChip(wxChip3, hasAir, "\u7a7a\u6c14 " + air);
                        // 补充行：体感 / 降水 / 紫外线 / 空气质量数值
                        StringBuilder meta = new StringBuilder();
                        if (!weather.feelsLike.isEmpty()) {
                            meta.append("\u4f53\u611f ").append(weather.feelsLike).append("\u00b0");
                        }
                        if (!weather.popToday.isEmpty() && !"0".equals(weather.popToday)) {
                            if (meta.length() > 0) meta.append("  \u00b7  ");
                            meta.append("\u964d\u6c34 ").append(weather.popToday).append("%");
                        }
                        if (!weather.uvToday.isEmpty()) {
                            if (meta.length() > 0) meta.append("  \u00b7  ");
                            meta.append("\u7d2b\u5916\u7ebf ").append(weather.uvToday);
                        }
                        if (!weather.airAqi.isEmpty()) {
                            if (meta.length() > 0) meta.append("  \u00b7  ");
                            meta.append("AQI ").append(weather.airAqi);
                        }
                        if (!ok) {
                            meta.setLength(0);
                            meta.append("\u6682\u65f6\u79bb\u7ebf\uff0c\u7a0d\u540e\u91cd\u8bd5");
                        }
                        // 没有补充信息就整行隐藏，不暴露数据源等技术字样
                        if (weatherMeta != null) {
                            weatherMeta.setVisibility(meta.length() == 0 ? View.GONE : View.VISIBLE);
                            setText(weatherMeta, meta.toString());
                        }
                        bindForecast();
                        paintWeatherCard();
                        // 天气回来后马上补一次问候副标题和建议（不必等 ticker 的 15s 周期）
                        updateGreeting();
                        updateSuggestChip();
                        weatherRefreshing = false;
                    }
                });
            }
        }).start();
    }

    private void updateMedia() {
        MediaController mc = MediaListener.current(this);
        if (mc == null) {
            if (applyNowPlayingProvider()) return;
            mediaCover.setVisibility(View.GONE);
            boolean active = false;
            try {
                android.media.AudioManager am =
                        (android.media.AudioManager) getSystemService(Context.AUDIO_SERVICE);
                active = am.isMusicActive();
            } catch (Exception ignored) { }
            if (active) {
                mediaState.setText("正在播放");
                mediaTitle.setText("MD3Music");
                mediaArtist.setText("点按打开播放页 · 长按暂停");
                mediaProgress.setVisibility(View.GONE);
                mediaEq.setActive(true);
            } else {
                mediaState.setText("未在播放");
                mediaTitle.setText("--");
                mediaArtist.setText(getString(R.string.media_hint));
                mediaProgress.setVisibility(View.GONE);
                mediaEq.setActive(false);
            }
            return;
        }
        mediaProgress.setVisibility(View.VISIBLE);
        MediaMetadata md = mc.getMetadata();
        PlaybackState ps = mc.getPlaybackState();
        boolean playing = ps != null && ps.getState() == PlaybackState.STATE_PLAYING;
        mediaState.setText(playing ? "播放中" : "已暂停");
        mediaEq.setActive(playing);
        if (md != null) {
            CharSequence title = md.getText(MediaMetadata.METADATA_KEY_TITLE);
            CharSequence artist = md.getText(MediaMetadata.METADATA_KEY_ARTIST);
            if (title == null) title = md.getText(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
            mediaTitle.setText(title != null ? title : "--");
            mediaArtist.setText(artist != null ? artist : (playing ? "播放中" : "已暂停"));
            Bitmap artBmp = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (artBmp != null) {
                artBmp = shrink(artBmp, 320);
                coverBitmap = artBmp;
                mediaCover.setImageBitmap(artBmp);
                mediaCover.setVisibility(View.VISIBLE);
            } else {
                mediaCover.setVisibility(View.GONE);
            }
        } else {
            mediaTitle.setText(mc.getPackageName());
            mediaArtist.setText(playing ? "播放中" : "已暂停");
        }
        long duration = md != null ? md.getLong(MediaMetadata.METADATA_KEY_DURATION) : 0L;
        long pos = ps != null ? ps.getPosition() : 0L;
        if (duration > 0) {
            mediaProgress.setProgress((int) Math.min(100L, pos * 100L / duration));
        } else {
            mediaProgress.setProgress(0);
        }
    }

    private void setFootprintMode(boolean month) {
        footprintMode = month ? 1 : 0;
        footprint.setMode(month);
        if (fpRange != null) fpRange.setText(month ? "近 30 天" : "近半年");
        boolean night = Colors.isNight();
        segYear.setBackgroundResource(month ? R.drawable.seg_off
                : (night ? R.drawable.seg_on_dark : R.drawable.seg_on));
        segMonth.setBackgroundResource(month
                ? (night ? R.drawable.seg_on_dark : R.drawable.seg_on)
                : R.drawable.seg_off);
        segYear.setTextColor(month ? Colors.muted() : Colors.primary());
        segMonth.setTextColor(month ? Colors.primary() : Colors.muted());
    }

    /** 打开 md3Music（改造版「MD3Music」），没装则回落到应用抽屉。 */
    private void launchMusic() {
        try {
            Intent i = new Intent();
            i.setComponent(new android.content.ComponentName(
                    "com.md3music.md3music.tv", "com.md3music.md3music.LauncherModernIcon"));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            return;
        } catch (Exception ignored) { }
        Intent fallback = getPackageManager().getLaunchIntentForPackage("com.md3music.md3music.tv");
        if (fallback != null) {
            try { startActivity(fallback); return; } catch (Exception ignored) { }
        }
        toast("还没有安装「MD3Music」");
    }

    private static void setText(TextView v, String value) {
        if (v != null && !value.equals(v.getText().toString())) v.setText(value);
    }

    /** 指标胶囊：有数据才占位，避免整行 "--"。 */
    private static void showChip(TextView chip, boolean has, String value) {
        if (chip == null) return;
        chip.setVisibility(has ? View.VISIBLE : View.GONE);
        setText(chip, value);
    }

    private void bindForecast() {
        boolean forecastValid = weather.updatedAt != 0L;
        for (int i = 0; i < 3 && forecastValid; i++) {
            if (Float.isNaN(weather.dayMin[i]) || Float.isInfinite(weather.dayMin[i])
                    || Float.isNaN(weather.dayMax[i]) || Float.isInfinite(weather.dayMax[i])
                    || weather.dayMin[i] > weather.dayMax[i]) forecastValid = false;
            if (weather.dayMax[i] == 0f && weather.dayMin[i] == 0f
                    && weather.dayCode[i] < 0) forecastValid = false;
        }
        if (weatherHiLo != null) {
            if (forecastValid) {
                setText(weatherHiLo, String.format(Locale.US, "%d\u00b0 / %d\u00b0",
                        Math.round(weather.dayMax[0]), Math.round(weather.dayMin[0])));
            } else {
                setText(weatherHiLo, "-- / --");
            }
        }
        float lo = Float.MAX_VALUE, hi = -Float.MAX_VALUE;
        for (int i = 0; i < 3; i++) {
            lo = Math.min(lo, weather.dayMin[i]);
            hi = Math.max(hi, weather.dayMax[i]);
        }
        if (lo > hi) {
            lo = 0;
            hi = 1;
        } else if (hi - lo < 6f) {
            float center = (lo + hi) * 0.5f;
            lo = center - 3f;
            hi = center + 3f;
        }
        String[] fixed = {"今天", "明天", "后天"};
        for (int i = 0; i < 3; i++) {
            setText(dayNames[i], fixed[i]);
            if (dayIcons[i] != null) {
                dayIcons[i].setCode(weather.dayCode[i] >= 0 ? weather.dayCode[i] : weather.code);
            }
            if (forecastValid) {
                setText(dayTemps[i], String.format(Locale.US, "%d/%d°",
                        Math.round(weather.dayMax[i]), Math.round(weather.dayMin[i])));
                if (dayBars[i] != null) {
                    dayBars[i].setRange(weather.dayMin[i], weather.dayMax[i], lo, hi);
                }
            } else {
                setText(dayTemps[i], "--°");
                if (dayBars[i] != null) {
                    dayBars[i].setAvailable(false);
                }
            }
        }
    }

    /** 封面最多留 320px，1GB 内存的机器别让一张 1000px 图常驻。 */
    private static Bitmap shrink(Bitmap bm, int max) {
        if (bm == null) return null;
        int w = bm.getWidth();
        int h = bm.getHeight();
        if (w <= max && h <= max) return bm;
        float s = Math.min(max / (float) w, max / (float) h);
        try {
            return Bitmap.createScaledBitmap(bm,
                    Math.max(1, Math.round(w * s)), Math.max(1, Math.round(h * s)), true);
        } catch (Throwable t) {
            return bm;
        }
    }

    private void loadCover(final String art) {
        if (art == null || art.isEmpty()) {
            mediaCover.setVisibility(View.GONE);
            return;
        }
        if (art.equals(lastArtKey)) {
            if (coverBitmap != null) {
                mediaCover.setVisibility(View.VISIBLE);
                return;
            }
            // 同一张封面刚失败过：60 秒内不再重试
            if (lastArtFailed && System.currentTimeMillis() - lastArtAt < 60000) return;
        }
        lastArtKey = art;
        lastArtAt = System.currentTimeMillis();
        new Thread(new Runnable() {
            @Override public void run() {
                Bitmap bm = null;
                try {
                    android.graphics.BitmapFactory.Options opt =
                            new android.graphics.BitmapFactory.Options();
                    opt.inSampleSize = 2;
                    if (art.startsWith("http")) {
                        java.net.HttpURLConnection c = (java.net.HttpURLConnection)
                                new java.net.URL(art).openConnection();
                        c.setConnectTimeout(6000);
                        c.setReadTimeout(6000);
                        java.io.InputStream in = c.getInputStream();
                        bm = android.graphics.BitmapFactory.decodeStream(in, null, opt);
                        in.close();
                        c.disconnect();
                    } else if (art.startsWith("content://")) {
                        java.io.InputStream in = getContentResolver().openInputStream(
                                android.net.Uri.parse(art));
                        bm = android.graphics.BitmapFactory.decodeStream(in, null, opt);
                        if (in != null) in.close();
                    } else {
                        String path = art;
                        if (path.startsWith("file://")) path = path.substring(7);
                        else if (path.startsWith("local://")) path = path.substring(8);
                        bm = android.graphics.BitmapFactory.decodeFile(path, opt);
                    }
                    bm = shrink(bm, 320);
                } catch (Exception ignored) { }
                final Bitmap result = bm;
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        lastArtFailed = (result == null);
                        if (result != null && art.equals(lastArtKey)) {
                            coverBitmap = result;
                            mediaCover.setImageBitmap(result);
                            mediaCover.setVisibility(View.VISIBLE);
                            applyAccent(PaletteUtil.dominant(result));
                        } else if (result == null && art.equals(lastArtKey)) {
                            mediaCover.setVisibility(View.GONE);
                        }
                    }
                });
            }
        }).start();
    }

    /** 把封面主色铺到播放条/分钟线/EQ 上，切歌时跟着变。 */
    private void applyAccent(int color) {
        accentNow = color;
        try {
            if (mediaEq != null) mediaEq.setAccent(color);
            if (mediaProgress != null) {
                mediaProgress.setProgressTintList(
                        android.content.res.ColorStateList.valueOf(color));
                mediaProgress.setProgressBackgroundTintList(
                        android.content.res.ColorStateList.valueOf(
                                PaletteUtil.withAlpha(Colors.primary(), 0.12f)));
            }
            if (minuteLine != null) {
                minuteLine.setBackgroundColor(PaletteUtil.withAlpha(color, 0.32f));
            }
        } catch (Throwable ignored) { }
    }

    private boolean applyNowPlayingProvider() {
        try {
            android.net.Uri uri = android.net.Uri.parse(
                    "content://com.md3music.md3music.tv.nowplaying/now");
            android.database.Cursor c = getContentResolver()
                    .query(uri, new String[]{"json"}, null, null, null);
            if (c == null) return false;
            String json = null;
            try {
                if (c.moveToFirst()) json = c.getString(0);
            } finally {
                c.close();
            }
            if (json == null || json.length() < 3) return false;
            org.json.JSONObject o = new org.json.JSONObject(json);
            String title = o.optString("title", "");
            if (title.isEmpty()) return false;
            boolean playing = o.optBoolean("playing", false);
            long position = o.optLong("position", 0);
            long duration = o.optLong("duration", 0);
            mediaState.setText(playing ? "正在播放" : "已暂停");
            mediaTitle.setText(title);
            mediaArtist.setText(o.optString("artist", "MD3Music"));
            loadCover(o.optString("art", ""));
            mediaEq.setActive(playing);
            if (duration > 0) {
                mediaProgress.setVisibility(View.VISIBLE);
                mediaProgress.setProgress((int) Math.min(100L, position * 100L / duration));
            } else {
                mediaProgress.setVisibility(View.GONE);
            }
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }




    private void about() {
        new AlertDialog.Builder(this)
                .setTitle("桌面软件 · EAVE 3.4")
                .setMessage("展示面板：极光背景 + 玻璃卡片 + 编辑式排版。\n\n"
                        + "· 天气：Open-Meteo（本溪）\n"
                        + "· 媒体：读取当前播放，点卡片切播放/暂停\n"
                        + "· 相框：把图片放进 /sdcard/Pictures/margin/\n"
                        + "  长按「相框」进入系统屏保设置\n"
                        + "· 开机自启已开启\n\n"
                        + "长按桌面空白处无操作；应用抽屉左上角「应用」。")
                .setPositiveButton("好", null)
                .show();
    }

    /** 导航键：无障碍服务在就直接用，不在就 root shell 兜底，避免一直提示未就绪。 */
    private void navKey(final String which) {
        if ("home".equals(which)) {
            // 全局 HOME 对已经在前台的 MainActivity 不会收起应用抽屉/空间页，先自己收
            if (spacePanel != null) hideSpace();
            if (overlay != null && overlay.getVisibility() == View.VISIBLE) {
                overlay.setVisibility(View.GONE);
            }
            if (wakePanel != null) hideWakeOverlay();
        }
        boolean ok = "home".equals(which) ? NavService.home() : NavService.back();
        if (ok) return;
        new Thread(new Runnable() {
            @Override public void run() {
                boolean sent;
                if ("home".equals(which)) {
                    // ROM 对 KEYCODE_HOME 不响应，显式拉起檐下更可靠
                    sent = Shell.exec("am start -n com.margin.home/.MainActivity", true);
                } else {
                    sent = Shell.exec("input keyevent KEYCODE_BACK", true);
                }
                if (!sent) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() { toast("导航服务未就绪"); }
                    });
                }
            }
        }, "nav-fallback").start();
    }

    private void toast(String s) {
        android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_SHORT).show();
    }
}
