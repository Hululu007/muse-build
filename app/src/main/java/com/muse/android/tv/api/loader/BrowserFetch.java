package com.muse.android.tv.api.loader;

import android.annotation.SuppressLint;
import android.content.DialogInterface;
import android.net.Uri;
import android.os.Looper;
import android.text.TextUtils;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import com.github.catvod.crawler.SpiderDebug;
import com.muse.android.tv.App;
import com.muse.android.tv.ui.dialog.WebDialog;
import com.muse.android.tv.utils.Notify;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * 2026-11-30 批 4-2 / 4-3（借鉴 Hentai-Park「同源取数」思路，代码自写）：py 浏览器同源取数。
 *
 * 用途：py 源被 Cloudflare 等托管挑战挡住时，借一个隐藏 WebView 打开站首页、让真浏览器自己过盾，
 * 再在这个页面里用 fetch(url, {credentials:'include'}) 同源取文本——cf_clearance 与 UA/TLS 指纹天然一致。
 * py 调用：self.browserFetch(url, headers=None, page=None, timeout=12, method='GET', data=None, dom=False)
 *         （base/spider.py；返回 dict：state/status/url/text）。
 *
 * 规矩：
 *  - 只在 py 显式调用时才动；不调用就什么都不发生（不改任何现有路）。
 *  - WebView 全在主线程建、用、销毁；调用方线程只等结果。主线程上调用直接返回 error（防死锁）。
 *  - 按站点 origin 建页，最多 MAX_PAGES 页；同时在跑的取数最多 MAX_CALLS 个，抢不到位返回 busy。
 *  - 单次 ≤ 12 秒，到点返回 state=timeout / challenge，text 为空，py 走原路。
 *  - 空闲 IDLE_MS 回收页面（可见手点框显示期间不回收）。
 *  - 封禁页（ShieldDetect.BLOCKED）不重试：立即返回 blocked，并提示一次「当前网络被站点拒绝，请换节点」。
 *  - 4-3：挑战页持续 ≥ HAND_AFTER_MS 没自己过，就把这个页面放进可见浏览器框，让用户本人手点；
 *    检测到过盾自动关框，下一次 py 调用即成功。绝不由程序代点验证框。用户自己关框后该站 10 分钟内不再弹。
 */
public final class BrowserFetch {

    private static final String TAG = "BrowserFetch";
    private static final int MAX_PAGES = 3;
    private static final int MAX_CALLS = 3;
    private static final long CALL_MAX_MS = 12000;
    private static final long IDLE_MS = 30000;
    private static final long HAND_AFTER_MS = 35000;
    private static final long DISMISS_COOLDOWN_MS = 10 * 60 * 1000L;
    private static final long POLL_MS = 1000;
    private static final int TEXT_LIMIT = 8 * 1024 * 1024;

    public static final String OK = "ok";
    public static final String CHALLENGE = "challenge";
    public static final String BLOCKED = "blocked";
    public static final String TIMEOUT = "timeout";
    public static final String BUSY = "busy";
    public static final String ERROR = "error";

    private static final Semaphore SLOTS = new Semaphore(MAX_CALLS);
    /** 以下两张表只在主线程读写。 */
    private static final Map<String, Page> PAGES = new LinkedHashMap<>();
    private static final Map<String, Long> DISMISSED = new HashMap<>();
    /** JS 回调在 JavaBridge 线程，按 token 找结果。 */
    private static final Map<String, Call> CALLS = new ConcurrentHashMap<>();

    private BrowserFetch() {
    }

