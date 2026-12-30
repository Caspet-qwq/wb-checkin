package com.wbcheckin.app;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.View;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 极简风格的 UI 常量与小工具。配色支持明暗两套，由 apply() 按主题动态计算。 */
final class Ui {
    static final int THEME_AUTO = 0;
    static final int THEME_LIGHT = 1;
    static final int THEME_DARK = 2;

    // 当前配色（非 final：apply() 会在明暗主题之间重算）
    static boolean dark = false;
    static int dialogTheme = R.style.AppDialog;
    static int BG = 0xFFFFFFFF;
    static int CARD = 0xFFF5F5F2;
    static int TEXT = 0xFF111111;
    static int SUB = 0xFF8C8C88;
    static int FAINT = 0xFFB3B3AE;
    static int OK = 0xFF1E8E5A;
    static int ERR = 0xFFC94B3C;
    static int WARN = 0xFFC1832B;
    /** 主按钮（一键执行）的底色与文字色：亮色为黑底白字，暗色为白底黑字。 */
    static int ACCENT = 0xFF111111;
    static int ACCENT_TEXT = 0xFFFFFFFF;
    /** 分割线颜色。 */
    static int LINE = 0xFFEFEFEC;

    private Ui() {
    }

    static boolean systemDark(Context c) {
        int mode = c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
    }

    /** mode: THEME_AUTO 跟随系统 / THEME_LIGHT 浅色 / THEME_DARK 深色。 */
    static boolean resolveDark(Context c, int mode) {
        if (mode == THEME_DARK) return true;
        if (mode == THEME_LIGHT) return false;
        return systemDark(c);
    }

    /** 依据已保存的主题设置刷新全局配色，并同步状态栏 / 导航栏。需在构建界面之前调用。 */
    static void apply(Activity a) {
        boolean d = resolveDark(a, new Store(a).themeMode());
        dark = d;
        if (d) {
            BG = 0xFF0E0E10;
            CARD = 0xFF1B1B1E;
            TEXT = 0xFFF2F2F3;
            SUB = 0xFFA0A0A6;
            FAINT = 0xFF6F6F76;
            OK = 0xFF57C98D;
            ERR = 0xFFF07A6C;
            WARN = 0xFFE3AE62;
            ACCENT = 0xFFF2F2F3;
            ACCENT_TEXT = 0xFF111113;
            LINE = 0xFF2A2A2E;
            dialogTheme = R.style.AppDialogDark;
        } else {
            BG = 0xFFFFFFFF;
            CARD = 0xFFF5F5F2;
            TEXT = 0xFF111111;
            SUB = 0xFF8C8C88;
            FAINT = 0xFFB3B3AE;
            OK = 0xFF1E8E5A;
            ERR = 0xFFC94B3C;
            WARN = 0xFFC1832B;
            ACCENT = 0xFF111111;
            ACCENT_TEXT = 0xFFFFFFFF;
            LINE = 0xFFEFEFEC;
            dialogTheme = R.style.AppDialog;
        }
        applyBars(a, d);
    }

    /** 状态栏与导航栏使用页面底色，暗色下用浅色图标、亮色下用深色图标。 */
    static void applyBars(Activity a, boolean d) {
        Window w = a.getWindow();
        if (w == null) return;
        w.setStatusBarColor(BG);
        w.setNavigationBarColor(BG);
        View dv = w.getDecorView();
        int flags = dv.getSystemUiVisibility();
        flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        if (!d) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        dv.setSystemUiVisibility(flags);
    }

    /** 给 Switch 的滑块与轨道上色，使其在暗色卡片上依然清晰。 */
    static void styleSwitch(Switch sw) {
        int[][] states = new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}};
        int[] thumb = new int[]{dark ? 0xFFF2F2F3 : 0xFF111111, dark ? 0xFF74747A : 0xFFB3B3AE};
        int[] track = new int[]{dark ? 0xFF3F3F45 : 0xFFD5D5D0, dark ? 0xFF26262A : 0xFFE8E8E4};
        sw.setThumbTintList(new ColorStateList(states, thumb));
        sw.setTrackTintList(new ColorStateList(states, track));
    }

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable round(Context c, int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    static TextView tv(Context c, String text, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    static LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    static LinearLayout.LayoutParams lpMatch() {
        return new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    static LinearLayout.LayoutParams lpMatch(int h) {
        return new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, h);
    }

    static View space(Context c, int h) {
        View v = new View(c);
        v.setLayoutParams(lp(1, dp(c, h)));
        return v;
    }

    static String hhmm(long ms) {
        return new SimpleDateFormat("HH:mm", Locale.CHINA).format(new Date(ms));
    }

    static String dateCn(long ms) {
        return new SimpleDateFormat("M月d日 EEE", Locale.CHINA).format(new Date(ms));
    }

    static String dateTime(long ms) {
        return new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(new Date(ms));
    }

    static String two(int n) {
        return n < 10 ? "0" + n : String.valueOf(n);
    }
}
