package com.muse.android.tv.player.parse;

import android.text.TextUtils;

import com.muse.android.tv.App;
import com.muse.android.tv.Constant;
import com.muse.android.tv.api.config.VodConfig;
import com.muse.android.tv.api.loader.BaseLoader;
import com.muse.android.tv.bean.Parse;
import com.muse.android.tv.bean.Result;
import com.muse.android.tv.impl.ParseCallback;
import com.muse.android.tv.server.Server;
import com.muse.android.tv.ui.custom.CustomWebView;
import com.muse.android.tv.utils.Task;
import com.muse.android.tv.utils.UrlUtil;
import com.muse.android.tv.utils.WebViewUtil;
import com.github.catvod.net.OkHttp;
import com.github.catvod.utils.Json;
import com.github.catvod.utils.Util;
import com.google.common.net.HttpHeaders;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import okhttp3.Response;

public class ParseJob implements ParseCallback {

    private final AtomicBoolean done = new AtomicBoolean();
    /** 审计 P2-15：superParse 的 Web 分支完成信号只 countDown 一次。 */
    private final AtomicBoolean webCounted = new AtomicBoolean();
    private volatile CountDownLatch webLatch;
    /** 审计 P2-15：stop() 已执行标志，防 App.post 迟到造出孤儿 WebView。 */
    private volatile boolean stopped;
    private final List<CustomWebView> webViews;
    private ExecutorService executor;
    private ExecutorService infinite;
    private ParseCallback callback;
    private Parse parse;

    private ParseJob(ParseCallback callback) {
        this.executor = Executors.newSingleThreadExecutor();
        this.infinite = Executors.newCachedThreadPool();
        this.webViews = new ArrayList<>();
        this.callback = callback;
    }

    public static ParseJob create(ParseCallback callback) {
        return new ParseJob(callback);
    }

    public ParseJob start(Result result, boolean useParse) {
        setParse(result, useParse);
        execute(result);
        return this;
    }

    private void setParse(Result result, boolean useParse) {
        if (useParse) parse = VodConfig.get().getParse();
        if (result.getPlayUrl().startsWith("json:")) parse = Parse.get(1, result.getPlayUrl().substring(5));
        if (result.getPlayUrl().startsWith("parse:")) parse = VodConfig.get().getParse(result.getPlayUrl().substring(6));
        if (parse == null || parse.isEmpty()) parse = Parse.get(0, result.getPlayUrl());
        parse.setHeader(result.getHeader());
        parse.setClick(getClick(result));
    }

    private String getClick(Result result) {
        String click = VodConfig.get().getSite(result.getKey()).getClick();
        if (!TextUtils.isEmpty(click)) return click;
        return result.getClick();
    }

    private void execute(Result result) {
        Future<?> task = executor.submit(getTask(result));
        Task.schedule(() -> {
            if (task.cancel(true)) onParseError();
        }, Constant.TIMEOUT_PARSE_DEF, TimeUnit.MILLISECONDS);
    }

    private Runnable getTask(Result result) {
        return () -> {
            try {
                doInBackground(result.getKey(), result.getUrl().v(), result.getFlag());
            } catch (Throwable e) {
                onParseError();
            }
        };
    }

    private void doInBackground(String key, String webUrl, String flag) throws Throwable {
        switch (parse.getType()) {
            case 0:
                startWeb(key, parse, webUrl);
                break;
            case 1:
                jsonParse(parse, webUrl, true);
                break;
            case 2:
                jsonExtend(webUrl);
                break;
            case 3:
                jsonMix(webUrl, flag);
                break;
            case 4:
                superParse(webUrl, flag);
                break;
        }
    }

    private void jsonParse(Parse item, String webUrl, boolean fatal) throws Exception {
        try (Response res = OkHttp.newCall(item.getUrl() + webUrl, item.getHeader()).execute()) {
            JsonObject object = Json.parse(res.body().string()).getAsJsonObject();
            String url = Json.safeString(object, "url");
            JsonObject data = object.getAsJsonObject("data");
            if (url.isEmpty()) url = Json.safeString(data, "url");
            checkResult(getHeader(object), url, item.getName(), fatal);
        }
    }

    private void jsonExtend(String webUrl) throws Throwable {
        LinkedHashMap<String, String> jxs = new LinkedHashMap<>();
        for (Parse item : VodConfig.get().getParses()) if (item.getType() == 1) jxs.put(item.getName(), item.extUrl());
        checkResult(Result.fromObject(BaseLoader.get().jsonExt(parse.getUrl(), jxs, webUrl)));
    }

