package com.margin.home;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 小布空间：今日 / 待办 / 正在听 / 记忆 / 快捷。
 *
 * 视觉按 ColorOS 17「Living Flow」：凝光（背后随建议主色变化的光晕 + 半透明纸面）、
 * 流体（卡片 55ms 错开上浮、24dp 圆角、发丝描边）、柔性反馈（0.985 按压回弹）。
 */
public class SpacePanel extends FrameLayout {

    public static class Todo {
        public String label;
        public long at;
        public boolean reminder;
        public int memoIndex;
    }

    public interface OnTodoDone { void done(Todo t); }
    public interface OnSuggestionIgnore { void ignore(String id); }

    public static class Data {
        public Weather weather;
        public List<Suggestions.Item> suggestions = new ArrayList<Suggestions.Item>();
        public List<Todo> todoItems = new ArrayList<Todo>();
        public List<String> prefs = new ArrayList<String>();
        public OnTodoDone onTodoDone;
        public OnSuggestionIgnore onIgnoreSuggestion;
        public android.graphics.Bitmap cover;
        public String songTitle = "";
        public String songArtist = "";
        public Runnable onClose;
        public Runnable onAsk;
        public Runnable onPlay;
        public Runnable onWeather;
    }

    private final Context ctx;
    private final Data data;
    private final List<View> entrance = new ArrayList<View>();
    private TextView noneHint;
    private int suggestionRowsLeft = 0;

