package com.wbcheckin.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;
import android.os.PowerManager;

import java.util.ArrayList;
import java.util.List;

/** 前台服务：逐个账号执行签到与猫猫旅行，执行完更新通知并结束。 */
public class RunService extends Service {
    static final String ACTION_RUN = "com.wbcheckin.app.action.RUN";
    static final String EXTRA_SOURCE = "source";
    static final int NOTIF_ID = 2001;
    static final String CHANNEL = "run";

    static volatile boolean running = false;
    static volatile String progress = "";

    @Override
    public void onCreate() {
        super.onCreate();
        ensureChannel(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(NOTIF_ID, buildNotification(this, "正在签到与派遣…"));
        if (running) {
            stopSelf();
            return START_NOT_STICKY;
        }
        running = true;
        progress = "正在执行…";
        final String src = intent != null && intent.getStringExtra(EXTRA_SOURCE) != null
                ? intent.getStringExtra(EXTRA_SOURCE) : "manual";
        final Context app = getApplicationContext();
        Thread t = new Thread(() -> {
            PowerManager.WakeLock wl = null;
            try {
                PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
                if (pm != null) {
                    wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "wbcheckin:run");
                    wl.acquire(15 * 60 * 1000L);
                }
                runAllBlocking(app, src);
            } catch (Throwable e) {
                progress = "执行异常：" + e.getClass().getSimpleName();
            } finally {
                running = false;
                if (wl != null) {
                    try {
                        if (wl.isHeld()) wl.release();
                    } catch (Exception ignored) {
                    }
                }
            }
            try {
                NotificationManager nm = (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null) nm.notify(NOTIF_ID, buildNotification(app, progress));
            } catch (Exception ignored) {
            }
            stopForeground(STOP_FOREGROUND_DETACH);
            stopSelf();
        }, "wb-run");
        t.start();
        return START_NOT_STICKY;
    }

    /** 同步执行全部账号（也可被闹钟接收器的降级路径直接调用）。 */
    static String runAllBlocking(Context ctx, String source) {
        Store store = new Store(ctx);
        if (("alarm".equals(source) || "catchup".equals(source)) && !store.scheduleEnabled()) {
            progress = "定时已关闭，已跳过";
            return progress;
        }
        List<Store.Account> list = new ArrayList<>(store.accounts());
        if (list.isEmpty()) {
            progress = "还没有账号";
            return progress;
        }
        int okCount = 0;
        StringBuilder all = new StringBuilder();
        for (Store.Account acc : list) {
            progress = "正在执行：" + acc.displayName();
            Runner.Outcome r = Runner.runAccount(acc);
            long now = System.currentTimeMillis();
            acc.lastRunAt = now;
            acc.lastRunDate = Scheduler.dateKey(now);
            boolean ok = r.ok && !r.authExpired;
            acc.lastOk = ok;
            acc.lastSummary = r.authExpired ? "登录已失效，请重新登录" : r.summary;
            store.upsertAccount(acc);
            store.addLog(Ui.hhmm(now) + "  " + acc.displayName() + "：" + acc.lastSummary);
            if (ok) okCount++;
            all.append(acc.displayName()).append("：").append(acc.lastSummary).append("\n");
        }
        store.setLastRunDate(Scheduler.dateKey(System.currentTimeMillis()));
        progress = okCount + "/" + list.size() + " 个账号执行成功";
        Scheduler.reschedule(ctx);
        return all.toString();
    }

    private static void ensureChannel(Context c) {
        try {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null || nm.getNotificationChannel(CHANNEL) != null) return;
            NotificationChannel ch = new NotificationChannel(CHANNEL, "执行状态", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            ch.enableVibration(false);
            ch.setSound(null, null);
            nm.createNotificationChannel(ch);
        } catch (Exception ignored) {
        }
    }

    static Notification buildNotification(Context c, String text) {
        Intent i = new Intent(c, MainActivity.class);
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (android.os.Build.VERSION.SDK_INT >= 23) piFlags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getActivity(c, 2002, i, piFlags);
        ensureChannel(c);
        return new Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("WB 签到")
                .setContentText(text)
                .setOnlyAlertOnce(true)
                .setContentIntent(pi)
                .build();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
