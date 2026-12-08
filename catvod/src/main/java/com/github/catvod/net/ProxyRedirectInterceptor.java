package com.github.catvod.net;

import androidx.annotation.NonNull;

import java.io.IOException;
import java.net.ProtocolException;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import okhttp3.HttpUrl;
import okhttp3.Interceptor;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

final class ProxyRedirectInterceptor implements Interceptor {

    /**
     * 审计 P1-6：跨源（scheme/host/port 任一变化）重定向时允许保留的请求头白名单。
     * 本站凭据是以字面 header 挂在请求上的（CookieSyncInterceptor 注入的 Cookie、
     * ResponseInterceptor 按 host 注入的配置头、蜘蛛自带的 token 类头），OkHttp 原生只清
     * Authorization 的假设在这里不成立；配置头名字不可枚举，故跨源只留与身份无关的头，
     * 其余（Cookie/Authorization/Origin/配置头/自定义头）一律去掉。Referer 单独处理：
     * 跨源只留源站 origin（防盗链多按 host 判），https→http 降级直接去掉。
     * 同源重定向不走这里，请求头原样保留。
     */
    private static final Set<String> CROSS_ORIGIN_KEEP = new HashSet<>();
    static {
        for (String name : new String[]{
                "User-Agent", "Accept", "Accept-Language", "Accept-Encoding", "Accept-Charset",
                "Range", "If-Range", "If-Modified-Since", "If-None-Match", "If-Match", "If-Unmodified-Since",
                "Cache-Control", "Pragma", "X-Requested-With", "DNT", "Priority",
                "Content-Type", "Content-Length", "Transfer-Encoding"}) {
            CROSS_ORIGIN_KEEP.add(name.toLowerCase(Locale.ROOT));
        }
    }

    private final OkProxySelector selector;

    ProxyRedirectInterceptor(OkProxySelector selector) {
        this.selector = selector;
    }

    @NonNull
    @Override
    public Response intercept(@NonNull Chain chain) throws IOException {
        Request request = chain.request();
        OkProxySelector.Policy previousPolicy = null;
        Response previousResponse = null;
        int followUpCount = 0;
        while (true) {
            OkProxySelector.Policy policy = null;
            Chain routed = chain;
            if (chain.getProxy() == null && chain.getProxySelector() == selector) {
                policy = selector.policy(request.url().uri(), previousPolicy);
                if (previousPolicy != null && !policy.sharesProxyCredentials(previousPolicy)) request = request.newBuilder().removeHeader("Proxy-Authorization").build();
                request = request.newBuilder().tag(OkProxySelector.Policy.class, policy).build();
                routed = chain.withProxySelector(policy);
            }
            Response response = routed.proceed(request);
            for (Response prior = response.priorResponse(); prior != null; prior = prior.priorResponse()) followUpCount++;
            response = withPriorResponse(response, previousResponse);
            if (followUpCount > 20) {
                response.close();
                throw new ProtocolException("Too many follow-up requests: " + followUpCount);
            }
            Request followUp = redirect(response, chain.getFollowSslRedirects());
            if (followUp == null) return response;
            RequestBody body = followUp.body();
            if (body != null && body.isOneShot()) return response;
            response.close();
            if (++followUpCount > 20) throw new ProtocolException("Too many follow-up requests: " + followUpCount);
            previousResponse = response.newBuilder().body(ResponseBody.EMPTY).build();
            previousPolicy = policy;
            request = followUp;
        }
    }

    private Response withPriorResponse(Response response, Response previous) {
        if (previous == null) return response;
        Response prior = response.priorResponse();
        return response.newBuilder().priorResponse(prior == null ? previous : withPriorResponse(prior, previous)).build();
    }

    private Request redirect(Response response, boolean followSslRedirects) {
        int code = response.code();
        if (code != 300 && code != 301 && code != 302 && code != 303 && code != 307 && code != 308) return null;
        String location = response.header("Location");
        if (location == null) return null;
        HttpUrl source = response.request().url();
        HttpUrl target = source.resolve(location);
        if (target == null || !source.scheme().equals(target.scheme()) && !followSslRedirects) return null;
        Request.Builder builder = response.request().newBuilder();
        String method = response.request().method();
        if (!"GET".equals(method) && !"HEAD".equals(method)) {
            if (redirectsToGet(method, code)) {
                builder.method("GET", null).removeHeader("Transfer-Encoding").removeHeader("Content-Length").removeHeader("Content-Type");
            } else {
                builder.method(method, response.request().body());
            }
        }
        if (!source.scheme().equals(target.scheme()) || !source.host().equals(target.host()) || source.port() != target.port()) {
            stripCrossOriginHeaders(builder, response.request(), source, target);
        }
        return builder.url(target).build();
    }

    /** 跨源跳转：只保留白名单头；Referer 削到 origin（降级去掉），其余身份/配置头全清。 */
    private void stripCrossOriginHeaders(Request.Builder builder, Request request, HttpUrl source, HttpUrl target) {
        boolean downgrade = "https".equals(source.scheme()) && "http".equals(target.scheme());
        for (String name : request.headers().names()) {
            String lower = name.toLowerCase(Locale.ROOT);
            if (lower.equals("referer")) {
                String origin = downgrade ? null : originOf(request.header(name));
                if (origin == null) builder.removeHeader(name);
                else builder.header(name, origin);
            } else if (!CROSS_ORIGIN_KEEP.contains(lower)) {
                builder.removeHeader(name);
            }
        }
        // 防配置头重注入：ResponseInterceptor 是网络拦截器、每跳重跑，配置 host 写裸域时
        // containOrMatch 的 contains 匹配会命中下一跳子域，把刚清掉的配置头重新注入。
        // 源 host 记进 Request tag（多跳累积、不外发），网络层跳过同时匹配任一源 host
        // 的配置条目；只匹配目标 host 的配置条目（目标站自己的）仍正常注入。
        if (!source.host().equals(target.host())) {
            RedirectFrom from = request.tag(RedirectFrom.class);
            if (from == null) from = new RedirectFrom(source.host());
            else if (!from.hosts.contains(source.host())) from.hosts.add(source.host());
            builder.tag(RedirectFrom.class, from);
        }
    }

    /** Referer 削到 origin：scheme://host[:port]/；解析不了返回 null（调用方去掉该头）。 */
    private String originOf(String referer) {
        if (referer == null) return null;
        HttpUrl url = HttpUrl.parse(referer);
        if (url == null) return null;
        return url.scheme() + "://" + url.host()
                + (url.port() == HttpUrl.defaultPort(url.scheme()) ? "" : ":" + url.port()) + "/";
    }

    private boolean redirectsToGet(String method, int code) {
        if (code == 303) return !"PROPFIND".equals(method);
        if (code == 307 || code == 308) return false;
        return !"PROPFIND".equals(method) && !"QUERY".equals(method);
    }
}
