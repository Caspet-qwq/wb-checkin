package com.wbcheckin.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 定时闹钟触发：启动前台服务执行；若系统禁止后台启动前台服务则降级为 goAsync 线程直接执行。 */
public class AlarmReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(final Context context, Intent intent) {
        if (intent == null || !Scheduler.ACTION_RUN.equals(intent.getAction())) return;
        final Context app = context.getApplicationContext();
        Store store = new Store(app);
        // 先把下一天的闹钟排上，避免执行过程中丢失
        Scheduler.reschedule(app);
        if (!store.scheduleEnabled()) return;
        if (RunService.running) return;

        if (Trigger.start(app, "alarm")) return;
        final PendingResult pr = goAsync();
        Trigger.fallback(app, "alarm", pr);
    }
}
