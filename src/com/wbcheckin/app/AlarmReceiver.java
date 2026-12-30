package com.wbcheckin.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.PowerManager;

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

        Intent svc = new Intent(app, RunService.class)
                .setAction(RunService.ACTION_RUN)
                .putExtra(RunService.EXTRA_SOURCE, "alarm");
        try {
            if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(svc);
            else app.startService(svc);
        } catch (Throwable e) {
            final PendingResult pr = goAsync();
            new Thread(() -> {
                PowerManager.WakeLock wl = null;
                try {
                    PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
                    if (pm != null) {
                        wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "wbcheckin:alarm");
                        wl.acquire(10 * 60 * 1000L);
                    }
                    RunService.runAllBlocking(app, "alarm");
                } catch (Throwable ignored) {
                } finally {
                    if (wl != null) {
                        try {
                            if (wl.isHeld()) wl.release();
                        } catch (Exception ignored) {
                        }
                    }
                    try {
                        pr.finish();
                    } catch (Exception ignored) {
                    }
                }
            }, "wb-alarm").start();
        }
    }
}
