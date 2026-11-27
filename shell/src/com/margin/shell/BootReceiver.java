package com.margin.shell;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        try {
            context.startForegroundService(new Intent(context, ShellService.class));
        } catch (Throwable ignored) { }
    }
}
