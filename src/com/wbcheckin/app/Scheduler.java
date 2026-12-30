package com.wbcheckin.app;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/** 每日定时：AlarmManager 精确闹钟，触发后由 AlarmReceiver 重新排下一天。 */
final class Scheduler {
    static final String ACTION_RUN = "com.wbcheckin.app.ACTION_RUN";
    private static final int REQ_CODE = 1001;

    private Scheduler() {
    }

    static String dateKey(long ms) {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(new Date(ms));
    }

    static long nextTrigger(int hour, int minute) {
        Calendar now = Calendar.getInstance();
        Calendar t = Calendar.getInstance();
        t.set(Calendar.HOUR_OF_DAY, hour);
        t.set(Calendar.MINUTE, minute);
        t.set(Calendar.SECOND, 0);
        t.set(Calendar.MILLISECOND, 0);
        if (!t.after(now)) t.add(Calendar.DAY_OF_YEAR, 1);
        return t.getTimeInMillis();
    }

    static boolean canExact(Context ctx) {
        if (Build.VERSION.SDK_INT >= 31) {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            return am != null && am.canScheduleExactAlarms();
        }
        return true;
    }

    private static PendingIntent pending(Context ctx) {
        Intent i = new Intent(ctx, AlarmReceiver.class);
        i.setAction(ACTION_RUN);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(ctx, REQ_CODE, i, flags);
    }

    static void reschedule(Context ctx) {
        Store s = new Store(ctx);
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent pi = pending(ctx);
        am.cancel(pi);
        if (!s.scheduleEnabled()) return;
        long at = nextTrigger(s.hour(), s.minute());
        try {
            if (canExact(ctx)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            }
        } catch (SecurityException e) {
            try {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            } catch (Exception ignored) {
            }
        }
    }

    /** 例如「今天 09:00」/「明天 09:00」。 */
    static String nextLabel(Context ctx) {
        Store s = new Store(ctx);
        if (!s.scheduleEnabled()) return "已关闭";
        long at = nextTrigger(s.hour(), s.minute());
        Calendar now = Calendar.getInstance();
        Calendar t = Calendar.getInstance();
        t.setTimeInMillis(at);
        boolean sameDay = now.get(Calendar.YEAR) == t.get(Calendar.YEAR)
                && now.get(Calendar.DAY_OF_YEAR) == t.get(Calendar.DAY_OF_YEAR);
        return (sameDay ? "今天 " : "明天 ") + Ui.two(s.hour()) + ":" + Ui.two(s.minute());
    }
}