    private void jsonMix(String webUrl, String flag) throws Throwable {
        LinkedHashMap<String, HashMap<String, String>> jxs = new LinkedHashMap<>();
        for (Parse item : VodConfig.get().getParses()) jxs.put(item.getName(), item.mixMap());
        checkResult(Result.fromObject(BaseLoader.get().jsonExtMix(flag, parse.getUrl(), parse.getName(), jxs, webUrl)));
    }

    private void superParse(String webUrl, String flag) throws Exception {
        List<Parse> json = VodConfig.get().getParses(1, flag);
        List<Parse> webs = VodConfig.get().getParses(0, flag);
        int count = json.size() + (webs.isEmpty() ? 0 : 1);
        CountDownLatch latch = new CountDownLatch(count);
        // 审计 P2-15：Web 分支的完成由 onParseSuccess/onParseError 回调 countDownWeb() 信号，
        // 不再靠 stop() 的 shutdownNow 中断 await 才能返回；await 本身加超时兜底，
        // WebView 挂住不回调时到 TIMEOUT_PARSE_DEF 自行收尾，不占 executor 等定时取消。
        if (!webs.isEmpty()) webLatch = latch;
        for (Parse item : json) infinite.execute(() -> jsonParse(latch, item, webUrl));
        if (!webs.isEmpty()) startWeb(webs, webUrl);
        latch.await(Constant.TIMEOUT_PARSE_DEF, TimeUnit.MILLISECONDS);
        onParseError();
    }

    private void jsonParse(CountDownLatch latch, Parse item, String webUrl) {
        try {
            jsonParse(item, webUrl, false);
        } catch (Exception e) {
            e.printStackTrace();
        } finally {
            latch.countDown();
        }
    }

    private void checkResult(Map<String, String> headers, String url, String from, boolean fatal) {
        // 审计 P1-7：原判据 url.length() > 40 把短直链（如 https://a.b/c.m3u8）当解析失败丢弃，
        // 长垃圾串（错误文案/JSON 残片）反而放行。改按 URL 形状判：像个直达地址才成功。
        String direct = directUrl(url);
        if (direct != null) onParseSuccess(headers, direct, from);
        else if (fatal) onParseError();
    }

    /**
     * 解析结果是不是一个可直达的地址：http/https（及 rtmp/rtsp 直播源）+ 带点域名或 IP/localhost
     * + 非空路径，无空白/引号/尖括号。协议相对 //host/path 补 https:。不合形状返回 null
     * （空串、错误文案、JSON 残片、只有域名没有路径等一律拒）。长度不再参与判定。
     */
    static String directUrl(String url) {
        if (url == null) return null;
        String u = url.trim();
        if (u.startsWith("//")) u = "https:" + u;
        int schemeEnd = u.indexOf("://");
        if (schemeEnd <= 0) return null;
        String scheme = u.substring(0, schemeEnd).toLowerCase(java.util.Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")
                && !scheme.equals("rtmp") && !scheme.equals("rtsp")) return null;
        String rest = u.substring(schemeEnd + 3);
        int pathStart = rest.indexOf('/');
        if (pathStart <= 0 || pathStart == rest.length() - 1) return null;
        String authority = rest.substring(0, pathStart);
        int at = authority.lastIndexOf('@');
        if (at >= 0) authority = authority.substring(at + 1);
        String host = authority;
        if (authority.startsWith("[")) {
            // IPv6 字面量 host：[::1] / [2001:db8::1]:8080，括号内须是合法 IPv6 形状。
            int close = authority.indexOf(']');
            if (close <= 1 || !isIpv6Literal(authority.substring(1, close))) return null;
            host = authority.substring(0, close + 1);
            String tail = authority.substring(close + 1);
            if (!tail.isEmpty()) {
                if (!tail.startsWith(":") || tail.length() == 1) return null;
                for (int i = 1; i < tail.length(); i++) if (!Character.isDigit(tail.charAt(i))) return null;
            }
        } else {
            int colon = authority.lastIndexOf(':');
            if (colon >= 0) {
                host = authority.substring(0, colon);
                String port = authority.substring(colon + 1);
                if (port.isEmpty()) return null;
                for (int i = 0; i < port.length(); i++) if (!Character.isDigit(port.charAt(i))) return null;
            }
            if (!host.equalsIgnoreCase("localhost") && !isDottedHost(host)) return null;
        }
        for (int i = 0; i < u.length(); i++) {
            char c = u.charAt(i);
            if (c <= ' ' || c == '"' || c == '\'' || c == '<' || c == '>' || c == '`') return null;
        }
        return u;
    }

