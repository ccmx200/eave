package com.margin.shell;

import android.content.Context;
import android.graphics.Typeface;

/** 优先加载 assets 里的 Margin 字体，失败时回退系统字体。 */
public final class Fonts {

    private static Typeface serif;
    private static Typeface sans;

    private Fonts() { }

    public static Typeface serif(Context c) {
        if (serif == null) serif = load(c, "MarginSerif-SC.ttf", Typeface.SERIF);
        return serif;
    }

    public static Typeface sans(Context c) {
        if (sans == null) sans = load(c, "MarginSans-SC.ttf", Typeface.SANS_SERIF);
        return sans;
    }

    private static Typeface load(Context c, String asset, Typeface fallback) {
        try {
            return Typeface.createFromAsset(c.getAssets(), asset);
        } catch (Exception e) {
            return fallback;
        }
    }
}
