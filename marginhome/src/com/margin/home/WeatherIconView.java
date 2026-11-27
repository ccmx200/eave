package com.margin.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.View;

/**
 * 天气图标：统一使用 Material 风格的矢量图，避免小尺寸自绘/emoji 糊成白块。
 * 晴 / 少云 / 阴 / 雾 / 雨 / 雪 / 雷暴 / 未知，全部可染色。
 */
public class WeatherIconView extends View {

    private int inkColor = Colors.primary();
    private boolean inkOverridden = false;   // 外部显式设色（如白色 chip 图标）时不跟随夜间
    private int code = 0;
    private Drawable icon;

    public WeatherIconView(Context c) { this(c, null); }

    public WeatherIconView(Context c, AttributeSet a) {
        super(c, a);
        icon = load(0);
    }

    public void setCode(int c) {
        if (code == c) return;
        code = c;
        icon = load(c);
        invalidate();
    }

    public void setInk(int color) {
        inkColor = color;
        inkOverridden = true;
        invalidate();
    }

    private int resForCode(int c) {
        if (c == 0) return R.drawable.ic_weather_sunny;
        if (c == 1 || c == 2) return R.drawable.ic_weather_partly;
        if (c == 45 || c == 48) return R.drawable.ic_weather_fog;
        if (c >= 95) return R.drawable.ic_weather_thunder;
        if ((c >= 71 && c <= 77) || c == 85 || c == 86) return R.drawable.ic_weather_snow;
        if ((c >= 51 && c <= 67) || (c >= 80 && c <= 82)) return R.drawable.ic_weather_rain;
        return R.drawable.ic_weather_cloudy;
    }

    private Drawable load(int c) {
        try {
            Drawable d = getResources().getDrawable(resForCode(c));
            if (d != null) d = d.mutate();
            return d;
        } catch (Throwable t) {
            return null;
        }
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        if (icon == null) return;
        icon.setTint(inkOverridden ? inkColor : Colors.primary());
        icon.setBounds(0, 0, getWidth(), getHeight());
        icon.draw(c);
    }
}
