package com.margin.home;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 百变卡片：把模型给的 JSON 渲染成一屏信息卡。
 *
 * 支持块：hero / kv / list / text / actions（v1）。未知块直接跳过，任何异常都退化成纯文本。
 */
public class CardPanel extends FrameLayout {

    public interface ActionHandler { void onAction(String action, String arg); }

    private final Context ctx;
    private final LinearLayout card;
    private ActionHandler handler;

    public CardPanel(Context c, JSONObject spec, ActionHandler h) {
        super(c);
        this.ctx = c;
        this.handler = h;
        setClickable(true);
        setBackgroundColor(Colors.surface());
        setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { dismiss(); }
        });

        card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Colors.card());
        bg.setCornerRadius(dp(28));
        bg.setStroke(dp(1), Colors.divider());
        card.setBackground(bg);
        card.setElevation(dp(14));
        card.setPadding(dp(32), dp(26), dp(32), dp(22));
        card.setClickable(true);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                dp(700), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        clp.topMargin = dp(30);
        clp.bottomMargin = dp(30);
        addView(card, clp);

        build(spec);
    }

    private void build(JSONObject spec) {
        if (spec == null) return;
        String title = opt(spec, "title", "");
        String sub = opt(spec, "subtitle", "");
        if (!title.isEmpty()) {
            TextView t = new TextView(ctx);
            t.setText(title);
            t.setTextSize(25);
            t.setTextColor(Colors.primary());
            t.setTypeface(Fonts.serif(ctx), android.graphics.Typeface.ITALIC);
            card.addView(t);
        }
        if (!sub.isEmpty()) {
            TextView s = new TextView(ctx);
            s.setText(sub);
            s.setTextSize(11);
            s.setTextColor(Colors.faint());
            s.setLetterSpacing(0.08f);
            s.setTypeface(android.graphics.Typeface.MONOSPACE);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(6);
            card.addView(s, lp);
        }

        View divider = new View(ctx);
        divider.setBackgroundColor(Colors.divider());
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        dlp.topMargin = dp(16);
        dlp.bottomMargin = dp(6);
        card.addView(divider, dlp);

        JSONArray blocks = spec.optJSONArray("blocks");
        int shown = 0;
        if (blocks != null) {
            for (int i = 0; i < blocks.length() && shown < 12; i++) {
                JSONObject b = blocks.optJSONObject(i);
                if (b == null) continue;
                String type = b.optString("type", "");
                try {
                    if ("hero".equals(type)) addHero(b);
                    else if ("kv".equals(type)) addKv(b);
                    else if ("list".equals(type)) addList(b);
                    else if ("text".equals(type)) addText(b);
                    else if ("actions".equals(type)) addActions(b);
                    else if ("bars".equals(type)) addBars(b);
                    else if ("chips".equals(type)) addChips(b);
                    else continue;
                    shown++;
                } catch (Throwable ignored) { }
            }
        }

        if (shown == 0) {
            TextView fallback = new TextView(ctx);
            fallback.setText(opt(spec, "fallback", "没有内容"));
            fallback.setTextSize(15);
            fallback.setTextColor(Colors.body());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(10);
            card.addView(fallback, lp);
        }

        TextView hint = new TextView(ctx);
        hint.setText("点空白处关闭");
        hint.setTextSize(10);
        hint.setTextColor(0xFFB0B2B8);
        hint.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hp.topMargin = dp(18);
        card.addView(hint, hp);
    }

    // ---------- 块 ----------

    private void addHero(JSONObject b) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(12);
        rlp.bottomMargin = dp(4);
        card.addView(row, rlp);

        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        row.addView(col, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView v = new TextView(ctx);
        v.setText(opt(b, "value", "--"));
        v.setTextSize(44);
        v.setIncludeFontPadding(false);
        v.setTextColor(Colors.primary());
        v.setTypeface(Fonts.serif(ctx));
        col.addView(v);

        String label = opt(b, "label", "");
        if (!label.isEmpty()) {
            TextView l = new TextView(ctx);
            l.setText(label);
            l.setTextSize(11);
            l.setTextColor(Colors.faint());
            l.setLetterSpacing(0.1f);
            col.addView(l);
        }
    }

    private void addKv(JSONObject b) {
        JSONArray items = b.optJSONArray("items");
        if (items == null) return;
        for (int i = 0; i < items.length() && i < 8; i++) {
            JSONArray pair = items.optJSONArray(i);
            if (pair == null || pair.length() < 2) continue;
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, dp(5), 0, dp(5));
            card.addView(row);

            TextView k = new TextView(ctx);
            k.setText(pair.optString(0, ""));
            k.setTextSize(12);
            k.setTextColor(Colors.faint());
            row.addView(k, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView v = new TextView(ctx);
            v.setText(pair.optString(1, ""));
            v.setTextSize(14);
            v.setTextColor(Colors.primary());
            row.addView(v);
        }
    }

    private void addList(JSONObject b) {
        JSONArray items = b.optJSONArray("items");
        if (items == null) return;
        for (int i = 0; i < items.length() && i < 8; i++) {
            JSONObject it = items.optJSONObject(i);
            if (it == null) continue;
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(6), 0, dp(6));
            card.addView(row);

            View dot = new View(ctx);
            GradientDrawable db = new GradientDrawable();
            db.setShape(GradientDrawable.OVAL);
            db.setColor(0xFF00AEEC);
            dot.setBackground(db);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(6), dp(6));
            dlp.rightMargin = dp(14);
            row.addView(dot, dlp);

            LinearLayout texts = new LinearLayout(ctx);
            texts.setOrientation(LinearLayout.VERTICAL);
            row.addView(texts, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView t = new TextView(ctx);
            t.setText(it.optString("t", ""));
            t.setTextSize(15);
            t.setTextColor(Colors.primary());
            texts.addView(t);

            String d = it.optString("d", "");
            if (!d.isEmpty()) {
                TextView sub = new TextView(ctx);
                sub.setText(d);
                sub.setTextSize(12);
                sub.setTextColor(Colors.secondary());
                texts.addView(sub);
            }

            String right = it.optString("r", "");
            if (!right.isEmpty()) {
                TextView r = new TextView(ctx);
                r.setText(right);
                r.setTextSize(14);
                r.setTextColor(Colors.primary());
                row.addView(r);
            }
        }
    }

    private void addText(JSONObject b) {
        String text = opt(b, "text", "");
        if (text.isEmpty()) return;
        TextView t = new TextView(ctx);
        t.setText(text);
        t.setTextSize(14);
        t.setTextColor(Colors.body());
        t.setLineSpacing(dp(5), 1f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        card.addView(t, lp);
    }

    /** 进度条组：items = [{label, value(0-100), text}]。 */
    private void addBars(JSONObject b) {
        JSONArray items = b.optJSONArray("items");
        if (items == null) return;
        int max = b.optInt("max", 100);
        if (max <= 0) max = 100;
        for (int i = 0; i < items.length() && i < 6; i++) {
            final JSONObject it = items.optJSONObject(i);
            if (it == null) continue;
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = dp(9);
            card.addView(row, rlp);

            TextView label = new TextView(ctx);
            label.setText(it.optString("label", ""));
            label.setTextSize(12);
            label.setTextColor(Colors.secondary());
            row.addView(label, new LinearLayout.LayoutParams(dp(64),
                    ViewGroup.LayoutParams.WRAP_CONTENT));

            FrameLayout track = new FrameLayout(ctx);
            GradientDrawable tb = new GradientDrawable();
            tb.setColor(Colors.chip());
            tb.setCornerRadius(dp(4));
            track.setBackground(tb);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, dp(8), 1f);
            tlp.leftMargin = dp(8);
            tlp.rightMargin = dp(8);
            row.addView(track, tlp);

            View fill = new View(ctx);
            GradientDrawable fb = new GradientDrawable();
            fb.setColor(0xFF00AEEC);
            fb.setCornerRadius(dp(4));
            fill.setBackground(fb);
            int value = Math.max(0, Math.min(max, it.optInt("value", 0)));
            final float frac = value / (float) max;
            track.addView(fill, new FrameLayout.LayoutParams(0, dp(8)));

            TextView val = new TextView(ctx);
            val.setText(it.optString("text", value + "%"));
            val.setTextSize(12);
            val.setTextColor(Colors.body());
            row.addView(val, new LinearLayout.LayoutParams(dp(64),
                    ViewGroup.LayoutParams.WRAP_CONTENT));

            // 布局完成后再按比例设置宽度
            final FrameLayout trackRef = track;
            final View fillRef = fill;
            track.post(new Runnable() {
                @Override public void run() {
                    int w = trackRef.getWidth();
                    ViewGroup.LayoutParams lp = fillRef.getLayoutParams();
                    lp.width = Math.max(2, (int) (w * frac));
                    fillRef.setLayoutParams(lp);
                }
            });
        }
    }

    /** 标签组：items = ["带伞", "加衣"]。 */
    private void addChips(JSONObject b) {
        JSONArray items = b.optJSONArray("items");
        if (items == null) return;
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(12);
        card.addView(row, rlp);
        for (int i = 0; i < items.length() && i < 6; i++) {
            String text = items.optString(i, "");
            if (text.isEmpty()) continue;
            TextView chip = new TextView(ctx);
            chip.setText(text);
            chip.setTextSize(12);
            chip.setTextColor(Colors.body());
            chip.setPadding(dp(12), dp(7), dp(12), dp(7));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Colors.chip());
            bg.setCornerRadius(dp(12));
            chip.setBackground(bg);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = dp(8);
            row.addView(chip, lp);
        }
    }

    private void addActions(JSONObject b) {
        JSONArray items = b.optJSONArray("items");
        if (items == null) return;
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(16);
        card.addView(row, rlp);
        for (int i = 0; i < items.length() && i < 3; i++) {
            final JSONObject it = items.optJSONObject(i);
            if (it == null) continue;
            TextView btn = new TextView(ctx);
            btn.setText(it.optString("label", "好"));
            btn.setTextSize(13);
            btn.setTextColor(Colors.primary());
            btn.setGravity(Gravity.CENTER);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Colors.chip());
            bg.setCornerRadius(dp(16));
            btn.setBackground(bg);
            btn.setPadding(dp(16), dp(11), dp(16), dp(11));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = dp(10);
            btn.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    String action = it.optString("action", "ask");
                    String arg = it.optString("arg", "");
                    if (handler != null) handler.onAction(action, arg);
                }
            });
            row.addView(btn, lp);
        }
    }

    public void playIntro() {
        card.setAlpha(0f);
        card.setScaleX(0.96f);
        card.setScaleY(0.96f);
        card.setTranslationY(dp(20));
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
                .setDuration(340).setInterpolator(new OvershootInterpolator(0.7f)).start();
        setAlpha(0f);
        animate().alpha(1f).setDuration(180).start();
    }

    public void dismiss() {
        animate().alpha(0f).setDuration(160).withEndAction(new Runnable() {
            @Override public void run() {
                try { ((ViewGroup) getParent()).removeView(CardPanel.this); } catch (Throwable ignored) { }
            }
        }).start();
    }

    private static String opt(JSONObject o, String key, String def) {
        String v = o.optString(key, def);
        if (v == null) v = def;
        if (v.length() > 400) v = v.substring(0, 400);
        return v;
    }

    private int dp(float v) {
        return (int) (v * ctx.getResources().getDisplayMetrics().density);
    }
}