    /**
     * py 桥入口（Chaquopy 直接调用；proguard 已 keep）。
     * @param url     要取的地址（与页面同源最稳；跨源受 CORS 限制）
     * @param options JSON：{"headers":{...},"page":"站首页","timeout":12,"method":"GET","body":"...","dom":false}
     * @return JSON：{"state":"ok|challenge|blocked|timeout|busy|error","status":200,"url":"最终地址","text":"..."}
     */
    public static String fetch(String url, String options) {
        Call call = new Call();
        call.url = url == null ? "" : url.trim();
        if (Looper.myLooper() == Looper.getMainLooper()) return call.finish(ERROR, 0, "", "", "main thread").toJson();
        JSONObject opt = parse(options);
        long timeout = Math.min(CALL_MAX_MS, Math.max(2000, opt.optLong("timeout", 12) * 1000L));
        String pageUrl = opt.optString("page", "");
        if (TextUtils.isEmpty(pageUrl)) pageUrl = originOf(call.url) + "/";
        String origin = originOf(pageUrl);
        if (TextUtils.isEmpty(origin) || TextUtils.isEmpty(originOf(call.url))) return call.finish(ERROR, 0, "", "", "bad url").toJson();
        call.method = opt.optString("method", "GET").toUpperCase();
        call.body = opt.has("body") && !opt.isNull("body") ? opt.optString("body", null) : null;
        call.dom = opt.optBoolean("dom", false);
        call.headers = opt.optJSONObject("headers");
        call.deadline = System.currentTimeMillis() + timeout;
        call.token = UUID.randomUUID().toString().replace("-", "");
        boolean got = false;
        try {
            got = SLOTS.tryAcquire(timeout, TimeUnit.MILLISECONDS);
            if (!got) return call.finish(BUSY, 0, "", "", "").toJson();
            final String fPage = pageUrl;
            App.post(() -> start(origin, fPage, call));
            long wait = call.deadline - System.currentTimeMillis() + 500;
            if (wait > 0) call.latch.await(wait, TimeUnit.MILLISECONDS);
            if (call.latch.getCount() > 0) call.finish(call.lastShield == ShieldDetect.CHALLENGE ? CHALLENGE : TIMEOUT, 0, "", "", "");
        } catch (InterruptedException e) {
            call.finish(TIMEOUT, 0, "", "", "");
        } finally {
            CALLS.remove(call.token);
            if (got) SLOTS.release();
            App.post(() -> release(origin, call));
        }
        SpiderDebug.log(TAG, "%s %s status=%s %s 字 %s", call.state, call.method, call.status, call.text.length(), cut(call.url));
        return call.toJson();
    }

    /** py 桥：判盾（0 正常 / 1 挑战 / 2 封禁），给 py 自己的 requests 结果用，规则与壳内一致。 */
    public static int shield(int code, String server, String cfMitigated, String body) {
        return ShieldDetect.classify(code, server, cfMitigated, body);
    }

    /** py 桥：只看页面（无响应头时）。 */
    public static int shieldHtml(String html) {
        return ShieldDetect.classifyHtml(html);
    }

    // ------------------------------------------------------------------ 主线程

    private static void start(String origin, String pageUrl, Call call) {
        if (call.isDone()) return;
        Page page = PAGES.get(origin);
        if (page == null) {
            if (PAGES.size() >= MAX_PAGES && !evictOne()) {
                call.finish(BUSY, 0, "", "", "pages full");
                return;
            }
            try {
                page = new Page(origin, pageUrl, call.headers);
            } catch (Throwable e) {
                SpiderDebug.log(TAG, "创建 WebView 失败 %s", e);
                call.finish(ERROR, 0, "", "", String.valueOf(e));
                return;
            }
            PAGES.put(origin, page);
            page.load(pageUrl);
        }
        page.busy++;
        call.counted = true;
        page.lastUse = System.currentTimeMillis();
        if (call.dom && !sameDoc(call.url, page.target)) page.load(call.url);
        page.waiters.add(call);
        page.poll();
    }

    private static void release(String origin, Call call) {
        if (!call.counted) return;
        call.counted = false;
        Page page = PAGES.get(origin);
        if (page == null) return;
        page.busy = Math.max(0, page.busy - 1);
        page.lastUse = System.currentTimeMillis();
        App.post(() -> reap(origin), IDLE_MS + 100);
    }

    private static void reap(String origin) {
        Page page = PAGES.get(origin);
        if (page == null) return;
        if (page.busy > 0 || page.dialog != null) return;
        if (System.currentTimeMillis() - page.lastUse < IDLE_MS) return;
        destroy(page);
    }