    public SpacePanel(Context c, final Data data) {
        super(c);
        this.ctx = c;
        this.data = data;
        setClickable(true);
        setBackgroundColor(Colors.surface());

        AuroraView aurora = new AuroraView(c);
        aurora.setAlpha(0.85f);
        addView(aurora, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        GlowView glow = new GlowView(c);
        int accent = data.suggestions.isEmpty() ? 0xFF00AEEC : data.suggestions.get(0).color;
        glow.setAccent(accent);
        glow.setAlpha(0.30f);
        LayoutParams glp = new LayoutParams(dp(720), dp(360), Gravity.TOP | Gravity.START);
        glp.leftMargin = dp(120);
        glp.topMargin = -dp(90);
        addView(glow, glp);

        LinearLayout root = new LinearLayout(c);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(52), dp(34), dp(52), dp(26));
        addView(root, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // ---------- 头部 ----------
        LinearLayout header = new LinearLayout(c);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout titles = new LinearLayout(c);
        titles.setOrientation(LinearLayout.VERTICAL);
        header.addView(titles, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView title = new TextView(c);
        title.setText("\u5c0f\u5e03\u7a7a\u95f4");
        title.setTextSize(38);
        title.setTypeface(Fonts.serif(c), android.graphics.Typeface.ITALIC);
        title.setTextColor(Colors.primary());
        titles.addView(title);

        TextView sub = new TextView(c);
        sub.setText(headerLine());
        sub.setTextSize(11);
        sub.setLetterSpacing(0.1f);
        sub.setTextColor(Colors.faint());
        sub.setTypeface(android.graphics.Typeface.MONOSPACE);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(5);
        titles.addView(sub, slp);

        android.widget.ImageView close = new android.widget.ImageView(c);
        close.setImageResource(R.drawable.ic_close);
        close.setColorFilter(Colors.secondary());
        close.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
        close.setPadding(dp(12), dp(12), dp(12), dp(12));
        GradientDrawable cb = new GradientDrawable();
        cb.setShape(GradientDrawable.OVAL);
        cb.setColor(Colors.card());
        cb.setStroke(dp(1), Colors.divider());
        close.setBackground(cb);
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { if (data.onClose != null) data.onClose.run(); }
        });
        header.addView(close, new LinearLayout.LayoutParams(dp(42), dp(42)));

        View gap = new View(c);
        root.addView(gap, new LinearLayout.LayoutParams(1, dp(20)));

        // ---------- 两栏 ----------
        LinearLayout body = new LinearLayout(c);
        body.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(body, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout left = new LinearLayout(c);
        left.setOrientation(LinearLayout.VERTICAL);
        body.addView(left, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1.62f));

        LinearLayout right = new LinearLayout(c);
        right.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        rlp.leftMargin = dp(16);
        body.addView(right, rlp);

        // 左：今日（天气 + 建议）
        left.addView(label("\u4eca\u5929"));
        View hero = heroCard();
        left.addView(hero, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(16);
        left.addView(label("\u5f85\u529e"), tlp);
        View todo = todoCard();
        left.addView(todo, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.95f));

        // 右：正在听 / 记忆 / 快捷
        right.addView(label("\u6b63\u5728\u542c"));
        View now = nowCard();
        right.addView(now, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.62f));

        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.topMargin = dp(16);
        right.addView(label("\u8bb0\u5fc6"), plp);
        View mem = memoryCard();
        right.addView(mem, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.18f));

        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qlp.topMargin = dp(16);
        right.addView(label("\u5feb\u6377"), qlp);
        View quick = quickCard();
        right.addView(quick, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView foot = new TextView(c);
        foot.setText("\u8bf4\u300c\u5c0f\u5e03\u5c0f\u5e03\u300d\u968f\u65f6\u547c\u6211 \u00b7 \u957f\u6309\u5929\u6c14\u5361\u53ef\u4ee5\u6247\u7801\u914d\u7f6e");
        foot.setTextSize(10);
        foot.setTextColor(0xFF9A9CA2);
        foot.setLetterSpacing(0.08f);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.topMargin = dp(14);
        root.addView(foot, flp);
    }

    public void playIntro() {
        for (int i = 0; i < entrance.size(); i++) {
            View v = entrance.get(i);
            v.setAlpha(0f);
            v.setTranslationY(dp(20));
            v.setScaleX(0.985f);
            v.setScaleY(0.985f);
            v.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                    .setStartDelay(i * 55L)
                    .setDuration(540)
                    .setInterpolator(new OvershootInterpolator(0.5f))
                    .start();
        }
    }

    private String headerLine() {
        java.util.Date now = new java.util.Date();
        String date = new java.text.SimpleDateFormat("M\u6708d\u65e5 EEEE", java.util.Locale.CHINA).format(now);
        String time = new java.text.SimpleDateFormat("HH:mm", java.util.Locale.CHINA).format(now);
        return date + "   \u00b7   " + time;
    }

    // ---------------- 卡片 ----------------

    private View heroCard() {
        Weather w0 = data.weather;
        int skyTop = weatherTop(w0);
        int skyBottom = weatherBottom(w0);
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(26), dp(22), dp(26), dp(18));
        GradientDrawable sky = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM, new int[]{skyTop, skyBottom});
        sky.setCornerRadius(dp(24));
        sky.setStroke(dp(1), 0x26FFFFFF);
        card.setBackground(sky);
        card.setElevation(dp(8));

        LinearLayout top = new LinearLayout(ctx);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        card.addView(top, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(LinearLayout.VERTICAL);
        top.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView temp = new TextView(ctx);
        Weather w = data.weather;
        temp.setText(w == null ? "--" : w.temp);
        temp.setTextSize(48);
        temp.setIncludeFontPadding(false);
        temp.setTextColor(0xFFFFFFFF);
        temp.setTypeface(Fonts.serif(ctx));
        texts.addView(temp);

        TextView line = new TextView(ctx);
        if (w != null) {
            line.setText(String.format(Locale.US, "%s \u00b7 %d~%d\u00b0", w.desc,
                    Math.round(w.dayMin[0]), Math.round(w.dayMax[0])));
        }
        line.setTextSize(13);
        line.setTextColor(0xF2FFFFFF);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.topMargin = dp(4);
        texts.addView(line, llp);

        WeatherIconView icon = new WeatherIconView(ctx);
        icon.setCode(w == null ? 0 : w.code);
        icon.setInk(0xFFFFFFFF);
        top.addView(icon, new LinearLayout.LayoutParams(dp(54), dp(54)));

        TextView meta = new TextView(ctx);
        if (w != null) {
            StringBuilder mb = new StringBuilder();
            if (w.humidity != null && !w.humidity.isEmpty()) mb.append("\u6e7f\u5ea6 ").append(w.humidity);
            if (w.quality != null && !w.quality.isEmpty()) {
                if (mb.length() > 0) mb.append("   \u00b7   ");
                mb.append(w.quality);
            }
            if (w.wind != null && !w.wind.isEmpty()) {
                if (mb.length() > 0) mb.append("   \u00b7   ");
                mb.append(w.wind);
            }
            meta.setText(mb.toString());
        }
        meta.setTextSize(11);
        meta.setTextColor(0xCCFFFFFF);
        meta.setTypeface(android.graphics.Typeface.MONOSPACE);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = dp(8);
        card.addView(meta, mlp);

        View divider = new View(ctx);
        divider.setBackgroundColor(0x33FFFFFF);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        dlp.topMargin = dp(14);
        dlp.bottomMargin = dp(12);
        card.addView(divider, dlp);

        for (int i = 0; i < data.suggestions.size(); i++) {
            card.addView(suggestionRow(data.suggestions.get(i)));
            suggestionRowsLeft++;
        }
        noneHint = new TextView(ctx);
        noneHint.setText("\u4eca\u5929\u6ca1\u4ec0\u4e48\u8981\u7279\u522b\u6ce8\u610f\u7684\uff0c\u597d\u597d\u8fc7");
        noneHint.setTextSize(13);
        noneHint.setTextColor(0xCCFFFFFF);
        noneHint.setVisibility(suggestionRowsLeft == 0 ? View.VISIBLE : View.GONE);
        card.addView(noneHint);

        entrance.add(card);
        return card;
    }

    private View suggestionRow(final Suggestions.Item s) {
        final LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClickable(true);
        row.setPadding(0, dp(7), 0, dp(7));

        android.widget.ImageView dot = new android.widget.ImageView(ctx);
        dot.setImageResource(iconRes(s.icon));
        dot.setColorFilter(0xFFFFFFFF);
        dot.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
        dot.setPadding(dp(8), dp(8), dp(8), dp(8));
        GradientDrawable db = new GradientDrawable();
        db.setShape(GradientDrawable.OVAL);
        db.setColor(0x33FFFFFF);
        dot.setBackground(db);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(34), dp(34));
        dlp.rightMargin = dp(12);
        row.addView(dot, dlp);

        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(LinearLayout.VERTICAL);
        row.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView title = new TextView(ctx);
        title.setText(s.title);
        title.setTextSize(15);
        title.setTextColor(0xFFFFFFFF);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        texts.addView(title);

        TextView sub = new TextView(ctx);
        sub.setText(s.sub);
        sub.setTextSize(12);
        sub.setTextColor(0xD9FFFFFF);
        texts.addView(sub);

        final android.widget.ImageView ignore = new android.widget.ImageView(ctx);
        ignore.setImageResource(R.drawable.ic_close);
        ignore.setColorFilter(0x99FFFFFF);
        ignore.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
        ignore.setPadding(dp(7), dp(7), dp(7), dp(7));
        ignore.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (data.onIgnoreSuggestion != null) data.onIgnoreSuggestion.ignore(s.id);
                row.animate().alpha(0f).translationX(dp(16)).setDuration(180)
                        .withEndAction(new Runnable() {
                            @Override public void run() {
                                try { ((android.view.ViewGroup) row.getParent()).removeView(row); }
                                catch (Exception ignored) { }
                                suggestionRowsLeft--;
                                if (suggestionRowsLeft <= 0 && noneHint != null) {
                                    noneHint.setVisibility(View.VISIBLE);
                                }
                            }
                        }).start();
            }
        });
        row.addView(ignore, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));

        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { CloudTts.speak(ctx, s.speak); }
        });
        return row;
    }

    private View todoCard() {
        final LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(22), dp(18), dp(22), dp(16));
        card.setBackground(cardBg(Colors.card(), Colors.divider()));

        if (data.todoItems.isEmpty()) {
            fillTodoEmpty(card);
        } else {
            for (int i = 0; i < data.todoItems.size(); i++) {
                card.addView(todoRow(data.todoItems.get(i)));
            }
            View spacer = new View(ctx);
            card.addView(spacer, new LinearLayout.LayoutParams(1, 0, 1f));
            TextView addHint = new TextView(ctx);
            addHint.setText("\uff0b \u8bf4\u4e00\u53e5\u5c31\u80fd\u518d\u52a0\u4e00\u6761");
            addHint.setTextSize(11);
            addHint.setTextColor(0xFFB0B2B8);
            LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ap.topMargin = dp(10);
            card.addView(addHint, ap);
        }
        entrance.add(card);
        return card;
    }

    private View todoRow(final Todo t) {
        final LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(7), 0, dp(7));
        row.setClickable(true);

        final TextView box = new TextView(ctx);
        box.setText("");
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setColor(0x00000000);
        ring.setStroke(dp(1.5f), 0xFFC9CBD1);
        box.setBackground(ring);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(20), dp(20));
        blp.rightMargin = dp(12);
        row.addView(box, blp);

        final TextView label = new TextView(ctx);
        label.setText(t.label);
        label.setTextSize(14);
        label.setTextColor(Colors.primary());
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(label, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (data.onTodoDone != null) data.onTodoDone.done(t);
                // 打勾 + 划掉 + 收起
                box.setBackground(doneBox());
                box.setText("\u2713");
                box.setTextSize(12);
                box.setTextColor(0xFFFFFFFF);
                box.setGravity(Gravity.CENTER);
                label.setTextColor(0xFF9A9CA2);
                label.setPaintFlags(label.getPaintFlags() | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
                row.animate().alpha(0f).setStartDelay(260).setDuration(220)
                        .withEndAction(new Runnable() {
                            @Override public void run() {
                                try { ((android.view.ViewGroup) row.getParent()).removeView(row); }
                                catch (Exception ignored) { }
                            }
                        }).start();
            }
        });
        return row;
    }

    private GradientDrawable doneBox() {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(0xFF00AEEC);
        return d;
    }

    private void fillTodoEmpty(LinearLayout card) {
        card.setGravity(Gravity.CENTER);
        android.widget.ImageView plus = new android.widget.ImageView(ctx);
        plus.setImageResource(R.drawable.ic_plus);
        plus.setColorFilter(Colors.muted());
        plus.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
        plus.setPadding(dp(16), dp(16), dp(16), dp(16));
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setColor(0x00000000);
        ring.setStroke(dp(1), 0x22000000);
        plus.setBackground(ring);
        card.addView(plus, new LinearLayout.LayoutParams(dp(56), dp(56)));

        TextView empty = new TextView(ctx);
        empty.setText("\u8fd8\u6ca1\u6709\u5f85\u529e");
        empty.setTextSize(14);
        empty.setTextColor(Colors.secondary());
        empty.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ep.topMargin = dp(12);
        card.addView(empty, ep);

        TextView hint = new TextView(ctx);
        hint.setText("\u8bf4\u300c\u660e\u5929\u4e03\u70b9\u53eb\u6211\u8d77\u5e8a\u300d\u5c31\u80fd\u52a0\u4e00\u6761");
        hint.setTextSize(11);
        hint.setTextColor(0xFF9A9CA2);
        hint.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hp.topMargin = dp(4);
        card.addView(hint, hp);
    }

    private View nowCard() {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(18), dp(14), dp(18), dp(14));
        card.setBackground(cardBg(Colors.card(), Colors.divider()));

        FrameLayout artWrap = new FrameLayout(ctx);
        GradientDrawable ab = new GradientDrawable();
        ab.setColor(0xFFF3F1EC);
        ab.setCornerRadius(dp(12));
        artWrap.setBackground(ab);
        artWrap.setClipToOutline(true);
        if (data.cover != null) {
            android.widget.ImageView iv = new android.widget.ImageView(ctx);
            iv.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            iv.setImageBitmap(data.cover);
            artWrap.addView(iv, new LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            android.widget.ImageView art = new android.widget.ImageView(ctx);
            art.setImageResource(R.drawable.ic_music);
            art.setColorFilter(0xFF00AEEC);
            art.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
            art.setPadding(dp(12), dp(12), dp(12), dp(12));
            artWrap.addView(art, new LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        card.addView(artWrap, new LinearLayout.LayoutParams(dp(48), dp(48)));

        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tp.leftMargin = dp(13);
        card.addView(texts, tp);

        TextView title = new TextView(ctx);
        title.setText(data.songTitle.isEmpty() ? "\u6ca1\u5728\u64ad\u653e" : data.songTitle);
        title.setTextSize(15);
        title.setTextColor(Colors.primary());
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(title);

        TextView sub = new TextView(ctx);
        sub.setText(data.songTitle.isEmpty() ? "\u8bf4\u300c\u653e\u9996\u6b4c\u300d" : data.songArtist);
        sub.setTextSize(12);
        sub.setTextColor(Colors.faint());
        sub.setSingleLine(true);
        texts.addView(sub);

        entrance.add(card);
        return card;
    }

    private View memoryCard() {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(14), dp(18), dp(12));
        card.setBackground(cardBg(Colors.card(), Colors.divider()));

        if (data.prefs.isEmpty()) {
            TextView empty = new TextView(ctx);
            empty.setText("\u8fd8\u6ca1\u8bb0\u4f4f\u4ec0\u4e48\u3002\u7528\u5f97\u591a\u4e86\uff0c\u6211\u4f1a\u6162\u6162\u8bb0\u4f4f\u4f60\u7684\u504f\u597d\u3002");
            empty.setTextSize(12);
            empty.setTextColor(Colors.faint());
            empty.setLineSpacing(dp(4), 1f);
            card.addView(empty);
        } else {
            for (int i = 0; i < data.prefs.size() && i < 4; i++) {
                TextView chip = new TextView(ctx);
                chip.setText(data.prefs.get(i));
                chip.setTextSize(12);
                chip.setTextColor(Colors.body());
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(Colors.chip());
                bg.setCornerRadius(dp(11));
                chip.setBackground(bg);
                chip.setPadding(dp(11), dp(6), dp(11), dp(6));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.bottomMargin = dp(6);
                card.addView(chip, lp);
            }
        }
        entrance.add(card);
        return card;
    }

    private View quickCard() {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setPadding(dp(10), dp(10), dp(10), dp(10));
        card.setBackground(cardBg(Colors.card(), Colors.divider()));

        card.addView(quickButton("\u8bf4\u4e00\u53e5", data.onAsk),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(quickButton("\u653e\u9996\u6b4c", data.onPlay),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(quickButton("\u770b\u5929\u6c14", data.onWeather),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        entrance.add(card);
        return card;
    }

    private View quickButton(String text, final Runnable action) {
        TextView v = new TextView(ctx);
        v.setText(text);
        v.setTextSize(12);
        v.setGravity(Gravity.CENTER);
        v.setPadding(0, dp(10), 0, dp(10));
        v.setTextColor(Colors.body());
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Colors.chip());
        bg.setCornerRadius(dp(14));
        v.setBackground(bg);
        v.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (action != null) action.run();
            }
        });
        return v;
    }

    /** 天气 → 天空渐变（晴蓝 / 阴灰蓝 / 雨深蓝 / 雪灰白）。 */
    private int weatherTop(Weather w) {
        int code = w == null ? 0 : w.code;
        if (code >= 71 && code <= 77) return 0xFF8FA8C8;
        if ((code >= 51 && code <= 67) || (code >= 80 && code <= 82) || code >= 95) return 0xFF3A5A8C;
        if (code == 0 || code == 1) return 0xFF2E7FE8;
        if (code == 2 || code == 3) return 0xFF6E8CB8;
        return 0xFF4A6E9E;
    }

    private int weatherBottom(Weather w) {
        int code = w == null ? 0 : w.code;
        if (code >= 71 && code <= 77) return 0xFFD3DEEC;
        if ((code >= 51 && code <= 67) || (code >= 80 && code <= 82) || code >= 95) return 0xFF6E8CB8;
        if (code == 0 || code == 1) return 0xFF7FC4FF;
        if (code == 2 || code == 3) return 0xFFA8BBD6;
        return 0xFF8FA8C8;
    }

    private GradientDrawable cardBg(int fill, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(22));
        d.setStroke(dp(1), stroke);
        return d;
    }

    private TextView label(String text) {
        TextView v = new TextView(ctx);
        v.setText(text);
        v.setTextSize(10);
        v.setLetterSpacing(0.24f);
        v.setTextColor(0xFF9A9CA2);
        v.setTypeface(android.graphics.Typeface.MONOSPACE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        v.setLayoutParams(lp);
        return v;
    }

    private static int iconRes(int icon) {
        switch (icon) {
            case 1: return R.drawable.ic_cloud;
            case 2: return R.drawable.ic_umbrella;
            case 3: return R.drawable.ic_snow;
            case 4: return R.drawable.ic_wind;
            case 5: return R.drawable.ic_air;
            case 6: return R.drawable.ic_moon;
            default: return R.drawable.ic_sun;
        }
    }

    private int dp(float v) {
        return (int) (v * ctx.getResources().getDisplayMetrics().density);
    }
}
