package com.wbcheckin.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * WorkBuddy 国内版（www.workbuddy.cn）网页 Cookie 通道接口封装。
 * 登录态通过内置 WebView 登录后抓取的 Cookie（session / session_2 / tgw_l7_route）维持。
 */
final class Api {
    static final String BASE = "https://www.workbuddy.cn";
    private static final String UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36";

    private Api() {
    }

    static class ApiException extends Exception {
        final int http;
        final int code;

        ApiException(int http, int code, String msg) {
            super(msg == null ? "" : msg);
            this.http = http;
            this.code = code;
        }

        boolean isAuth() {
            return http == 401 || http == 301 || http == 302 || http == 303 || http == 307 || http == 308
                    || code == 401 || "invalid_token".equalsIgnoreCase(getMessage());
        }
    }

    // ---------- 基础请求 ----------

    private static String readAll(InputStream in) {
        if (in == null) return "";
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return new String(bos.toByteArray(), "UTF-8");
        } catch (Exception e) {
            return "";
        } finally {
            try {
                in.close();
            } catch (Exception ignored) {
            }
        }
    }

    static JSONObject request(String method, String path, JSONObject body, String cookie) throws ApiException {
        HttpURLConnection conn = null;
        try {
            URL u = new URL(BASE + path);
            conn = (HttpURLConnection) u.openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(12000);
            conn.setReadTimeout(15000);
            conn.setUseCaches(false);
            conn.setRequestMethod(method);
            conn.setRequestProperty("Accept", "application/json, text/plain, */*");
            conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9");
            conn.setRequestProperty("User-Agent", UA);
            conn.setRequestProperty("Origin", BASE);
            conn.setRequestProperty("Referer", BASE + "/profile/growth-center");
            conn.setRequestProperty("x-client-platform", "web");
            if (cookie != null && !cookie.isEmpty()) conn.setRequestProperty("Cookie", cookie);
            if (body != null) {
                byte[] data = body.toString().getBytes("UTF-8");
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setFixedLengthStreamingMode(data.length);
                OutputStream os = conn.getOutputStream();
                os.write(data);
                os.flush();
                os.close();
            }

            int status = conn.getResponseCode();
            if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                throw new ApiException(status, 401, "登录已失效，请重新登录");
            }
            InputStream is = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
            String text = readAll(is);
            String trimmed = text == null ? "" : text.trim();

            JSONObject json = null;
            if (trimmed.startsWith("{")) {
                try {
                    json = new JSONObject(trimmed);
                } catch (Exception ignored) {
                }
            }
            int bcode = json != null ? json.optInt("code", -1) : -1;
            String msg = json != null ? msgOf(json) : "";
            if (json != null && msg.isEmpty()) msg = json.optString("error_description", "");
            if (json != null && msg.isEmpty()) msg = json.optString("error", "");
            if (json != null && msg.isEmpty()) msg = json.optString("message", "");

            if (status == 401) {
                throw new ApiException(401, bcode == -1 ? 401 : bcode, msg.isEmpty() ? "登录已失效，请重新登录" : msg);
            }
            if (json == null) {
                throw new ApiException(status, -1, status >= 400 ? ("服务异常 (HTTP " + status + ")") : "服务返回异常，请稍后重试");
            }
            if (status >= 400) {
                throw new ApiException(status, bcode, msg.isEmpty() ? ("HTTP " + status) : msg);
            }
            return json;
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            String m = e.getMessage();
            throw new ApiException(0, -1, "网络错误：" + (m == null ? e.getClass().getSimpleName() : m));
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    static String msgOf(JSONObject j) {
        if (j == null) return "";
        String m = j.optString("msg", "");
        if (m.isEmpty()) m = j.optString("message", "");
        if (m.isEmpty()) {
            JSONObject d = j.optJSONObject("data");
            if (d != null) {
                m = d.optString("msg", "");
                if (m.isEmpty()) m = d.optString("message", "");
            }
        }
        return m == null ? "" : m;
    }

    static JSONObject data(JSONObject root) {
        if (root == null) return new JSONObject();
        JSONObject d = root.optJSONObject("data");
        return d != null ? d : root;
    }

    private static void ensureOk(JSONObject r) throws ApiException {
        int code = r.optInt("code", 0);
        if (code != 0) throw new ApiException(200, code, msgOf(r));
    }

    // ---------- 登录态校验 ----------

    /** 返回 [uid, nickname]；Cookie 无效时抛出 isAuth 异常。 */
    static String[] validateCookie(String cookie) throws ApiException {
        JSONObject r = request("GET", "/console/accounts", null, cookie);
        ensureOk(r);
        JSONObject d = data(r);
        JSONArray arr = d.optJSONArray("accounts");
        if (arr == null || arr.length() == 0) return null;
        JSONObject pick = null;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject a = arr.optJSONObject(i);
            if (a == null) continue;
            if (a.optBoolean("lastLogin", false)) {
                pick = a;
                break;
            }
            if (pick == null) pick = a;
        }
        if (pick == null) return null;
        String uid = pick.optString("uid", "");
        if (uid.isEmpty()) return null;
        String nick = pick.optString("nickname", "");
        if (nick.isEmpty()) nick = pick.optString("name", "");
        return new String[]{uid, nick};
    }

    // ---------- 每日签到 ----------

    static JSONObject checkinStatus(String cookie) throws ApiException {
        try {
            JSONObject r = request("POST", "/v2/billing/meter/checkin-activity-status", new JSONObject(), cookie);
            ensureOk(r);
            return data(r);
        } catch (ApiException e) {
            if (e.http == 404) {
                JSONObject r = request("POST", "/billing/meter/checkin-activity-status", new JSONObject(), cookie);
                ensureOk(r);
                return data(r);
            }
            throw e;
        }
    }

    /** 返回原始响应（code=0 成功，10001 等业务码由调用方判断）。 */
    static JSONObject dailyCheckinRaw(String cookie) throws ApiException {
        try {
            return request("POST", "/v2/billing/meter/daily-checkin", new JSONObject(), cookie);
        } catch (ApiException e) {
            if (e.http == 404) {
                return request("POST", "/billing/meter/daily-checkin", new JSONObject(), cookie);
            }
            throw e;
        }
    }

    // ---------- 猫猫旅行（Buddy 成长计划） ----------

    static JSONObject buddyInfo(String cookie) throws ApiException {
        JSONObject r = request("GET", "/activity/growth/buddy/info", null, cookie);
        ensureOk(r);
        return data(r);
    }

    static JSONObject agreement(String cookie) throws ApiException {
        JSONObject b = new JSONObject();
        try {
            b.put("agree", true);
        } catch (Exception ignored) {
        }
        JSONObject r = request("POST", "/activity/growth/buddy/agreement", b, cookie);
        ensureOk(r);
        return data(r);
    }

    static JSONObject buddyFirst(String cookie) throws ApiException {
        JSONObject r = request("POST", "/activity/growth/buddy/first", new JSONObject(), cookie);
        ensureOk(r);
        return data(r);
    }

    static JSONObject travelStatus(String cookie) throws ApiException {
        JSONObject r = request("GET", "/activity/growth/buddy/travel/status", null, cookie);
        ensureOk(r);
        return data(r);
    }

    static JSONObject travelDepart(String cookie, int locationId, String buddyId) throws ApiException {
        JSONObject b = new JSONObject();
        try {
            b.put("location_id", locationId);
            if (buddyId != null && !buddyId.isEmpty()) b.put("buddy_id", buddyId);
        } catch (Exception ignored) {
        }
        JSONObject r = request("POST", "/activity/growth/buddy/travel/depart", b, cookie);
        ensureOk(r);
        return data(r);
    }

    static JSONObject travelClaim(String cookie, long recordId) throws ApiException {
        JSONObject b = new JSONObject();
        try {
            b.put("record_id", recordId);
        } catch (Exception ignored) {
        }
        JSONObject r = request("POST", "/activity/growth/buddy/travel/claim", b, cookie);
        ensureOk(r);
        return data(r);
    }
}
