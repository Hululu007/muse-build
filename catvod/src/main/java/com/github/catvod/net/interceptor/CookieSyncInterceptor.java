package com.github.catvod.net.interceptor;

import android.text.TextUtils;
import android.webkit.CookieManager;
import android.webkit.WebSettings;

import androidx.annotation.NonNull;

import com.github.catvod.Init;

import java.io.IOException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import okhttp3.HttpUrl;
import okhttp3.Interceptor;
import okhttp3.Request;
import okhttp3.Response;

/**
 * 2026-11-30 批 4-4（借鉴 Hentai-Park「请求与浏览器同身份」思路，代码自写）：
 * 只对配置里开了 {@code "cookieSync"} 开关的条目的站点域名生效——
 *  ① 请求 UA 换成本机 WebView 的 UA（cf_clearance 跟 UA 绑定）；
 *  ② 请求带上 WebView（CookieManager）里该域名的 Cookie（请求自带同名 Cookie 时以请求自带的为准，
 *     但 cf_clearance / __cf_bm / cf_chl_* 这类过盾 Cookie 以浏览器的为准）；
 *  ③ 响应的 Set-Cookie 回写进 CookieManager。
 * 域名表为空（没有任何条目开开关，即默认情况）或请求域名不在表里：原请求原样放行，行为与旧版逐字相同。
 * 域名表在每次配置加载时整体替换（VodConfig.initSite → reset）。
 */
public class CookieSyncInterceptor implements Interceptor {

    private static final Set<String> HOSTS = ConcurrentHashMap.newKeySet();
    private static volatile String ua;

    /** 配置加载时调用：整体替换域名表（传空集合 = 关闭）。 */
    public static void reset(Collection<String> hosts) {
        HOSTS.clear();
        if (hosts == null) return;
        for (String h : hosts) {
            if (TextUtils.isEmpty(h)) continue;
            String v = h.trim().toLowerCase(Locale.ROOT);
            if (v.startsWith("www.")) v = v.substring(4);
            if (!v.isEmpty()) HOSTS.add(v);
        }
    }

    public static boolean isEmpty() {
        return HOSTS.isEmpty();
    }

    public static boolean matches(String host) {
        if (HOSTS.isEmpty() || TextUtils.isEmpty(host)) return false;
        String h = host.toLowerCase(Locale.ROOT);
        for (String d : HOSTS) if (h.equals(d) || h.endsWith("." + d)) return true;
        return false;
    }

    @NonNull
    @Override
    public Response intercept(@NonNull Chain chain) throws IOException {
        Request request = chain.request();
        if (HOSTS.isEmpty()) return chain.proceed(request);
        HttpUrl url = request.url();
        if (!matches(url.host())) return chain.proceed(request);
        String link = url.toString();
        Request.Builder builder = request.newBuilder();
        String agent = webUa();
        if (!TextUtils.isEmpty(agent)) builder.header("User-Agent", agent);
        String merged = merge(request.header("Cookie"), webCookie(link));
        if (!TextUtils.isEmpty(merged)) builder.header("Cookie", merged);
        Response response = chain.proceed(builder.build());
        saveCookies(link, response.headers("Set-Cookie"));
        return response;
    }

    private static String webUa() {
        if (ua != null) return ua;
        try {
            return ua = WebSettings.getDefaultUserAgent(Init.context());
        } catch (Throwable e) {
            return "";
        }
    }

    private static String webCookie(String url) {
        try {
            return CookieManager.getInstance().getCookie(url);
        } catch (Throwable e) {
            return "";
        }
    }

    private static void saveCookies(String url, List<String> cookies) {
        if (cookies == null || cookies.isEmpty()) return;
        try {
            CookieManager cm = CookieManager.getInstance();
            for (String c : cookies) cm.setCookie(url, c);
            cm.flush();
        } catch (Throwable ignored) {
        }
    }

    static boolean browserWins(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.equals("cf_clearance") || n.equals("__cf_bm") || n.startsWith("cf_chl_") || n.equals("__cflb");
    }

    /** 合并两串 Cookie：请求自带的优先，过盾类 Cookie 以浏览器为准。 */
    static String merge(String own, String web) {
        Map<String, String> out = new LinkedHashMap<>();
        Map<String, String> fromWeb = parse(web);
        Map<String, String> fromOwn = parse(own);
        out.putAll(fromWeb);
        for (Map.Entry<String, String> e : fromOwn.entrySet()) {
            if (browserWins(e.getKey()) && fromWeb.containsKey(e.getKey())) continue;
            out.put(e.getKey(), e.getValue());
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : out.entrySet()) {
            if (sb.length() > 0) sb.append("; ");
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }

    private static Map<String, String> parse(String s) {
        Map<String, String> m = new LinkedHashMap<>();
        if (TextUtils.isEmpty(s)) return m;
        for (String part : s.split(";")) {
            int i = part.indexOf('=');
            if (i <= 0) continue;
            String k = part.substring(0, i).trim();
            if (!k.isEmpty()) m.put(k, part.substring(i + 1).trim());
        }
        return m;
    }
}
