package com.wbcheckin.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

public class MainActivity extends Activity {
    private static final int REQ_ADD = 11;
    private static final int REQ_RELOGIN = 12;
    private static final int REQ_NOTIF = 21;

    private Store store;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean binding = false;
    /** 本次界面生命周期内是否已弹过精确闹钟引导，避免每次 onResume 重复打扰。 */
    private boolean exactPrompted = false;
    private boolean lastExact = true;

    private TextView btnRun;
    private TextView tvTheme;
    private TextView tvRunHint;
    private TextView tvDate;
    private TextView tvSched;
    private TextView tvExactHint;
    private TextView tvPowerHint;
    private TextView tvAccountsTitle;
    private Switch swSched;
    private LinearLayout accountsBox;

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            boolean was = RunService.running;
            render();
            if (RunService.running) {
                handler.postDelayed(this, 500);
            } else if (was) {
                // 执行状态刚好在渲染期间结束，补一次最终渲染
                render();
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new Store(this);
        Ui.apply(this);
        buildUi();
        lastExact = Scheduler.canExact(this);
        Scheduler.reschedule(this);
        askNotificationPermission();
    }

    @Override
    protected void onResume() {
        super.onResume();
        Ui.apply(this);
        // 回到前台时重新排一次：权限变化（如刚授予精确闹钟）后立即生效
        Scheduler.reschedule(this);

        boolean exact = Scheduler.canExact(this);
        if (store.scheduleEnabled() && !exact) {
            maybePromptExact();
        } else if (store.scheduleEnabled() && exact && !lastExact) {
            toast("「闹钟和提醒」已开启，定时将准点执行");
        }
        lastExact = exact;

        // 今天的定时时间已过却一次都没跑过（闹钟被延迟 / 清掉 / 被 reschedule 顶到明天）：立即补执行
        if (CatchUp.due(this) && !RunService.running) {
            toast("检测到今天还没执行，正在自动补执行");
            startRun("catchup");
        }

        render();
        if (RunService.running) handler.post(poll);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(poll);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacksAndMessages(null);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        render();
    }

