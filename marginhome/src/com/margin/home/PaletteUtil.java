package com.margin.home;

import android.graphics.Bitmap;
import android.graphics.Color;

/** 从封面提取主色（ColorOS 的 adaptive color sync 的简化实现）。 */
public final class PaletteUtil {

    private PaletteUtil() { }

    public static int dominant(Bitmap bmp) {
        if (bmp == null) return 0xFF3A7BD5;
        int w = Math.min(48, bmp.getWidth());
        int h = Math.min(48, bmp.getHeight());
        if (w <= 0 || h <= 0) return 0xFF3A7BD5;
        Bitmap small = Bitmap.createScaledBitmap(bmp, w, h, false);
        long r = 0, g = 0, b = 0, weight = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int c = small.getPixel(x, y);
                int rr = Color.red(c), gg = Color.green(c), bb = Color.blue(c);
                float[] hsv = new float[3];
                Color.RGBToHSV(rr, gg, bb, hsv);
                float sat = hsv[1];
                float val = hsv[2];
                // 偏向有颜色、不过暗/过亮的像素
                float wgt = 0.15f + sat * 1.6f;
                if (val < 0.08f || val > 0.97f) wgt *= 0.25f;
                r += (long) (rr * wgt);
                g += (long) (gg * wgt);
                b += (long) (bb * wgt);
                weight += (long) wgt * 1000L;
            }
        }
        if (weight == 0) return 0xFF3A7BD5;
        int rr = (int) (r / (double) weight * 1000);
        int gg = (int) (g / (double) weight * 1000);
        int bb = (int) (b / (double) weight * 1000);
        int color = Color.rgb(clamp(rr), clamp(gg), clamp(bb));
        // 提亮并提高饱和度，做强调色
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        hsv[1] = Math.min(1f, Math.max(0.35f, hsv[1] * 1.15f));
        hsv[2] = Math.min(1f, Math.max(0.55f, hsv[2] * 1.05f));
        return Color.HSVToColor(hsv);
    }

    private static int clamp(int v) {
        return v < 0 ? 0 : v > 255 ? 255 : v;
    }

    public static int withAlpha(int color, float alpha) {
        return Color.argb((int) (255 * alpha), Color.red(color), Color.green(color), Color.blue(color));
    }
}