    /** IPv6 字面量形状：含冒号、只含十六进制与冒号/点（v4 尾巴）、无连续三冒号。 */
    private static boolean isIpv6Literal(String host) {
        if (!host.contains(":")) return false;
        for (int i = 0; i < host.length(); i++) {
            char c = host.charAt(i);
            boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
            if (!hex && c != ':' && c != '.') return false;
        }
        return !host.contains(":::");
    }

    /** 域名/IP 形状：至少两段、每段字母数字与连字符、不以连字符或点开头结尾。 */
    private static boolean isDottedHost(String host) {
        if (host.length() < 3 || host.startsWith(".") || host.endsWith(".") || host.contains("..")) return false;
        int labels = 0;
        for (String label : host.split("\\.", -1)) {
            if (label.isEmpty() || label.startsWith("-") || label.endsWith("-")) return false;
            for (int i = 0; i < label.length(); i++) {
                char c = label.charAt(i);
                if (!Character.isLetterOrDigit(c) && c != '-') return false;
            }
            labels++;
        }
        return labels >= 2;
    }

    private void checkResult(Result result) {
        result.setHeader(parse.getHeader());
        if (result.getUrl().isEmpty()) onParseError();
        else if (result.needParse()) startWeb(result.getHeader(), UrlUtil.convert(result.getUrl().v()));
        else onParseSuccess(result.getHeader(), result.getUrl().v(), result.getJxFrom());
    }

    private void startWeb(List<Parse> items, String webUrl) {
        StringBuilder sb = new StringBuilder();
        for (Parse item : items) sb.append(item.getUrl()).append(";");
        startWeb(new HashMap<>(), Server.get().getAddress("/parse?jxs=" + Util.substring(sb.toString()) + "&url=" + webUrl));
    }

    private void startWeb(String key, Parse item, String webUrl) {
        startWeb(key, item.getName(), item.getHeader(), item.getUrl() + webUrl, item.getClick());
    }

    private void startWeb(Map<String, String> headers, String url) {
        startWeb("", "", headers, url, "");
    }

    private void startWeb(String key, String from, Map<String, String> headers, String url, String click) {
        if (!WebViewUtil.support()) {
            onParseError();
        } else {
            App.post(() -> {
                // 审计 P2-15：stop() 已跑过就不再建 WebView；建完登记时在同锁内复查，
                // 与 stopWeb() 的拷贝+清空互斥，避免造出无人销毁的孤儿 WebView。
                if (stopped) return;
                CustomWebView webView = CustomWebView.create(App.get()).start(key, from, headers, url, click, this, !url.contains("player/?url="));
                synchronized (webViews) {
                    if (!stopped) {
                        webViews.add(webView);
                        return;
                    }
                }
                webView.stop(false);
                webView.destroy();
            });
        }
    }

    private Map<String, String> getHeader(JsonObject object) {
        Map<String, String> headers = new HashMap<>();
        for (Map.Entry<String, JsonElement> entry : object.entrySet()) if (!entry.getValue().isJsonNull() && (entry.getKey().equalsIgnoreCase(HttpHeaders.USER_AGENT) || entry.getKey().equalsIgnoreCase(HttpHeaders.REFERER) || entry.getKey().equalsIgnoreCase(HttpHeaders.COOKIE) || entry.getKey().equalsIgnoreCase("ua"))) headers.put(UrlUtil.fixHeader(entry.getKey()), entry.getValue().getAsString());
        return headers.isEmpty() ? parse.getHeader() : headers;
    }

    /** superParse 的 Web 分支完成信号：成功/失败回调都算完成，只信号一次（json 分支先成功时同样释放，latch 提前归零后 onParseError 被 done 挡下）。 */
    private void countDownWeb() {
        CountDownLatch latch = webLatch;
        if (latch != null && webCounted.compareAndSet(false, true)) latch.countDown();
    }

    @Override
    public void onParseSuccess(Map<String, String> headers, String url, String from) {
        if (!done.compareAndSet(false, true)) return;
        countDownWeb();
        App.post(() -> {
            if (callback != null) callback.onParseSuccess(headers, url, from);
            stop();
        });
    }

    @Override
    public void onParseError() {
        if (!done.compareAndSet(false, true)) return;
        countDownWeb();
        App.post(() -> {
            if (callback != null) callback.onParseError();
            stop();
        });
    }

    private void stopWeb() {
        List<CustomWebView> views;
        synchronized (webViews) {
            views = new ArrayList<>(webViews);
            webViews.clear();
        }
        for (CustomWebView webView : views) webView.stop(false);
        for (CustomWebView webView : views) webView.destroy();
    }

    public void stop() {
        stopped = true;
        if (executor != null) executor.shutdownNow();
        if (infinite != null) infinite.shutdownNow();
        infinite = null;
        executor = null;
        callback = null;
        done.set(true);
        stopWeb();
    }
}
