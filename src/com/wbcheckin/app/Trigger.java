package com.wbcheckin.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.PowerManager;

/** 启动执行服务；后台受限时降级为广播 goAsync 线程直接执行。 */
final class Trigger {
    private Trigger() {
    }

    /** 尝试以前台服务启动；成功返回 true，失败（如 Android 12+ 后台启动前台服务被拒）返回 false。 */
    static boolean start(Context ctx, String source) {
        Intent svc = new Intent(ctx, RunService.class)
                .setAction(RunService.ACTION_RUN)
                .putExtra(RunService.EXTRA_SOURCE, source);
        try {
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(svc);
            else ctx.startService(svc);
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    /** 降级路径：在广播 goAsync 的有效期内持唤醒锁同步执行全部账号。 */
    static void fallback(final Context app, final String source, final BroadcastReceiver.PendingResult pr) {
        new Thread(() -> {
            PowerManager.WakeLock wl = null;
            try {
                PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
                if (pm != null) {
                    wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "wbcheckin:alarm");
                    wl.acquire(10 * 60 * 1000L);
                }
                RunService.runAllBlocking(app, source);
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
