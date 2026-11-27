package com.margin.shell;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Shell 的入口/授权页；正常运行不需要停留在前台。 */
public class MainActivity extends Activity {

    private static final int REQ_CAPTURE = 41;
    private TextView status;
    private MediaProjectionManager projectionManager;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        projectionManager = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        ScrollView sc = new ScrollView(this);
        sc.setBackgroundColor(0xFFF6F7F8);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(28), dp(30), dp(28), dp(30));
        sc.addView(root);

        TextView title = new TextView(this);
        title.setText("檐下 Shell");
        title.setTextSize(30);
        title.setTextColor(0xFF17181A);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("独立控制中心与边缘手势层\n"
                + "左右边缘向内滑：返回\n"
                + "底部上滑：Home；上滑停住：最近任务\n"
                + "顶部下滑：控制中心\n"
                + "先以普通 App 运行，稳定后再系统化。");
        sub.setTextSize(14);
        sub.setTextColor(0xFF6B7280);
        sub.setPadding(0, dp(8), 0, dp(20));
        root.addView(sub);

        status = new TextView(this);
        status.setTextSize(13);
        status.setTextColor(0xFF374151);
        status.setPadding(0, 0, 0, dp(18));
        root.addView(status);

        root.addView(button("授权悬浮窗", new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:" + getPackageName()));
                    startActivity(i);
                } catch (Throwable ignored) { }
            }
        }));
        root.addView(button("开启无障碍", new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); }
                catch (Throwable ignored) { }
            }
        }));
        root.addView(button("授权截屏（控制中心背景）", new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    startActivityForResult(projectionManager.createScreenCaptureIntent(), REQ_CAPTURE);
                } catch (Throwable ignored) { }
            }
        }));
        root.addView(button("启动 Shell", new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    startForegroundService(new Intent(MainActivity.this, ShellService.class));
                } catch (Throwable ignored) { }
            }
        }));
        root.addView(button("停止 Shell", new View.OnClickListener() {
            @Override public void onClick(View v) {
                stopService(new Intent(MainActivity.this, ShellService.class));
            }
        }));

        setContentView(sc);
        if (Settings.canDrawOverlays(this)) {
            try {
                startForegroundService(new Intent(this, ShellService.class));
            } catch (Throwable ignored) { }
        }
    }

    @Override protected void onResume() {
        super.onResume();
        StringBuilder sb = new StringBuilder();
        sb.append(Settings.canDrawOverlays(this) ? "悬浮窗：已授权" : "悬浮窗：未授权");
        sb.append("\n无障碍：");
        try {
            String s = Settings.Secure.getString(getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            sb.append(s != null && s.contains(getPackageName() + "/") ? "已连接" : "未连接");
        } catch (Throwable t) {
            sb.append("未知");
        }
        sb.append("\n服务：");
        sb.append(ShellService.isRunning() ? "运行中" : "未启动");
        sb.append("\n控制中心背景：");
        sb.append(ShellService.hasProjection() ? "已授权" : "未授权（先用暗色）");
        if (status != null) status.setText(sb.toString());
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_CAPTURE && resultCode == RESULT_OK && data != null) {
            try {
                startForegroundService(new Intent(this, ShellService.class));
                ShellService.attachProjection(resultCode, data);
            } catch (Throwable ignored) { }
            onResume();
        }
    }

    private Button button(String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTextColor(0xFF17181A);
        b.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52));
        lp.bottomMargin = dp(10);
        b.setLayoutParams(lp);
        b.setBackgroundColor(Color.WHITE);
        b.setOnClickListener(l);
        return b;
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
