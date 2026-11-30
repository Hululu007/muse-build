package com.muse.android.tv.player;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 2026-11-30 v72（Liu 定：只限 NB 这一路）：麦田 NB getM3u8 清单的分片按集随机落在不同 CDN（akamaized、qq、360、alipay、ibyteimg…），
 * 其中 ns.chat.360.cn 等对外站 Referer 一律 403（无 Referer 或同站才放）；浏览器 hls.js 取分片不带 Referer 所以能播。
 * 规则：只在播放地址是 NB getM3u8（路径 /nby/m3u8/getM3u8；推送第一集浏览器原地址与 art.php 链 jmurl 同一格式）时启用——
 * 清单请求照旧带 UA+Referer；与清单同主机的请求保留 Referer，不同主机的子清单/分片请求去掉 Referer（UA 不变、不加 Cookie）。
 * 其他所有源一律不启用、行为不变。
 */
public final class NbReferer {

    private static final String NB_PATH = "/nby/m3u8/getm3u8";

    private NbReferer() {
    }

    /** 是否 NB getM3u8 地址。 */
    public static boolean isNb(String url) {
        if (url == null) return false;
        String host = host(url);
        if (host == null) return false;
        String path = path(url);
        return path != null && path.toLowerCase(Locale.ROOT).endsWith(NB_PATH);
    }

    /** NB 地址返回清单主机（小写、不含端口），否则 null（不启用）。 */
    public static String manifestHost(String url) {
        return isNb(url) ? host(url) : null;
    }

    /** 启用时（manifestHost 非空）请求主机与清单主机不同 → 去掉 Referer；取不到主机时保留（不改动）。 */
    public static boolean dropReferer(String manifestHost, String requestUrl) {
        if (manifestHost == null) return false;
        String h = host(requestUrl);
        return h != null && !h.equals(manifestHost);
    }

    public static boolean isReferer(String name) {
        return name != null && name.trim().equalsIgnoreCase("Referer");
    }

    /** 拷贝一份去掉 Referer 的头（其余头原样、原顺序）。 */
    public static Map<String, String> withoutReferer(Map<String, String> headers) {
        Map<String, String> out = new LinkedHashMap<>();
        if (headers == null) return out;
        for (Map.Entry<String, String> e : headers.entrySet()) {
            if (isReferer(e.getKey())) continue;
            out.put(e.getKey(), e.getValue());
        }
        return out;
    }

    /** 手工取主机（不用 URI 解析，分片地址里的非法字符不影响）：协议://[用户@]主机[:端口][/?#…] → 小写主机。 */
    static String host(String url) {
        if (url == null) return null;
        int s = url.indexOf("://");
        if (s <= 0) return null;
        int start = s + 3;
        int end = url.length();
        for (int i = start; i < url.length(); i++) {
            char c = url.charAt(i);
            if (c == '/' || c == '?' || c == '#' || c == '\\') {
                end = i;
                break;
            }
        }
        String auth = url.substring(start, end);
        int at = auth.lastIndexOf('@');
        if (at >= 0) auth = auth.substring(at + 1);
        if (auth.startsWith("[")) {
            int rb = auth.indexOf(']');
            if (rb > 0) auth = auth.substring(0, rb + 1);
        } else {
            int colon = auth.indexOf(':');
            if (colon >= 0) auth = auth.substring(0, colon);
        }
        if (auth.isEmpty()) return null;
        return auth.toLowerCase(Locale.ROOT);
    }

    static String path(String url) {
        int s = url.indexOf("://");
        if (s <= 0) return null;
        int slash = url.indexOf('/', s + 3);
        if (slash < 0) return "";
        int end = url.length();
        int q = url.indexOf('?', slash);
        if (q >= 0) end = q;
        int h = url.indexOf('#', slash);
        if (h >= 0 && h < end) end = h;
        return url.substring(slash, end);
    }
}
