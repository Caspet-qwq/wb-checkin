package com.wbcheckin.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** 本机存储：账号、定时设置、运行记录。所有数据只保存在应用私有目录。 */
final class Store {
    private static final String PREF = "wb_checkin";
    private final SharedPreferences sp;

    Store(Context c) {
        sp = c.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    static final class Account {
        String id = "";
        String uid = "";
        String nick = "";
        String cookie = "";
        long addedAt = 0L;
        long lastRunAt = 0L;
        String lastRunDate = "";
        String lastSummary = "";
        boolean lastOk = false;

        String displayName() {
            if (nick != null && !nick.trim().isEmpty()) return nick.trim();
            if (uid != null && uid.length() >= 8) return "账号 " + uid.substring(0, 8);
            return "账号";
        }

        JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", id);
                o.put("uid", uid);
                o.put("nick", nick);
                o.put("cookie", cookie);
                o.put("addedAt", addedAt);
                o.put("lastRunAt", lastRunAt);
                o.put("lastRunDate", lastRunDate);
                o.put("lastSummary", lastSummary);
                o.put("lastOk", lastOk);
            } catch (Exception ignored) {
            }
            return o;
        }

        static Account fromJson(JSONObject o) {
            Account a = new Account();
            if (o == null) return a;
            a.id = o.optString("id", "");
            a.uid = o.optString("uid", "");
            a.nick = o.optString("nick", "");
            a.cookie = o.optString("cookie", "");
            a.addedAt = o.optLong("addedAt", 0L);
            a.lastRunAt = o.optLong("lastRunAt", 0L);
            a.lastRunDate = o.optString("lastRunDate", "");
            a.lastSummary = o.optString("lastSummary", "");
            a.lastOk = o.optBoolean("lastOk", false);
            return a;
        }
    }

    synchronized List<Account> accounts() {
        List<Account> list = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(sp.getString("accounts", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) list.add(Account.fromJson(o));
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    private synchronized void saveAccounts(List<Account> list) {
        JSONArray arr = new JSONArray();
        for (Account a : list) arr.put(a.toJson());
        sp.edit().putString("accounts", arr.toString()).apply();
    }

    /** 同 id 或同 uid 则更新（保留执行记录），否则追加。 */
    synchronized void upsertAccount(Account acc) {
        List<Account> list = accounts();
        int idx = -1;
        for (int i = 0; i < list.size(); i++) {
            Account a = list.get(i);
            boolean sameId = acc.id != null && !acc.id.isEmpty() && a.id.equals(acc.id);
            boolean sameUid = !acc.uid.isEmpty() && a.uid.equals(acc.uid);
            if (sameId || sameUid) {
                idx = i;
                break;
            }
        }
        if (idx >= 0) {
            Account old = list.get(idx);
            acc.id = old.id;
            if (acc.addedAt == 0L) acc.addedAt = old.addedAt;
            if (acc.lastRunAt == 0L) {
                acc.lastRunAt = old.lastRunAt;
                acc.lastRunDate = old.lastRunDate;
                acc.lastSummary = old.lastSummary;
                acc.lastOk = old.lastOk;
            }
            list.set(idx, acc);
        } else {
            if (acc.id == null || acc.id.isEmpty()) acc.id = java.util.UUID.randomUUID().toString();
            if (acc.addedAt == 0L) acc.addedAt = System.currentTimeMillis();
            list.add(acc);
        }
        saveAccounts(list);
    }

    synchronized void removeAccount(String id) {
        List<Account> list = accounts();
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).id.equals(id)) list.remove(i);
        }
        saveAccounts(list);
    }

    synchronized Account findById(String id) {
        for (Account a : accounts()) if (a.id.equals(id)) return a;
        return null;
    }

    synchronized Account findByUid(String uid) {
        for (Account a : accounts()) if (a.uid.equals(uid)) return a;
        return null;
    }

    // ---------- 定时设置 ----------

    boolean scheduleEnabled() {
        return sp.getBoolean("sched_on", true);
    }

    void setScheduleEnabled(boolean on) {
        sp.edit().putBoolean("sched_on", on).apply();
    }

    int hour() {
        return sp.getInt("hour", 9);
    }

    int minute() {
        return sp.getInt("minute", 0);
    }

    void setTime(int h, int m) {
        sp.edit().putInt("hour", h).putInt("minute", m).apply();
    }

    /** 最近一次执行（手动 / 定时 / 补执行）的日期 yyyy-MM-dd；旧数据没有时回退到账号里最新的执行日期。 */
    String lastRunDate() {
        String d = sp.getString("last_run_date", "");
        if (d != null && !d.isEmpty()) return d;
        String latest = "";
        for (Account a : accounts()) {
            if (a.lastRunDate != null && a.lastRunDate.compareTo(latest) > 0) latest = a.lastRunDate;
        }
        return latest;
    }

    void setLastRunDate(String date) {
        sp.edit().putString("last_run_date", date).apply();
    }

    // ---------- 外观 ----------

    /** 0 跟随系统 / 1 浅色 / 2 深色。 */
    int themeMode() {
        return sp.getInt("theme_mode", 0);
    }

    void setThemeMode(int mode) {
        sp.edit().putInt("theme_mode", mode).apply();
    }

    // ---------- 运行记录 ----------

    synchronized void addLog(String line) {
        List<String> logs = logs();
        logs.add(0, line);
        while (logs.size() > 60) logs.remove(logs.size() - 1);
        JSONArray arr = new JSONArray();
        for (String s : logs) arr.put(s);
        sp.edit().putString("logs", arr.toString()).apply();
    }

    synchronized List<String> logs() {
        List<String> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(sp.getString("logs", "[]"));
            for (int i = 0; i < arr.length(); i++) out.add(arr.optString(i, ""));
        } catch (Exception ignored) {
        }
        return out;
    }
}