    private static boolean evictOne() {
        Page oldest = null;
        for (Page p : PAGES.values()) {
            if (p.busy > 0 || p.dialog != null) continue;
            if (oldest == null || p.lastUse < oldest.lastUse) oldest = p;
        }
        if (oldest == null) return false;
        destroy(oldest);
        return true;
    }

    private static void destroy(Page page) {
        PAGES.remove(page.origin);
        page.dead = true;
        App.removeCallbacks(page.pollTask);
        for (Call c : page.waiters) c.finish(page.shield == ShieldDetect.BLOCKED ? BLOCKED : TIMEOUT, 0, "", "", "");
        page.waiters.clear();
        try {
            if (page.dialog != null) page.dialog.dismiss();
        } catch (Throwable ignored) {
        }
        page.dialog = null;
        try {
            if (page.view.getParent() != null) ((ViewGroup) page.view.getParent()).removeView(page.view);
            page.view.stopLoading();
            page.view.destroy();
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------------ 页面

    @SuppressLint("ViewConstructor")
    private static final class HostView extends WebView implements DialogInterface.OnDismissListener {

        private Page page;

        HostView() {
            super(App.get());
        }

        @Override
        public void onDismiss(DialogInterface dialog) {
            // 用户自己关掉了手点框：该站 10 分钟内不再弹，页面照常空闲回收。
            if (page == null) return;
            page.dialog = null;
            DISMISSED.put(page.origin, System.currentTimeMillis());
            try {
                if (getParent() != null) ((ViewGroup) getParent()).removeView(this);
                layout(0, 0, 1080, 2400);
            } catch (Throwable ignored) {
            }
            page.lastUse = System.currentTimeMillis();
            App.post(() -> reap(page.origin), IDLE_MS + 100);
        }
    }

    private static final class Page {

        final String origin;
        final HostView view;
        final List<Call> waiters = new ArrayList<>();
        final Runnable pollTask = this::tick;
        String target = "";
        boolean ready;
        /** load() 后新文档真正开始（onPageStarted）才算数，防止把导航前的旧文档当成已就绪。 */
        boolean committed;
        boolean dead;
        boolean polling;
        boolean blockedHinted;
        int shield;
        int busy;
        long challengeSince;
        long lastUse;
        WebDialog dialog;

        @SuppressLint("SetJavaScriptEnabled")
        Page(String origin, String pageUrl, JSONObject headers) {
            this.origin = origin;
            this.view = new HostView();
            this.view.page = this;
            // 与 WebFetch 同理：不挂窗口的 WebView 默认 0×0，部分防护脚本据此拒绝，给真实手机尺寸。
            view.layout(0, 0, 1080, 2400);
            WebSettings s = view.getSettings();
            s.setJavaScriptEnabled(true);
            s.setDomStorageEnabled(true);
            s.setDatabaseEnabled(true);
            s.setLoadsImagesAutomatically(false);
            s.setMediaPlaybackRequiresUserGesture(true);
            String ua = header(headers, "User-Agent");
            // UA 默认用系统 WebView 真实 UA（与内核版本一致）；py 显式给 UA 时用 py 的（cf_clearance 与 UA 绑定）。
            s.setUserAgentString(TextUtils.isEmpty(ua) ? WebSettings.getDefaultUserAgent(App.get()) : ua);
            CookieManager cm = CookieManager.getInstance();
            cm.setAcceptCookie(true);
            cm.setAcceptThirdPartyCookies(view, true);
            String ck = header(headers, "Cookie");
            if (!TextUtils.isEmpty(ck)) {
                for (String kv : ck.split(";")) if (kv.trim().contains("=")) cm.setCookie(origin + "/", kv.trim());
                cm.flush();
            }
            view.addJavascriptInterface(new Bridge(), "__museBF");
            view.setWebViewClient(new WebViewClient() {
                @Override
                public void onPageStarted(WebView v, String u, android.graphics.Bitmap icon) {
                    committed = true;
                }

                @Override
                public void onPageFinished(WebView v, String u) {
                    committed = true;
                    if (!dead) poll();
                }

                @Override
                public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                    // 只跟主框架同站跳转（挑战通过后的回跳）；别的站的跳转一律不跟。
                    try {
                        String host = req.getUrl().getHost();
                        String own = Uri.parse(origin).getHost();
                        return host == null || own == null || !(host.equals(own) || host.endsWith("." + own) || own.endsWith("." + host));
                    } catch (Throwable e) {
                        return true;
                    }
                }
            });
        }

        void load(String url) {
            ready = false;
            committed = false;
            target = url;
            try {
                view.loadUrl(url);
            } catch (Throwable e) {
                SpiderDebug.log(TAG, "加载失败 %s", e);
            }
            poll();
        }

        void poll() {
            if (dead || polling) return;
            polling = true;
            App.post(pollTask, 300);
        }

        void tick() {
            polling = false;
            if (dead) return;
            long now = System.currentTimeMillis();
            // 各自到点的调用先放走（挑战中→challenge，其余→timeout）。
            Iterator<Call> it = waiters.iterator();
            while (it.hasNext()) {
                Call c = it.next();
                if (c.isDone()) {
                    it.remove();
                } else if (now >= c.deadline) {
                    c.finish(shield == ShieldDetect.CHALLENGE ? CHALLENGE : TIMEOUT, 0, "", "", "");
                    it.remove();
                }
            }
            if (ready) {
                drain();
                return;
            }
            try {
                view.evaluateJavascript("(function(){try{return " + ShieldDetect.PAGE_JS + "+'|'+document.readyState+'|'+location.href;}catch(e){return '0|loading|';}})()", this::onState);
            } catch (Throwable e) {
                SpiderDebug.log(TAG, "探测失败 %s", e);
            }
        }

        void onState(String raw) {
            if (dead) return;
            String s = decode(raw);
            String[] p = s.split("\\|", 3);
            int sh = p.length > 0 ? parseInt(p[0]) : 0;
            String rs = p.length > 1 ? p[1] : "";
            String href = p.length > 2 ? p[2] : "";
            shield = sh;
            for (Call c : waiters) c.lastShield = sh;
            long now = System.currentTimeMillis();
            if (sh == ShieldDetect.BLOCKED) {
                SpiderDebug.log(TAG, "封禁页（不重试）%s", origin);
                if (!blockedHinted) {
                    blockedHinted = true;
                    try {
                        Notify.show(ShieldDetect.HINT_BLOCKED);
                    } catch (Throwable ignored) {
                    }
                }
                for (Call c : waiters) c.finish(BLOCKED, 0, href, "", "");
                waiters.clear();
                destroy(this);
                return;
            }
            if (sh == ShieldDetect.CHALLENGE) {
                if (challengeSince == 0) {
                    challengeSince = now;
                    SpiderDebug.log(TAG, "挑战页，等真浏览器自己过 %s", origin);
                }
                if (dialog == null && now - challengeSince >= HAND_AFTER_MS) showHand();
                schedule();
                return;
            }
            boolean loaded = "complete".equals(rs) || "interactive".equals(rs);
            if (committed && loaded && href.startsWith("http")) {
                if (challengeSince > 0) SpiderDebug.log(TAG, "已过盾 %s（%s 秒）", origin, (now - challengeSince) / 1000);
                challengeSince = 0;
                ready = true;
                if (dialog != null) {
                    try {
                        dialog.dismiss();
                    } catch (Throwable ignored) {
                    }
                    dialog = null;
                    try {
                        if (view.getParent() != null) ((ViewGroup) view.getParent()).removeView(view);
                        view.layout(0, 0, 1080, 2400);
                    } catch (Throwable ignored) {
                    }
                    lastUse = now;
                    App.post(() -> reap(origin), IDLE_MS + 100);
                }
                drain();
                return;
            }
            schedule();
        }

        /** 有人在等、手点框开着、或仍在挑战中（页面活着、到 35 秒要弹手点框）才继续探测；否则停（不白跑）。
         *  挑战中没人等的页面照常 30 秒空闲回收，回收即停。 */
        void schedule() {
            if (dead) return;
            if (waiters.isEmpty() && dialog == null && shield != ShieldDetect.CHALLENGE) return;
            polling = true;
            App.post(pollTask, POLL_MS);
        }

        void drain() {
            List<Call> list = new ArrayList<>(waiters);
            waiters.clear();
            for (Call c : list) {
                if (c.isDone()) continue;
                if (c.dom) takeDom(c);
                else runFetch(c);
            }
        }

        void showHand() {
            Long d = DISMISSED.get(origin);
            if (d != null && System.currentTimeMillis() - d < DISMISS_COOLDOWN_MS) return;
            if (App.activity() == null) return;
            try {
                if (view.getParent() != null) ((ViewGroup) view.getParent()).removeView(view);
                dialog = WebDialog.create(view).show();
                view.requestFocus();
                SpiderDebug.log(TAG, "35 秒未自动过盾，弹出可见页请用户手点 %s", origin);
            } catch (Throwable e) {
                dialog = null;
                SpiderDebug.log(TAG, "弹可见页失败 %s", e);
            }
        }

        void takeDom(Call c) {
            CALLS.put(c.token, c);
            try {
                view.evaluateJavascript("(function(){try{return document.documentElement?document.documentElement.outerHTML:''}catch(e){return ''}})()", v -> {
                    String html = decode(v);
                    c.finish(TextUtils.isEmpty(html) ? ERROR : OK, TextUtils.isEmpty(html) ? 0 : 200, view.getUrl(), html, "");
                });
            } catch (Throwable e) {
                c.finish(ERROR, 0, "", "", String.valueOf(e));
            }
        }

        void runFetch(Call c) {
            CALLS.put(c.token, c);
            StringBuilder js = new StringBuilder();
            js.append("(function(){var tk=").append(JSONObject.quote(c.token)).append(";try{var o={method:").append(JSONObject.quote(c.method))
                    .append(",credentials:'include',redirect:'follow',headers:{}};var h=").append(c.headers == null ? "{}" : safeHeaders(c.headers))
                    .append(";for(var k in h){if(k.toLowerCase()==='referer')o.referrer=h[k];else o.headers[k]=h[k];}");
            if (c.body != null) js.append("o.body=").append(JSONObject.quote(c.body)).append(";");
            js.append("fetch(").append(JSONObject.quote(c.url)).append(",o).then(function(r){return r.text().then(function(t){if(t.length>").append(TEXT_LIMIT)
                    .append(")t=t.slice(0,").append(TEXT_LIMIT).append(");__museBF.done(tk,r.status,r.url||'',r.headers.get('server')||'',r.headers.get('cf-mitigated')||'',t);});})")
                    .append(".catch(function(e){__museBF.fail(tk,String(e));});}catch(e){__museBF.fail(tk,String(e));}})()");
            try {
                view.evaluateJavascript(js.toString(), null);
            } catch (Throwable e) {
                c.finish(ERROR, 0, "", "", String.valueOf(e));
            }
        }

        /** 取数结果回来（主线程）：又遇挑战说明 clearance 过期——页面重新过盾，本次报 challenge，py 走原路。 */
        void onFetched(Call c, int status, String finalUrl, String server, String mitigated, String text) {
            int sh = ShieldDetect.classify(status, server, mitigated, text);
            if (sh == ShieldDetect.BLOCKED) {
                c.finish(BLOCKED, status, finalUrl, "", "");
                return;
            }
            if (sh == ShieldDetect.CHALLENGE) {
                c.finish(CHALLENGE, status, finalUrl, "", "");
                if (ready && !dead) load(target.isEmpty() ? origin + "/" : target);
                return;
            }
            c.finish(OK, status, finalUrl, text, "");
        }

        final class Bridge {

            @JavascriptInterface
            public void done(String token, int status, String finalUrl, String server, String mitigated, String text) {
                Call c = CALLS.remove(token);
                if (c == null || c.isDone()) return;
                App.post(() -> {
                    if (!dead) onFetched(c, status, finalUrl, server, mitigated, text == null ? "" : text);
                    else c.finish(ERROR, status, finalUrl, "", "page gone");
                });
            }

            @JavascriptInterface
            public void fail(String token, String error) {
                Call c = CALLS.remove(token);
                if (c != null) c.finish(ERROR, 0, "", "", error);
            }
        }
    }

    // ------------------------------------------------------------------ 结果

    private static final class Call {

        final CountDownLatch latch = new CountDownLatch(1);
        String url = "";
        String method = "GET";
        String body;
        boolean dom;
        JSONObject headers;
        long deadline;
        String token = "";
        /** 只在主线程读写：start 里给页面记过占用，release 才减（超时后才轮到 start 的调用不减别人的）。 */
        boolean counted;
        volatile int lastShield;
        volatile String state = "";
        volatile int status;
        volatile String finalUrl = "";
        volatile String text = "";
        volatile String error = "";

        synchronized Call finish(String state, int status, String finalUrl, String text, String error) {
            if (latch.getCount() == 0) return this;
            this.state = state;
            this.status = status;
            this.finalUrl = finalUrl == null ? "" : finalUrl;
            this.text = text == null ? "" : text;
            this.error = error == null ? "" : error;
            latch.countDown();
            return this;
        }

        boolean isDone() {
            return latch.getCount() == 0;
        }

        String toJson() {
            try {
                JSONObject o = new JSONObject();
                o.put("state", state);
                o.put("status", status);
                o.put("url", TextUtils.isEmpty(finalUrl) ? url : finalUrl);
                o.put("text", OK.equals(state) ? text : "");
                if (!TextUtils.isEmpty(error)) o.put("error", error);
                return o.toString();
            } catch (Throwable e) {
                return "{\"state\":\"error\",\"status\":0,\"url\":\"\",\"text\":\"\"}";
            }
        }
    }

    // ------------------------------------------------------------------ 工具

    /** 浏览器不许脚本设的头（UA/Cookie/Host 等）去掉；Referer 走 fetch 的 referrer 选项。 */
    static String safeHeaders(JSONObject h) {
        JSONObject out = new JSONObject();
        Iterator<String> keys = h.keys();
        while (keys.hasNext()) {
            String k = keys.next();
            String lk = k.toLowerCase();
            if (lk.equals("user-agent") || lk.equals("cookie") || lk.equals("host") || lk.equals("connection") || lk.equals("content-length")
                    || lk.equals("accept-encoding") || lk.equals("origin") || lk.startsWith("sec-") || lk.startsWith("proxy-")) continue;
            try {
                out.put(k, h.optString(k, ""));
            } catch (Throwable ignored) {
            }
        }
        return out.toString();
    }

    static String originOf(String url) {
        try {
            Uri u = Uri.parse(url);
            String scheme = u.getScheme();
            String host = u.getHost();
            if (host == null || scheme == null || !(scheme.equals("http") || scheme.equals("https"))) return "";
            int port = u.getPort();
            return scheme + "://" + host + (port > 0 ? ":" + port : "");
        } catch (Throwable e) {
            return "";
        }
    }

    private static boolean sameDoc(String a, String b) {
        if (a == null || b == null) return false;
        int ia = a.indexOf('#'), ib = b.indexOf('#');
        return (ia >= 0 ? a.substring(0, ia) : a).equals(ib >= 0 ? b.substring(0, ib) : b);
    }

    private static String header(JSONObject h, String name) {
        if (h == null) return "";
        Iterator<String> keys = h.keys();
        while (keys.hasNext()) {
            String k = keys.next();
            if (k.equalsIgnoreCase(name)) return h.optString(k, "");
        }
        return "";
    }

    private static JSONObject parse(String s) {
        try {
            return TextUtils.isEmpty(s) ? new JSONObject() : new JSONObject(s);
        } catch (Throwable e) {
            return new JSONObject();
        }
    }

    private static String decode(String value) {
        if (TextUtils.isEmpty(value)) return "";
        String v = value.trim();
        if ("null".equals(v)) return "";
        if (v.length() >= 2 && v.startsWith("\"") && v.endsWith("\"")) {
            try {
                return new JSONArray("[" + v + "]").getString(0);
            } catch (Throwable ignored) {
            }
        }
        return v;
    }

    private static int parseInt(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Throwable e) {
            return 0;
        }
    }

    private static String cut(String s) {
        return s == null ? "" : s.length() > 100 ? s.substring(0, 100) : s;
    }
}
