package com.margin.home;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 小布全屏语音页（对齐 ColorOS 小布的形态）：
 *
 * 整屏柔光背景 + 中央彩色光晕 + 煤球 → 底部一颗对话气泡（你说的话 / 小布的回答 / 工具提示 / 聆听波形）。
 * 不再有悬浮卡片，更像原生小布。
 */
public class WakePanel extends FrameLayout {

    private static final int C_LISTEN = 0xFF00AEEC;
    private static final int C_THINK = 0xFF8C6BFF;
    private static final int C_TOOL = 0xFFFF9500;
    private static final int C_SPEAK = 0xFF2FBF71;
    private static final int C_DONE = 0xFF9A9CA2;

    private final Context ctx;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final View dot;
    private final TextView chip;
    private final android.widget.ImageView mascot;
    private android.graphics.Bitmap poseIdle, poseListen, poseThink, poseSpeak;
    private final LinearLayout bubble;
    private final TextView userLine;
    private final TextView chat;
    private final TextView toolLine;
    private final LinearLayout listeningRow;
    /** 执行过程的小胶囊：听懂 → 找歌 → 开始播放（逐个滑入）。 */
    private final LinearLayout stepsRow;
    private final WaveBarsView wave;
    private final HaloView halo;

    private ObjectAnimator markPulse;
    private String typeFull = "";
    /** 长文加速：<=150 字 22ms/字，<=400 字 12ms，更长 6ms。 */
    private long typeIntervalMs = 22L;
    private int typeIndex = 0;
    private final Runnable typeTick = new Runnable() {
        @Override public void run() {
            if (typeIndex >= typeFull.length()) {
                chat.setText(typeFull);
                return;
            }
            // 分块揭示 + 新出现的几个字先上色再回落，比一个字一个字蹦更顺
            int chunk = typeFull.length() > 400 ? 4 : (typeFull.length() > 150 ? 3 : 2);
            typeIndex = Math.min(typeFull.length(), typeIndex + chunk);
            int tail = Math.max(0, typeIndex - chunk * 2);
            android.text.SpannableString ss =
                    new android.text.SpannableString(typeFull.substring(0, typeIndex));
            ss.setSpan(new android.text.style.ForegroundColorSpan(C_THINK), tail, typeIndex,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            chat.setText(ss);
            handler.postDelayed(this, typeIntervalMs);
        }
    };

    public WakePanel(Context c) {
        super(c);
        this.ctx = c;
        setClickable(true);
        setBackgroundColor(Colors.surface());

        AuroraView aurora = new AuroraView(c);
        aurora.setAlpha(0.55f);
        addView(aurora, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // 光晕：官方渐变图，旋转 + 呼吸
        halo = new HaloView(c);
        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(dp(620), dp(620), Gravity.CENTER);
        hlp.topMargin = -dp(60);
        addView(halo, hlp);

        // 煤球：四张高清形态图（官网 1200px 帧里挑的姿势）+ 程序化动效
        mascot = new android.widget.ImageView(c);
        mascot.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        poseIdle = loadPose(c, "xb_idle.png", "xiaobu.png");
        poseListen = loadPose(c, "xb_listen.png", null);
        poseThink = loadPose(c, "xb_think.png", null);
        poseSpeak = loadPose(c, "xb_speak.png", null);
        mascot.setImageBitmap(poseIdle);
        FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(dp(400), dp(400), Gravity.CENTER);
        mlp.topMargin = -dp(60);
        addView(mascot, mlp);


        // 顶部：圆点 + 小布 + 状态胶囊
        LinearLayout header = new LinearLayout(c);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout.LayoutParams hdrLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        hdrLp.leftMargin = dp(56);
        hdrLp.topMargin = dp(44);
        addView(header, hdrLp);

        // 执行过程行（在标题下方）
        stepsRow = new LinearLayout(c);
        stepsRow.setOrientation(LinearLayout.HORIZONTAL);
        FrameLayout.LayoutParams stepsLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        stepsLp.leftMargin = dp(56);
        stepsLp.topMargin = dp(84);
        addView(stepsRow, stepsLp);

        dot = new View(c);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(C_LISTEN);
        dot.setBackground(dotBg);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(9), dp(9));
        header.addView(dot, dotLp);

        TextView name = new TextView(c);
        name.setText("小布");
        name.setTextSize(21);
        name.setTypeface(Fonts.serif(c), android.graphics.Typeface.ITALIC);
        name.setLetterSpacing(0.1f);
        name.setTextColor(Colors.primary());
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nameLp.leftMargin = dp(10);
        header.addView(name, nameLp);

        chip = new TextView(c);
        chip.setTextSize(12);
        chip.setLetterSpacing(0.08f);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(dp(14), dp(6), dp(14), dp(6));
        LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chipLp.leftMargin = dp(16);
        header.addView(chip, chipLp);

        // 底部对话气泡
        bubble = new LinearLayout(c);
        bubble.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Colors.card());
        bg.setCornerRadius(dp(30));
        bubble.setBackground(bg);
        bubble.setElevation(dp(10));
        bubble.setPadding(dp(36), dp(26), dp(36), dp(24));
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                dp(860), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        blp.bottomMargin = dp(56);
        addView(bubble, blp);
        bubble.setVisibility(GONE);

        userLine = new TextView(c);
        userLine.setTextSize(14);
        userLine.setTextColor(Colors.faint());
        userLine.setVisibility(GONE);
        bubble.addView(userLine);

        chat = new TextView(c);
        chat.setTextSize(22);
        chat.setTextColor(Colors.primary());
        chat.setLineSpacing(dp(6), 1f);
        // 长回答最多 8 行，超出省略（语音照样整段念完）
        chat.setMaxLines(8);
        chat.setEllipsize(android.text.TextUtils.TruncateAt.END);
        chat.setVisibility(GONE);
        LinearLayout.LayoutParams chatLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chatLp.topMargin = dp(10);
        bubble.addView(chat, chatLp);

        toolLine = new TextView(c);
        toolLine.setTextSize(12);
        toolLine.setTextColor(C_TOOL);
        toolLine.setVisibility(GONE);
        LinearLayout.LayoutParams toolLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        toolLp.topMargin = dp(10);
        bubble.addView(toolLine, toolLp);

        listeningRow = new LinearLayout(c);
        listeningRow.setOrientation(LinearLayout.HORIZONTAL);
        listeningRow.setGravity(Gravity.CENTER_VERTICAL);
        listeningRow.setVisibility(GONE);
        LinearLayout.LayoutParams lrlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lrlp.topMargin = dp(16);
        bubble.addView(listeningRow, lrlp);

        wave = new WaveBarsView(c);
        wave.setUseMic(true);
        listeningRow.addView(wave, new LinearLayout.LayoutParams(dp(64), dp(26)));

        TextView listeningText = new TextView(c);
        listeningText.setText("正在聆听…");
        listeningText.setTextSize(13);
        listeningText.setTextColor(0xFF9A9CA2);
        LinearLayout.LayoutParams ltlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ltlp.leftMargin = dp(14);
        listeningRow.addView(listeningText, ltlp);

        // 点击任意处关闭由外部处理
        setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { }
        });
    }

    public void show() {
        setVisibility(VISIBLE);
        setAlpha(0f);
        animate().alpha(1f).setDuration(260).start();

        // 入场：小点长大（缩放 + 回弹），只播一次
        mascot.setVisibility(VISIBLE);
        mascot.setAlpha(0f);
        mascot.setScaleX(0.18f);
        mascot.setScaleY(0.18f);
        mascot.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(560)
                .setInterpolator(new OvershootInterpolator(1.15f))
                .start();

        halo.setAlpha(0f);
        halo.animate().alpha(1f).setDuration(700).start();

        bubble.setAlpha(0f);
        bubble.setTranslationY(dp(26));
        bubble.animate().alpha(1f).translationY(0f).setDuration(360).start();

        if (markPulse == null) {
            markPulse = ObjectAnimator.ofFloat(dot, "alpha", 1f, 0.25f);
            markPulse.setDuration(1100);
            markPulse.setRepeatMode(ValueAnimator.REVERSE);
            markPulse.setRepeatCount(ValueAnimator.INFINITE);
        }
        if (!markPulse.isRunning()) markPulse.start();
    }

    public void dismiss(final Runnable onDone) {
        stopAnimations();
        mascot.animate().alpha(0f).scaleX(0.94f).scaleY(0.94f).setDuration(200).start();
        bubble.animate().alpha(0f).translationY(dp(14)).setDuration(160).start();
        animate().alpha(0f).setDuration(220).withEndAction(onDone).start();
    }

    /**
     * 停掉所有持续动画和延时任务。吉祥物的呼吸/摇摆/浮动都是 INFINITE，
     * 面板移除后如果不取消，Choreographer 会一直空转（也是发热来源之一）。
     */
    private void stopAnimations() {
        handler.removeCallbacksAndMessages(null);
        cancelAnimator(markPulse);
        cancelAnimator(breathX);
        cancelAnimator(breathY);
        cancelAnimator(tilt);
        cancelAnimator(bob);
    }

    private static void cancelAnimator(android.animation.Animator a) {
        if (a == null) return;
        try { a.cancel(); } catch (Throwable ignored) { }
    }

    @Override protected void onDetachedFromWindow() {
        stopAnimations();
        super.onDetachedFromWindow();
    }

    // ---------------- 状态 ----------------

    public void setState(String state) {
        if ("listening".equals(state)) {
            setChip("聆听中", C_LISTEN);
            listeningRow.setVisibility(View.VISIBLE);
        } else if ("waiting".equals(state)) {
            setChip("识别中", C_THINK);
            listeningRow.setVisibility(View.GONE);
        } else if ("followup".equals(state)) {
            setChip("继续聊", C_LISTEN);
            listeningRow.setVisibility(View.VISIBLE);
        } else if ("thinking".equals(state)) {
            setChip("思考中", C_THINK);
            listeningRow.setVisibility(View.GONE);
        } else if ("tool".equals(state)) {
            setChip("执行中", C_TOOL);
            listeningRow.setVisibility(View.GONE);
        } else if ("speaking".equals(state)) {
            setChip("说话中", C_SPEAK);
            listeningRow.setVisibility(View.GONE);
        } else if ("done".equals(state)) {
            setChip("完成", C_DONE);
            listeningRow.setVisibility(View.GONE);
        }
        applyMood(state);
        updateBubble();
    }

    public void setUser(String text) {
        userLine.setText(text == null ? "" : "「" + text + "」");
        userLine.setVisibility(VISIBLE);
        userLine.setAlpha(0f);
        userLine.animate().alpha(1f).setDuration(220).start();
        updateBubble();
    }

    public void setTool(String text) {
        if (text == null || text.isEmpty()) {
            toolLine.setText("");
            toolLine.setVisibility(GONE);
            return;
        }
        toolLine.setText("✦ " + text);
        toolLine.setVisibility(VISIBLE);
        toolLine.setTextColor(C_TOOL);
        toolLine.setAlpha(0f);
        toolLine.setTranslationY(dp(6));
        toolLine.animate().alpha(1f).translationY(0f).setDuration(240).start();
        updateBubble();
    }

    public void typeReply(String text) {
        handler.removeCallbacks(typeTick);
        typeFull = text == null ? "" : text;
        typeIntervalMs = typeFull.length() > 400 ? 6L : (typeFull.length() > 150 ? 12L : 22L);
        typeIndex = 0;
        chat.setVisibility(VISIBLE);
        chat.setText("");
        chat.setAlpha(0.4f);
        chat.animate().alpha(1f).setDuration(200).start();
        handler.post(typeTick);
        updateBubble();
    }

    public void clearChatLater(final long delayMs) {
        handler.postDelayed(new Runnable() {
            @Override public void run() {
                chat.setText("");
                chat.setVisibility(GONE);
                userLine.setText("");
                userLine.setVisibility(GONE);
            }
        }, delayMs);
    }

    /**
     * 煤球的几种"形态"：同一套帧，用姿态/节奏区分。
     * idle 轻轻浮；listening 前倾探头；thinking 慢慢起伏；speaking 说话时轻微点头。
     */
    private void applyMood(String state) {
        if (mascot == null) return;
        android.graphics.Bitmap pose = poseIdle;
        if ("listening".equals(state)) pose = poseListen != null ? poseListen : poseIdle;
        else if ("followup".equals(state)) pose = poseListen != null ? poseListen : poseIdle;
        else if ("thinking".equals(state) || "tool".equals(state) || "waiting".equals(state)) pose = poseThink != null ? poseThink : poseIdle;
        else if ("speaking".equals(state)) pose = poseSpeak != null ? poseSpeak : poseIdle;
        if (pose != null) {
            mascot.setImageBitmap(pose);
            mascot.setAlpha(0.62f);
            mascot.animate().alpha(1f).setDuration(180).start();
        }
        mascot.animate().cancel();
        // 入场期间姿态图整体隐藏，避免和序列帧叠在一起
        mascot.setVisibility(VISIBLE);
        mascot.setAlpha(1f);
        mascot.setRotation(0f);
        if (!"listening".equals(state) && !"followup".equals(state)) {
            mascot.animate().translationY(0f).scaleX(1f).scaleY(1f)
                    .setDuration(220).start();
        }
    }

    private ObjectAnimator bob;
    private ObjectAnimator tilt;
    private ObjectAnimator breathX;
    private ObjectAnimator breathY;

    /** 呼吸：横向略微收、纵向略微拉，像有弹性的毛球。 */
    private void startBreath(float amp, long ms) {
        if (breathX != null) breathX.cancel();
        if (breathY != null) breathY.cancel();
        if (amp <= 0f) {
            mascot.setScaleX(1f);
            mascot.setScaleY(1f);
            return;
        }
        breathX = ObjectAnimator.ofFloat(mascot, "scaleX", 1f - amp, 1f + amp * 0.6f, 1f - amp);
        breathY = ObjectAnimator.ofFloat(mascot, "scaleY", 1f + amp, 1f - amp * 0.6f, 1f + amp);
        for (ObjectAnimator a : new ObjectAnimator[]{breathX, breathY}) {
            a.setDuration(ms);
            a.setRepeatCount(android.animation.ValueAnimator.INFINITE);
            a.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
            a.start();
        }
    }

    /** 歪头/晃动：0 表示不晃。 */
    private void startTilt(float degrees, long ms) {
        if (tilt != null) tilt.cancel();
        if (degrees == 0f || ms <= 0) {
            mascot.setRotation(0f);
            return;
        }
        tilt = ObjectAnimator.ofFloat(mascot, "rotation", -degrees, degrees);
        tilt.setDuration(ms);
        tilt.setRepeatMode(android.animation.ValueAnimator.REVERSE);
        tilt.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        tilt.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
        tilt.start();
    }
    private void startBob(float from, float to, long ms) {
        if (bob != null) bob.cancel();
        mascot.setTranslationY(from);
        bob = ObjectAnimator.ofFloat(mascot, "translationY", from, to);
        bob.setDuration(ms);
        bob.setRepeatMode(android.animation.ValueAnimator.REVERSE);
        bob.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        bob.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
        bob.start();
    }

    /** 没有任何内容时把气泡收起来，避免出现一条空白白条。 */
    private void updateBubble() {
        boolean has = userLine.getVisibility() == VISIBLE
                || chat.getVisibility() == VISIBLE
                || toolLine.getVisibility() == VISIBLE
                || listeningRow.getVisibility() == VISIBLE;
        if (has) {
            if (bubble.getVisibility() != VISIBLE) {
                bubble.setVisibility(VISIBLE);
                bubble.setAlpha(0f);
                bubble.setTranslationY(dp(18));
                bubble.animate().alpha(1f).translationY(0f).setDuration(300).start();
            } else {
                bubble.animate().alpha(1f).setDuration(120).start();
            }
        } else {
            bubble.setAlpha(0f);
            bubble.setVisibility(GONE);
        }
    }

    private void setChip(String label, int color) {
        if (halo != null) halo.setStrength(0.42f + (color == C_LISTEN ? 0.18f : 0.08f));
        chip.setText(label);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor((color & 0x00FFFFFF) | 0x1C000000);
        bg.setCornerRadius(dp(20));
        chip.setBackground(bg);
        chip.setTextColor(color);
        chip.setScaleX(0.9f);
        chip.setScaleY(0.9f);
        chip.setAlpha(0.5f);
        chip.animate().scaleX(1f).scaleY(1f).alpha(1f)
                .setDuration(260)
                .setInterpolator(new OvershootInterpolator(2.2f))
                .start();
    }

    /** 追加一个执行步骤胶囊（从左边滑入 + 回弹）。 */
    public void addStep(final String label) {
        if (label == null || label.trim().isEmpty()) return;
        final TextView t = new TextView(ctx);
        t.setText(label.trim());
        t.setTextSize(12);
        t.setTextColor(Colors.secondary());
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(14));
        bg.setColor(Colors.chip());
        bg.setStroke(dp(1), Colors.divider());
        t.setBackground(bg);
        t.setPadding(dp(12), dp(6), dp(12), dp(6));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(8);
        t.setAlpha(0f);
        t.setScaleX(0.86f);
        t.setScaleY(0.86f);
        t.setTranslationY(dp(6));
        stepsRow.addView(t, lp);
        t.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
                .setDuration(260)
                .setInterpolator(new android.view.animation.OvershootInterpolator(1.2f))
                .start();
        while (stepsRow.getChildCount() > 5) {
            stepsRow.removeViewAt(0);
        }
    }

    public void clearSteps() {
        if (stepsRow != null) stepsRow.removeAllViews();
    }

    private static android.graphics.Bitmap loadPose(Context c, String name, String fallback) {
        try {
            return android.graphics.BitmapFactory.decodeStream(c.getAssets().open(name));
        } catch (Throwable ignored) {
            if (fallback != null) {
                try {
                    return android.graphics.BitmapFactory.decodeStream(c.getAssets().open(fallback));
                } catch (Throwable ignored2) { }
            }
            return null;
        }
    }

    private int dp(float v) {
        return (int) (v * ctx.getResources().getDisplayMetrics().density);
    }
}
