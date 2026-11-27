package com.margin.home;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 开机自启：等系统稳定后拉起面板。 */
public class BootReceiver extends BroadcastReceiver {

    @Override public void onReceive(final Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())
                && !Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(intent.getAction())) return;
        final PendingResult pending = goAsync();
        new Thread(new Runnable() {
            @Override public void run() {
                try { Thread.sleep(8000); } catch (InterruptedException ignored) { }
                try { NavService.ensureEnabled(context); } catch (Throwable ignored) { }
                try { PowerSchedule.apply(context); } catch (Throwable ignored) { }
                try { context.startService(new Intent(context, ControlService.class)); } catch (Throwable ignored) { }
                try {
                    Intent i = new Intent(context, MainActivity.class);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    context.startActivity(i);
                } catch (Exception ignored) { }
                pending.finish();
            }
        }).start();
    }
}
