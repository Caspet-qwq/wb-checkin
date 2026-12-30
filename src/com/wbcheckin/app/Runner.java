package com.wbcheckin.app;

import org.json.JSONObject;

/** 单个账号的一次完整执行：每日签到 + 猫猫旅行（领养 / 领奖 / 派遣）。服务端状态驱动，天然幂等。 */
final class Runner {
    /** 默认派遣地点（古镇客栈），失败时回退到 1。 */
    private static final int TRAVEL_LOCATION = 4;

    static final class Outcome {
        boolean ok;
        boolean authExpired;
        String summary = "";
    }

    private Runner() {
    }

    private static Outcome authOutcome() {
        Outcome o = new Outcome();
        o.ok = false;
        o.authExpired = true;
        o.summary = "登录已失效，请重新登录";
        return o;
    }

    static Outcome runAccount(Store.Account acc) {
        Outcome out = new Outcome();
        StringBuilder sb = new StringBuilder();
        boolean ok = true;

        // ---------- 1) 每日签到 ----------
        try {
            JSONObject st = Api.checkinStatus(acc.cookie);
            boolean done = st.optBoolean("today_checked_in", false);
            int streak = st.optInt("streak_days", 0);
            if (done) {
                sb.append("已签到");
                if (streak > 0) sb.append("·连签").append(streak).append("天");
            } else {
                try {
                    JSONObject r = Api.dailyCheckinRaw(acc.cookie);
                    int code = r.optInt("code", 0);
                    String msg = Api.msgOf(r);
                    if (code == 0) {
                        JSONObject d = Api.data(r);
                        int credit = d.optInt("credit", r.optInt("credit", 0));
                        sb.append(credit > 0 ? ("签到 +" + credit) : "签到成功");
                    } else if (code == 10001 || msg.contains("已签到") || msg.contains("已领取")) {
                        sb.append("已签到");
                    } else {
                        ok = false;
                        sb.append("签到失败：").append(msg.isEmpty() ? ("code " + code) : msg);
                    }
                } catch (Api.ApiException e) {
                    if (e.isAuth()) return authOutcome();
                    String m = e.getMessage() == null ? "" : e.getMessage();
                    if (e.code == 10001 || m.contains("已签到") || m.contains("已领取")) {
                        sb.append("已签到");
                    } else {
                        ok = false;
                        sb.append("签到失败：").append(m.isEmpty() ? "未知错误" : m);
                    }
                }
            }
        } catch (Api.ApiException e) {
            if (e.isAuth()) return authOutcome();
            ok = false;
            sb.append("签到失败：").append(e.getMessage());
        }

        sb.append(" ｜ ");

        // ---------- 2) 猫猫旅行 ----------
        try {
            JSONObject info = Api.buddyInfo(acc.cookie);
            JSONObject buddy = info.optJSONObject("buddy");
            if (buddy == null || buddy.length() == 0) {
                // 还没领养：同意协议 → 领养
                try {
                    Api.agreement(acc.cookie);
                } catch (Api.ApiException e) {
                    if (e.isAuth()) return authOutcome();
                }
                try {
                    JSONObject d = Api.buddyFirst(acc.cookie);
                    JSONObject inner = d.optJSONObject("data");
                    if (inner == null) inner = d;
                    int credit = inner.optInt("credit", 0);
                    sb.append(credit > 0 ? ("已领养 +" + credit) : "已领养");
                } catch (Api.ApiException e) {
                    if (e.isAuth()) return authOutcome();
                    String m = e.getMessage() == null ? "" : e.getMessage();
                    if (m.contains("first_buddy task not completed")) {
                        sb.append("未领养(需先完成对话)");
                    } else {
                        ok = false;
                        sb.append("领养失败：").append(m.isEmpty() ? "未知错误" : m);
                    }
                }
            } else {
                String buddyId = firstNonEmpty(
                        buddy.optString("instance_id", ""),
                        buddy.optString("buddy_id", ""),
                        info.optString("instance_id", ""));
                int tr = travelFlow(acc.cookie, buddyId, sb);
                if (tr == 2) return authOutcome();
                if (tr == 1) ok = false;
            }
        } catch (Api.ApiException e) {
            if (e.isAuth()) return authOutcome();
            ok = false;
            sb.append("旅行失败：").append(e.getMessage());
        }

        out.ok = ok;
        out.summary = sb.toString();
        return out;
    }

    /**
     * 状态机：arrived → 领奖；idle 且未达每日上限 → 派遣；traveling → 等待。
     * 返回 0 正常 / 1 失败 / 2 登录失效。
     */
    private static int travelFlow(String cookie, String buddyId, StringBuilder out) {
        StringBuilder tb = new StringBuilder();
        try {
            for (int step = 0; step < 3; step++) {
                JSONObject st = Api.travelStatus(cookie);
                String state = st.optString("state", "");
                if ("arrived".equals(state)) {
                    long rid = st.optLong("record_id", 0L);
                    if (rid <= 0) {
                        part(tb, "已到达(缺记录号)");
                        return 1;
                    }
                    try {
                        JSONObject d = Api.travelClaim(cookie, rid);
                        int c = d.optInt("reward_credit", st.optInt("reward_credit", 0));
                        part(tb, c > 0 ? ("领奖 +" + c) : "已领奖");
                    } catch (Api.ApiException e) {
                        if (e.isAuth()) return 2;
                        part(tb, "领奖失败：" + e.getMessage());
                        return 1;
                    }
                    continue; // 领完再看一次状态，顺便把今天的行程派出去
                }
                if ("idle".equals(state)) {
                    if (st.optBoolean("daily_limit_reached", false)) {
                        part(tb, "今日旅行已上限");
                        return 0;
                    }
                    try {
                        Api.travelDepart(cookie, TRAVEL_LOCATION, buddyId);
                        part(tb, "已派遣旅行");
                        return 0;
                    } catch (Api.ApiException e) {
                        if (e.isAuth()) return 2;
                        if (e.http == 400) {
                            try {
                                Api.travelDepart(cookie, 1, buddyId);
                                part(tb, "已派遣旅行");
                                return 0;
                            } catch (Api.ApiException e2) {
                                if (e2.isAuth()) return 2;
                                part(tb, "派遣失败：" + e2.getMessage());
                                return 1;
                            }
                        }
                        part(tb, "派遣失败：" + e.getMessage());
                        return 1;
                    }
                }
                if ("traveling".equals(state)) {
                    part(tb, "旅行中");
                    return 0;
                }
                part(tb, "旅行状态：" + (state.isEmpty() ? "未知" : state));
                return 0;
            }
            return 0;
        } catch (Api.ApiException e) {
            if (e.isAuth()) return 2;
            part(tb, "旅行失败：" + e.getMessage());
            return 1;
        } finally {
            out.append(tb);
        }
    }

    private static void part(StringBuilder tb, String s) {
        if (tb.length() > 0) tb.append(" · ");
        tb.append(s);
    }

    private static String firstNonEmpty(String... vals) {
        for (String v : vals) if (v != null && !v.trim().isEmpty()) return v.trim();
        return "";
    }
}
