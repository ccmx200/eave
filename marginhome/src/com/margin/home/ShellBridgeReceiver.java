package com.margin.home;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 独立 Shell 进程发来的设置/打开请求；保持首页仍是唯一状态持有者。 */
public class ShellBridgeReceiver extends BroadcastReceiver {

    @Override public void onReceive(Context c, Intent i) {
        if (i == null || i.getAction() == null) return;
        String a = i.getAction();
        try {
            if ("com.margin.shell.SET_NIGHT_VOL".equals(a)) {
                Settings.setBool(c, Settings.KEY_MUSIC_NIGHT_VOL, i.getBooleanExtra("value", false));
                MainActivity.onNightVolumeChanged();
                ShellStateNotifier.sendIfChanged(c);
            } else if ("com.margin.shell.SET_AUTO_QUEUE".equals(a)) {
                Settings.setBool(c, Settings.KEY_MUSIC_AUTO_QUEUE, i.getBooleanExtra("value", true));
                ShellStateNotifier.sendIfChanged(c);
            } else if ("com.margin.shell.SET_DIM".equals(a)) {
                c.getSharedPreferences("margin_home", Context.MODE_PRIVATE).edit()
                        .putInt("dim_after_sec", i.getBooleanExtra("value", false) ? 300 : 0)
                        .apply();
                MainActivity.onDimPrefsChanged();
                ShellStateNotifier.sendIfChanged(c);
            } else if ("com.margin.shell.SET_NIGHT_MODE".equals(a)) {
                String mode = NightMode.normalizeMode(i.getStringExtra("mode"));
                Settings.setString(c, Settings.KEY_HOME_NIGHT_MODE, mode);
                Settings.setBool(c, Settings.KEY_HOME_NIGHT_AUTO, NightMode.MODE_AUTO.equals(mode));
                MainActivity.onNightModeSettingChanged(c);
            } else if ("com.margin.shell.SET_CAMWAKE".equals(a)) {
                // 桌面先落意图状态（快照立刻生效），再转发给 CamWake 实际执行。
                boolean on = i.getBooleanExtra("value", true);
                Settings.setBool(c, Settings.KEY_MOTION_WAKE, on);
                CamWakeReceiver.setEnabled(c, on);
                CamWakeReceiver.query(c);
                ShellStateNotifier.sendIfChanged(c);
            } else if ("com.margin.shell.QUERY_STATE".equals(a)) {
                ShellStateNotifier.invalidate();
                ShellStateNotifier.send(c);
            } else if ("com.margin.shell.START_ASSISTANT".equals(a)) {
                Assistant.start(c.getApplicationContext());
            } else if ("com.margin.shell.OPEN_HOME".equals(a)) {
                Intent open = new Intent(c, MainActivity.class);
                open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                if (i.getBooleanExtra("apps", false)) open.putExtra("apps", true);
                if (i.getBooleanExtra("about", false)) open.putExtra("about", true);
                if (i.getBooleanExtra("wake", false)) open.putExtra("wake", true);
                c.startActivity(open);
            }
        } catch (Throwable ignored) { }
    }
}