    private void askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            try {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
            } catch (Exception ignored) {
            }
        }
    }

    // ---------- 界面 ----------

    private void buildUi() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Ui.BG);
        sv.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int padH = Ui.dp(this, 22);
        root.setPadding(padH, Ui.dp(this, 26), padH, Ui.dp(this, 36));
        sv.addView(root);

        // 标题栏
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(Ui.tv(this, "WorkBuddy 签到", 26, Ui.TEXT, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tvTheme = Ui.tv(this, "", 13, Ui.SUB, false);
        tvTheme.setPadding(Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8));
        tvTheme.setOnClickListener(v -> cycleTheme());
        header.addView(tvTheme);
        final TextView logs = Ui.tv(this, "记录", 14, Ui.SUB, false);
        logs.setPadding(Ui.dp(this, 12), Ui.dp(this, 8), 0, Ui.dp(this, 8));
        logs.setOnClickListener(v -> showLogs());
        header.addView(logs);
        root.addView(header);

        tvDate = Ui.tv(this, "", 13, Ui.SUB, false);
        LinearLayout.LayoutParams dlp = Ui.lpMatch();
        dlp.topMargin = Ui.dp(this, 6);
        tvDate.setLayoutParams(dlp);
        root.addView(tvDate);

        // 主按钮
        btnRun = Ui.tv(this, "一键执行", 16, Ui.ACCENT_TEXT, true);
        btnRun.setGravity(Gravity.CENTER);
        btnRun.setBackground(Ui.round(this, Ui.ACCENT, 27));
        LinearLayout.LayoutParams blp = Ui.lpMatch(Ui.dp(this, 54));
        blp.topMargin = Ui.dp(this, 24);
        btnRun.setLayoutParams(blp);
        btnRun.setOnClickListener(v -> startRun());
        root.addView(btnRun);

        tvRunHint = Ui.tv(this, "", 12, Ui.SUB, false);
        tvRunHint.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hlp = Ui.lpMatch();
        hlp.topMargin = Ui.dp(this, 10);
        tvRunHint.setLayoutParams(hlp);
        root.addView(tvRunHint);

        // 每日定时卡片
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.round(this, Ui.CARD, 20));
        card.setPadding(Ui.dp(this, 18), Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16));
        LinearLayout.LayoutParams clp = Ui.lpMatch();
        clp.topMargin = Ui.dp(this, 24);
        card.setLayoutParams(clp);
        card.setClickable(true);

        LinearLayout srow = new LinearLayout(this);
        srow.setOrientation(LinearLayout.HORIZONTAL);
        srow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.addView(Ui.tv(this, "每日定时", 16, Ui.TEXT, true));
        tvSched = Ui.tv(this, "", 13, Ui.SUB, false);
        LinearLayout.LayoutParams tslp = Ui.lpMatch();
        tslp.topMargin = Ui.dp(this, 5);
        tvSched.setLayoutParams(tslp);
        left.addView(tvSched);
        srow.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        swSched = new Switch(this);
        Ui.styleSwitch(swSched);
        swSched.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (binding) return;
            store.setScheduleEnabled(isChecked);
            Scheduler.reschedule(this);
            if (isChecked && !Scheduler.canExact(this)) {
                exactPrompted = true;
                openExactSettings();
            }
            render();
        });
        srow.addView(swSched);
        card.addView(srow);

        tvExactHint = Ui.tv(this, "", 12, Ui.WARN, false);
        LinearLayout.LayoutParams elp = Ui.lpMatch();
        elp.topMargin = Ui.dp(this, 8);
        tvExactHint.setLayoutParams(elp);
        root.addView(card);

        card.addView(tvExactHint);

        tvPowerHint = Ui.tv(this, "", 12, Ui.WARN, false);
        LinearLayout.LayoutParams plp = Ui.lpMatch();
        plp.topMargin = Ui.dp(this, 8);
        tvPowerHint.setLayoutParams(plp);
        card.addView(tvPowerHint);
        tvPowerHint.setOnClickListener(v -> requestIgnoreBattery());

        card.setOnClickListener(v -> pickTime());
        tvExactHint.setOnClickListener(v -> openExactSettings());

        // 账号区
        LinearLayout arow = new LinearLayout(this);
        arow.setOrientation(LinearLayout.HORIZONTAL);
        arow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams alpp = Ui.lpMatch();
        alpp.topMargin = Ui.dp(this, 26);
        arow.setLayoutParams(alpp);
        tvAccountsTitle = Ui.tv(this, "账号", 13, Ui.SUB, false);
        arow.addView(tvAccountsTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView add = Ui.tv(this, "+ 添加", 14, Ui.TEXT, true);
        add.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), 0, Ui.dp(this, 8));
        add.setOnClickListener(v -> {
            Intent i = new Intent(this, LoginActivity.class);
            startActivityForResult(i, REQ_ADD);
        });
        arow.addView(add);
        root.addView(arow);

        accountsBox = new LinearLayout(this);
        accountsBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams ablp = Ui.lpMatch();
        ablp.topMargin = Ui.dp(this, 6);
        accountsBox.setLayoutParams(ablp);
        root.addView(accountsBox);

        TextView footer = Ui.tv(this, "登录信息仅保存在本机 · 签到与派遣由服务端状态自动判定", 11, Ui.FAINT, false);
        footer.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams flp = Ui.lpMatch();
        flp.topMargin = Ui.dp(this, 22);
        footer.setLayoutParams(flp);
        root.addView(footer);

        setContentView(sv);
    }

    private View accountCard(final Store.Account acc) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 14));
        card.setBackground(Ui.round(this, Ui.CARD, 18));
        LinearLayout.LayoutParams clp = Ui.lpMatch();
        clp.bottomMargin = Ui.dp(this, 10);
        card.setLayoutParams(clp);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = Ui.tv(this, acc.displayName(), 16, Ui.TEXT, true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        String status;
        int color;
        if (acc.lastRunAt == 0) {
            status = "待执行";
            color = Ui.SUB;
        } else if (acc.lastSummary.contains("失效")) {
            status = "登录失效";
            color = Ui.ERR;
        } else if (acc.lastOk) {
            status = "已完成";
            color = Ui.OK;
        } else {
            status = "部分失败";
            color = Ui.WARN;
        }
        row.addView(Ui.tv(this, status, 12, color, true));
        card.addView(row);

        String sub = acc.lastRunAt == 0 ? "尚未执行" : acc.lastSummary;
        TextView subTv = Ui.tv(this, sub, 13, acc.lastRunAt == 0 ? Ui.FAINT : Ui.SUB, false);
        LinearLayout.LayoutParams slp = Ui.lpMatch();
        slp.topMargin = Ui.dp(this, 7);
        subTv.setLayoutParams(slp);
        subTv.setMaxLines(3);
        subTv.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(subTv);

        if (acc.lastRunAt > 0) {
            TextView when = Ui.tv(this, "上次执行  " + Ui.dateTime(acc.lastRunAt), 11, Ui.FAINT, false);
            LinearLayout.LayoutParams wlp = Ui.lpMatch();
            wlp.topMargin = Ui.dp(this, 6);
            when.setLayoutParams(wlp);
            card.addView(when);
        }

        card.setOnClickListener(v -> showAccountDialog(acc));
        return card;
    }

    private void render() {
        boolean running = RunService.running;
        tvDate.setText(Ui.dateCn(System.currentTimeMillis()) + " · 签到与派遣");
        tvTheme.setText(themeLabel());

        binding = true;
        swSched.setChecked(store.scheduleEnabled());
        binding = false;
        int h = store.hour();
        int m = store.minute();
        tvSched.setText("每天 " + Ui.two(h) + ":" + Ui.two(m) + " 自动执行 · 点击修改时间");

        boolean needExact = store.scheduleEnabled() && !Scheduler.canExact(this);
        tvExactHint.setVisibility(needExact ? View.VISIBLE : View.GONE);
        if (needExact) tvExactHint.setText("未开启「闹钟和提醒」权限，定时可能延迟或失效，点击去开启 ›");

        boolean needPower = store.scheduleEnabled() && !isIgnoringBattery();
        tvPowerHint.setVisibility(needPower ? View.VISIBLE : View.GONE);
        if (needPower) tvPowerHint.setText("未加入「电池优化」白名单，后台可能被杀，点击去设置 ›");

        if (running) {
            btnRun.setText("正在执行…");
            btnRun.setAlpha(0.45f);
            btnRun.setEnabled(false);
            tvRunHint.setText(RunService.progress);
            return;
        }
        btnRun.setText("一键执行");
        btnRun.setAlpha(1f);
        btnRun.setEnabled(true);

        List<Store.Account> list = store.accounts();
        tvAccountsTitle.setText("账号 · " + list.size());

        long last = 0L;
        for (Store.Account a : list) last = Math.max(last, a.lastRunAt);
        if (last == 0L) {
            tvRunHint.setText("为全部账号签到并派出猫猫旅行");
        } else {
            String today = Scheduler.dateKey(System.currentTimeMillis());
            int ok = 0;
            for (Store.Account a : list) {
                if (today.equals(a.lastRunDate) && a.lastOk) ok++;
            }
            String when = today.equals(Scheduler.dateKey(last)) ? ("今天 " + Ui.hhmm(last)) : Ui.dateTime(last);
            tvRunHint.setText("上次 " + when + " · " + ok + "/" + list.size() + " 成功");
        }

        accountsBox.removeAllViews();
        if (list.isEmpty()) {
            LinearLayout empty = new LinearLayout(this);
            empty.setOrientation(LinearLayout.VERTICAL);
            empty.setGravity(Gravity.CENTER_HORIZONTAL);
            empty.setBackground(Ui.round(this, Ui.CARD, 18));
            empty.setPadding(Ui.dp(this, 22), Ui.dp(this, 24), Ui.dp(this, 22), Ui.dp(this, 24));
            TextView t1 = Ui.tv(this, "还没有账号", 15, Ui.TEXT, true);
            t1.setGravity(Gravity.CENTER);
            t1.setLayoutParams(Ui.lpMatch());
            empty.addView(t1);
            TextView t2 = Ui.tv(this, "点击右上角「+ 添加」，登录 WorkBuddy 账号\n支持多账号，定时任务会逐个执行", 13, Ui.SUB, false);
            t2.setGravity(Gravity.CENTER);
            t2.setLineSpacing(Ui.dp(this, 3), 1f);
            LinearLayout.LayoutParams t2lp = Ui.lpMatch();
            t2lp.topMargin = Ui.dp(this, 8);
            t2.setLayoutParams(t2lp);
            empty.addView(t2);
            accountsBox.addView(empty);
        } else {
            for (Store.Account a : list) accountsBox.addView(accountCard(a));
        }
    }

    // ---------- 交互 ----------

    private void startRun() {
        startRun("manual");
    }

    private void startRun(String source) {
        if (RunService.running) return;
        Intent i = new Intent(this, RunService.class)
                .setAction(RunService.ACTION_RUN)
                .putExtra(RunService.EXTRA_SOURCE, source);
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
            else startService(i);
        } catch (Exception e) {
            toast("启动失败：" + e.getMessage());
            return;
        }
        handler.post(poll);
        render();
    }

    /** 精确闹钟权限未授予时的启动引导：Android 14+ 默认拒绝，缺了它只能排 1 小时窗口的非精确闹钟。 */
    private void maybePromptExact() {
        if (exactPrompted || isFinishing()) return;
        exactPrompted = true;
        new AlertDialog.Builder(this, Ui.dialogTheme)
                .setTitle("定时可能不准时")
                .setMessage("系统未授予「闹钟和提醒」权限。\n\n没有该权限时，到点只能发出非精确闹钟：可能延迟最多 1 小时，省电或后台受限时甚至不会执行。\n\n请点击「去开启」，在系统页面把「闹钟和提醒」打开。")
                .setPositiveButton("去开启", (d, w) -> openExactSettings())
                .setNegativeButton("稍后", null)
                .show();
    }

    private void pickTime() {
        TimePickerDialog d = new TimePickerDialog(this, Ui.dialogTheme, (view, hourOfDay, minute) -> {
            store.setTime(hourOfDay, minute);
            Scheduler.reschedule(this);
            render();
        }, store.hour(), store.minute(), true);
        d.show();
    }

    private String themeLabel() {
        int mode = store.themeMode();
        if (mode == Ui.THEME_DARK) return "暗色";
        if (mode == Ui.THEME_LIGHT) return "浅色";
        return "自动";
    }

    /** 外观三态循环：自动 → 暗色 → 浅色 → 自动。 */
    private void cycleTheme() {
        int cur = store.themeMode();
        int next = cur == Ui.THEME_AUTO ? Ui.THEME_DARK : (cur == Ui.THEME_DARK ? Ui.THEME_LIGHT : Ui.THEME_AUTO);
        store.setThemeMode(next);
        Ui.apply(this);
        recreate();
        toast(next == Ui.THEME_DARK ? "已切换到暗色模式"
                : next == Ui.THEME_LIGHT ? "已切换到浅色模式" : "外观跟随系统");
    }

    private boolean isIgnoringBattery() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            return pm == null || pm.isIgnoringBatteryOptimizations(getPackageName());
        } catch (Exception e) {
            return true;
        }
    }

    /** 一键请求加入电池优化白名单（系统弹窗）；个别 ROM 不支持时退回电池优化列表。 */
    private void requestIgnoreBattery() {
        try {
            Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Exception ignored) {
            }
        }
    }

    private void openExactSettings() {
        if (Build.VERSION.SDK_INT >= 31 && !Scheduler.canExact(this)) {
            try {
                Intent i = new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + getPackageName()));
                startActivity(i);
                return;
            } catch (Exception ignored) {
            }
            // 个别 ROM 没有该页面或跳转失败：退回应用详情页，由用户手动进「权限 / 电池」开启
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
            } catch (Exception ignored) {
            }
        }
    }

    private void showAccountDialog(final Store.Account acc) {
        StringBuilder msg = new StringBuilder();
        msg.append("UID  ").append(acc.uid).append("\n");
        msg.append("最近执行  ").append(acc.lastRunAt > 0 ? Ui.dateTime(acc.lastRunAt) : "尚未执行").append("\n\n");
        msg.append(acc.lastRunAt > 0 ? acc.lastSummary : "尚未执行，点击首页「一键执行」立即签到并派遣。");
        new AlertDialog.Builder(this, Ui.dialogTheme)
                .setTitle(acc.displayName())
                .setMessage(msg.toString())
                .setNegativeButton("删除", (d, w) -> confirmDelete(acc))
                .setPositiveButton("重新登录", (d, w) -> {
                    Intent i = new Intent(this, LoginActivity.class);
                    i.putExtra("replace_id", acc.id);
                    startActivityForResult(i, REQ_RELOGIN);
                })
                .setNeutralButton("关闭", null)
                .show();
    }

    private void confirmDelete(final Store.Account acc) {
        new AlertDialog.Builder(this, Ui.dialogTheme)
                .setTitle("删除账号")
                .setMessage("确定删除「" + acc.displayName() + "」吗？本机保存的登录信息会一并清除。")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", (d, w) -> {
                    store.removeAccount(acc.id);
                    render();
                })
                .show();
    }

    private void showLogs() {
        List<String> logs = store.logs();
        StringBuilder sb = new StringBuilder();
        if (logs.isEmpty()) {
            sb.append("暂无运行记录");
        } else {
            for (int i = 0; i < logs.size(); i++) {
                if (i > 0) sb.append("\n");
                sb.append(logs.get(i));
            }
        }
        new AlertDialog.Builder(this, Ui.dialogTheme)
                .setTitle("运行记录")
                .setMessage(sb.toString())
                .setPositiveButton("关闭", null)
                .show();
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
