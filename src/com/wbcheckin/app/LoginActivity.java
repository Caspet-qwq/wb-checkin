package com.wbcheckin.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.ConsoleMessage;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 内置网页登录：打开 workbuddy.cn 登录页，用户完成登录后自动抓取 Cookie 并校验保存。
 *
 * 两条登录路径：
 * 1) 手机网页模式：微信登录会通过 weixin:// 拉起微信小程序授权（拦截后交给系统打开微信，
 *    授权完成返回本应用，页面仍停留在登录页并轮询结果，随后自动写入登录态）。
 * 2) 扫码模式：以桌面 UA 加载同款登录页显示微信二维码。手机对二维码截图 → 微信「扫一扫」→
 *    右上角「相册」选截图 → 确认登录，页面轮询到结果后自动完成登录。
 * 另外保留「粘贴 Cookie」作为兜底。
 */
public class LoginActivity extends Activity {
    private static final String TAG = "WBLogin";
    private static final String LOGIN_URL =
            "https://www.workbuddy.cn/login?platform=website&state=2&redirect_uri=https%3A%2F%2Fwww.workbuddy.cn%2F&product=workbuddy";
    /** 干净的移动端 Chrome UA：去掉 WebView 的 "; wv)" 与 "Version/4.0" 标记，避免被风控/验证码当作异常环境。 */
    private static final String MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36";
    private static final String DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
    private static final String WECHAT_PKG = "com.tencent.mm";

    private WebView web;
    private Store store;
    private String replaceId;
    private final AtomicBoolean busy = new AtomicBoolean(false);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int retries = 0;
    private boolean scanMode = false;
    private boolean recovering = false;
    private int recoverCount = 0;
    private volatile boolean done = false;
    private String lastSeenCookie = "";
    private TextView scanTip;
    private TextView modeBtn;

    /** 轮询 Cookie 变化：有些登录流程只在 SPA 内写入 Cookie 而不发生整页跳转。 */
    private final Runnable watcher = new Runnable() {
        @Override
        public void run() {
            if (done || isFinishing()) return;
            tryCapture(false, false);
            handler.postDelayed(this, 2000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new Store(this);
        Ui.apply(this);
        replaceId = getIntent() != null ? getIntent().getStringExtra("replace_id") : null;
        try {
            CookieManager cm = CookieManager.getInstance();
            cm.setAcceptCookie(true);
            cm.removeAllCookies(null);
            cm.flush();
        } catch (Exception ignored) {
        }
        buildUi();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);

        // 顶栏
        FrameLayout bar = new FrameLayout(this);
        bar.setBackgroundColor(Ui.BG);
        bar.setLayoutParams(Ui.lpMatch(Ui.dp(this, 54)));

        TextView cancel = Ui.tv(this, "取消", 15, Ui.TEXT, false);
        cancel.setPadding(Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10));
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.START | Gravity.CENTER_VERTICAL);
        clp.leftMargin = Ui.dp(this, 18);
        cancel.setOnClickListener(v -> finish());
        bar.addView(cancel, clp);

