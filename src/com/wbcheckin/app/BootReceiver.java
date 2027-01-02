package com.wbcheckin.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 开机、应用更新、系统时间变更后重新排定每日闹钟；开机 / 更新后若今天漏跑则补执行。 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        String a = intent.getAction();
        boolean boot = Intent.ACTION_BOOT_COMPLETED.equals(a);
        boolean replaced = Intent.ACTION_MY_PACKAGE_REPLACED.equals(a);
        boolean timeChanged = Intent.ACTION_TIME_CHANGED.equals(a)
                || Intent.ACTION_TIMEZONE_CHANGED.equals(a);
        if (!boot && !replaced && !timeChanged) return;

        Context app = context.getApplicationContext();
        Scheduler.reschedule(app);
        if ((boot || replaced) && CatchUp.due(app) && !RunService.running) {
            if (!Trigger.start(app, "catchup")) {
                Trigger.fallback(app, "catchup", goAsync());
            }
        }
    }
}
