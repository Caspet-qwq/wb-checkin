package com.wbcheckin.app;

import android.content.Context;

import java.util.Calendar;

/**
 * 漏执行补偿：定时已开启、今天设定的时间已经过了、而今天还一次都没跑过时返回 true。
 * 由打开应用（onResume）与开机 / 覆盖安装后的广播检查，触发一次补执行，
 * 避免非精确闹钟被延迟、闹钟被系统清掉、或恰好在到点前打开应用把当天闹钟顶到明天。
 */
final class CatchUp {
    private CatchUp() {
    }

    static boolean due(Context ctx) {
        Store s = new Store(ctx);
        if (!s.scheduleEnabled()) return false;
        if (s.accounts().isEmpty()) return false;
        long now = System.currentTimeMillis();
        Calendar t = Calendar.getInstance();
        t.set(Calendar.HOUR_OF_DAY, s.hour());
        t.set(Calendar.MINUTE, s.minute());
        t.set(Calendar.SECOND, 0);
        t.set(Calendar.MILLISECOND, 0);
        if (now < t.getTimeInMillis()) return false;
        return !Scheduler.dateKey(now).equals(s.lastRunDate());
    }
}