        TextView title = Ui.tv(this, "登录 WorkBuddy", 16, Ui.TEXT, true);
        bar.addView(title, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        modeBtn = Ui.tv(this, "扫码登录", 15, Ui.TEXT, true);
        modeBtn.setPadding(Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10));
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END | Gravity.CENTER_VERTICAL);
        dlp.rightMargin = Ui.dp(this, 18);
        modeBtn.setOnClickListener(v -> toggleMode());
        bar.addView(modeBtn, dlp);
        root.addView(bar);

        View line = new View(this);
        line.setBackgroundColor(Ui.LINE);
        root.addView(line, Ui.lpMatch(1));

        // 扫码模式提示条（仅扫码模式显示）
        scanTip = Ui.tv(this, "对二维码截图 → 打开微信「扫一扫」→ 右上角「相册」选截图 → 确认后自动完成", 12, Ui.SUB, false);
        scanTip.setGravity(Gravity.CENTER);
        scanTip.setBackgroundColor(Ui.CARD);
        scanTip.setLineSpacing(0, 1.25f);
        scanTip.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 10));
        scanTip.setVisibility(View.GONE);
        root.addView(scanTip, Ui.lpMatch());

        // WebView
        web = new WebView(this);
        web.setBackgroundColor(Ui.BG);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setSupportMultipleWindows(false);
        s.setUserAgentString(MOBILE_UA);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        try {
            s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        } catch (Exception ignored) {
        }
        try {
            CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        } catch (Exception ignored) {
        }
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage cm) {
                if (cm != null) Log.d(TAG, "console " + cm.message());
                return true;
            }
        });
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String url = request == null || request.getUrl() == null ? "" : request.getUrl().toString();
                return handleNavigation(url, true);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (url == null) return;
                if (scanMode && url.startsWith("https://www.workbuddy.cn") && url.contains("/login")) {
                    fitDesktop(view);
                }
                if (url.startsWith("https://www.workbuddy.cn")) {
                    recoverCount = 0;
                    if (!url.contains("/login")) {
                        retries = 0;
                        handler.postDelayed(() -> tryCapture(false, true), 600);
                    }
                }
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request == null || !request.isForMainFrame()) return;
                String url = request.getUrl() == null ? "" : request.getUrl().toString();
                Log.d(TAG, "onReceivedError " + url + " " + (error == null ? "" : error.getDescription()));
                if (!isHttp(url)) {
                    // 兜底：极少数情况下自定义 scheme 没走到 shouldOverrideUrlLoading
                    openAppScheme(url);
                    return;
                }
                scheduleRecover();
            }
        });
        root.addView(web, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        View line2 = new View(this);
        line2.setBackgroundColor(Ui.LINE);
        root.addView(line2, Ui.lpMatch(1));

        LinearLayout foot = new LinearLayout(this);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        TextView refresh = Ui.tv(this, "刷新页面", 13, Ui.SUB, false);
        refresh.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));
        refresh.setOnClickListener(v -> {
            recovering = false;
            recoverCount = 0;
            retries = 0;
            web.stopLoading();
            web.loadUrl(LOGIN_URL);
        });
        TextView dot = Ui.tv(this, "·", 13, Ui.FAINT, false);
        TextView paste = Ui.tv(this, "粘贴 Cookie 添加", 13, Ui.SUB, false);
        paste.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));
        paste.setOnClickListener(v -> showPasteDialog());
        foot.addView(refresh);
        foot.addView(dot);
        foot.addView(paste);
        root.addView(foot, Ui.lpMatch());

        setContentView(root);
        web.loadUrl(LOGIN_URL);
    }

    private static boolean isHttp(String url) {
        if (url == null) return false;
        String l = url.toLowerCase(Locale.ROOT);
        return l.startsWith("http://") || l.startsWith("https://");
    }

    /**
     * 统一处理页面内的跳转目标。
     * @param allowExternalWxaurl 是否允许把微信 URL Link 交给系统打开
     * @return true 表示已接管，WebView 不加载该地址
     */
    private boolean handleNavigation(String url, boolean allowExternalWxaurl) {
        if (url == null || url.isEmpty()) return false;
        if (isHttp(url)) {
            Uri uri = Uri.parse(url);
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            boolean wxaurl = host.equals("wxaurl.cn") || host.endsWith(".wxaurl.cn")
                    || host.equals("wxaurl.com") || host.endsWith(".wxaurl.com");
            if (wxaurl) {
                // 微信 URL Link（打开微信小程序授权登录）：必须在外部打开，让本 WebView 留在登录页继续轮询结果
                if (allowExternalWxaurl && openExternal(uri, "正在打开微信，在小程序里确认授权后返回本应用即可")) {
                    return true;
                }
                return false;
            }
            return false;
        }
        openAppScheme(url);
        return true;
    }

    /** 拉起外部 App（weixin:// / mqqapi:// / wxwork:// 等）。 */
    private void openAppScheme(String url) {
        if (url == null || url.isEmpty()) return;
        Log.d(TAG, "openAppScheme " + url);
        boolean wechat = url.toLowerCase(Locale.ROOT).startsWith("weixin://");
        try {
            Intent in = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
            in.addCategory(Intent.CATEGORY_BROWSABLE);
            in.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(in);
            if (wechat) toast("正在打开微信，在小程序里确认授权后返回即可自动登录");
        } catch (Exception e) {
            Log.d(TAG, "openAppScheme failed " + e);
            if (wechat) {
                showNoWechatDialog();
            } else {
                toast("未找到可打开该链接的应用");
            }
        }
    }

    private boolean openExternal(Uri uri, String msg) {
        try {
            Intent in = new Intent(Intent.ACTION_VIEW, uri);
            in.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(in);
            if (msg != null) toast(msg);
            return true;
        } catch (Exception e) {
            Log.d(TAG, "openExternal failed " + e);
            return false;
        }
    }

    private void showNoWechatDialog() {
        if (done || isFinishing()) return;
        new AlertDialog.Builder(this, Ui.dialogTheme)
                .setTitle("未能打开微信")
                .setMessage("本机似乎没有安装微信，无法完成微信授权登录。\n\n可以改用手机号登录，或点右上角「扫码登录」，对二维码截图后用另一台设备的微信扫码。")
                .setNegativeButton("知道了", null)
                .setPositiveButton("扫码登录", (d, w) -> {
                    if (!scanMode) toggleMode();
                })
                .show();
    }

    /** 扫码模式：把桌面布局塞进手机屏幕，便于二维码完整显示。 */
    private void fitDesktop(WebView view) {
        String js = "(function(){try{"
                + "var m=document.querySelector('meta[name=viewport]');"
                + "if(!m){m=document.createElement('meta');m.setAttribute('name','viewport');document.head.appendChild(m);}"
                + "m.setAttribute('content','width=540, user-scalable=yes');"
                + "}catch(e){}})()";
        view.evaluateJavascript(js, null);
    }

    private void toggleMode() {
        scanMode = !scanMode;
        WebSettings s = web.getSettings();
        s.setUserAgentString(scanMode ? DESKTOP_UA : MOBILE_UA);
        modeBtn.setText(scanMode ? "手机登录" : "扫码登录");
        scanTip.setVisibility(scanMode ? View.VISIBLE : View.GONE);
        retries = 0;
        recovering = false;
        recoverCount = 0;
        lastSeenCookie = "";
        web.stopLoading();
        web.loadUrl(LOGIN_URL);
        toast(scanMode ? "已切换到二维码登录" : "手机登录：获取验证码前需先拖动滑块完成安全验证");
    }

    private void scheduleRecover() {
        if (recovering || done || isFinishing()) return;
        if (recoverCount >= 3) return;
        recovering = true;
        recoverCount++;
        toast("页面加载失败，正在重试…");
        handler.postDelayed(() -> {
            recovering = false;
            if (!done && !isFinishing() && web != null) web.loadUrl(LOGIN_URL);
        }, 1500);
    }

    private String readCookie() {
        try {
            return CookieManager.getInstance().getCookie("https://www.workbuddy.cn");
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean hasLoginCookie(String cookie) {
        if (cookie == null) return false;
        return cookie.contains("session=") || cookie.contains("session_2=");
    }

    /** 从 WebView Cookie 中抓取登录态并校验保存。 */
    private void tryCapture(final boolean manual, final boolean force) {
        if (done || isFinishing()) return;
        final String cookie = readCookie();
        if (!hasLoginCookie(cookie)) {
            if (manual) toast("还没有检测到登录状态，请先完成登录");
            return;
        }
        boolean changed = !cookie.equals(lastSeenCookie);
        if (!manual && !force && !changed) return;
        if (!busy.compareAndSet(false, true)) return;
        if (changed) retries = 0;
        lastSeenCookie = cookie;
        final String clean = cleanCookie(cookie);
        new Thread(() -> {
            try {
                final String[] info = Api.validateCookie(clean);
                runOnUiThread(() -> {
                    if (info == null) {
                        onCaptureFailed(manual);
                    } else {
                        saveAndFinish(clean, info[0], info.length > 1 ? info[1] : "");
                    }
                });
            } catch (final Api.ApiException e) {
                runOnUiThread(() -> {
                    busy.set(false);
                    if (manual) {
                        toast(e.isAuth() ? "尚未登录成功，请先完成登录" : ("校验失败：" + e.getMessage()));
                    } else if (e.isAuth()) {
                        onCaptureFailed(false);
                    } else {
                        retryLater();
                    }
                });
            } catch (final Exception e) {
                runOnUiThread(() -> {
                    busy.set(false);
                    if (manual) toast("校验失败：" + e.getMessage());
                    else retryLater();
                });
            }
        }, "wb-capture").start();
    }

    /** 在 UI 线程调用。 */
    private void onCaptureFailed(boolean manual) {
        busy.set(false);
        if (manual) {
            toast("尚未登录成功，请先完成登录");
            return;
        }
        retryLater();
    }

    private void retryLater() {
        if (done || isFinishing()) return;
        // 页面刚跳转时 Cookie 可能还未落盘：自动重试
        if (retries < 3) {
            retries++;
            handler.postDelayed(() -> tryCapture(false, true), 1500);
        }
    }

    private void saveAndFinish(String cookie, String uid, String nick) {
        done = true;
        handler.removeCallbacksAndMessages(null);
        Store.Account acc = new Store.Account();
        acc.uid = uid;
        acc.nick = nick == null ? "" : nick;
        acc.cookie = cookie;
        if (replaceId != null && !replaceId.isEmpty()) {
            Store.Account old = store.findById(replaceId);
            if (old != null) acc.id = old.id;
        }
        store.upsertAccount(acc);
        try {
            CookieManager cm = CookieManager.getInstance();
            cm.removeAllCookies(null);
            cm.flush();
        } catch (Exception ignored) {
        }
        toast("已保存：" + acc.displayName());
        setResult(RESULT_OK);
        finish();
    }

    private void showPasteDialog() {
        final EditText et = new EditText(this);
        et.setHint("session=...; session_2=...; tgw_l7_route=...");
        et.setTextSize(13);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        et.setTextColor(Ui.TEXT);
        et.setHintTextColor(Ui.FAINT);
        et.setMinLines(4);
        et.setGravity(Gravity.TOP | Gravity.START);
        FrameLayout wrap = new FrameLayout(this);
        int ph = Ui.dp(this, 20);
        wrap.setPadding(ph, Ui.dp(this, 8), ph, 0);
        wrap.addView(et, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(this, Ui.dialogTheme)
                .setTitle("粘贴 Cookie")
                .setMessage("从已登录 workbuddy.cn 的浏览器开发者工具（Network → 任意请求 → Request Headers）复制 cookie 这一行的内容。")
                .setView(wrap)
                .setNegativeButton("取消", null)
                .setPositiveButton("验证并添加", (d, w) -> {
                    final String c = cleanCookie(et.getText().toString());
                    if (c.isEmpty()) {
                        toast("Cookie 不能为空");
                        return;
                    }
                    if (!busy.compareAndSet(false, true)) return;
                    new Thread(() -> {
                        try {
                            final String[] info = Api.validateCookie(c);
                            runOnUiThread(() -> {
                                if (info == null) {
                                    busy.set(false);
                                    toast("Cookie 无效或未登录");
                                } else {
                                    saveAndFinish(c, info[0], info.length > 1 ? info[1] : "");
                                }
                            });
                        } catch (final Api.ApiException e) {
                            runOnUiThread(() -> {
                                busy.set(false);
                                toast(e.isAuth() ? "Cookie 已失效，请重新复制" : ("校验失败：" + e.getMessage()));
                            });
                        } catch (final Exception e) {
                            runOnUiThread(() -> {
                                busy.set(false);
                                toast("校验失败：" + e.getMessage());
                            });
                        }
                    }, "wb-paste").start();
                })
                .show();
    }

    static String cleanCookie(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.regionMatches(true, 0, "cookie:", 0, 7)) s = s.substring(7).trim();
        s = s.replace("\r", " ").replace("\n", " ");
        while (s.contains("  ")) s = s.replace("  ", " ");
        return s;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.removeCallbacks(watcher);
        handler.postDelayed(watcher, 1500);
        // 从微信授权返回时立即校验一次
        if (!done) handler.postDelayed(() -> tryCapture(false, true), 500);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(watcher);
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) {
            web.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        done = true;
        handler.removeCallbacksAndMessages(null);
        if (web != null) {
            try {
                web.stopLoading();
                web.destroy();
            } catch (Exception ignored) {
            }
        }
        super.onDestroy();
    }
}
