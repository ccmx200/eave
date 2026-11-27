package com.margin.shell;

import android.content.Context;
import android.graphics.Bitmap;
import android.widget.FrameLayout;

/**
 * 控制中心面板的公共接口：原生 View 版（ControlCenter）和 WebView 版
 * （WebControlCenter）都实现这一套，ControlService 只依赖这里。
 */
public abstract class ControlPanel extends FrameLayout {

    public interface OnHide { void onHide(); }

    public ControlPanel(Context c) {
        super(c);
    }

    public abstract void setOnHide(OnHide cb);

    public abstract void show();

    public abstract void hide();

    public abstract void setBackdrop(Bitmap bm);
}
