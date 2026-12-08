package com.github.catvod.net.interceptor;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.github.catvod.bean.Header;
import com.github.catvod.net.RedirectFrom;
import com.github.catvod.utils.Json;
import com.github.catvod.utils.Util;
import com.google.common.net.HttpHeaders;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;

import okhttp3.Interceptor;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.BufferedSource;
import okio.Okio;

public class ResponseInterceptor implements Interceptor {

    private final List<Header> headers;
    private final ConcurrentHashMap<String, String> redirectMap;

    public ResponseInterceptor() {
        headers = new CopyOnWriteArrayList<>();
        redirectMap = new ConcurrentHashMap<>();
    }

    public void addAll(List<Header> items) {
        headers.addAll(items);
    }

    public void clear() {
        headers.clear();
        redirectMap.clear();
    }

    @NonNull
    @Override
    public Response intercept(@NonNull Chain chain) throws IOException {
        Request request = check(chain.request());
        Response response = chain.proceed(request);
        String encoding = response.header(HttpHeaders.CONTENT_ENCODING);
        if ("deflate".equalsIgnoreCase(encoding)) return deflate(response);
        if (response.code() == 406 && redirectMap.containsKey(request.url().toString())) return redirect(request, response);
        if (response.code() == 302 && response.header(HttpHeaders.LOCATION) != null) redirectMap.put(response.header(HttpHeaders.LOCATION), request.url().toString());
        return response;
    }

    private Request check(Request request) {
        String host = request.url().host();
        Request.Builder builder = request.newBuilder();
        // 审计 P1-6：跨 host 重定向的下一跳带 X-Muse-Redirect-From=<源 host> 标记。
        // 配置 host 写裸域时 containOrMatch 是 contains 匹配（如 example.com 命中
        // cdn.example.com），不拦的话刚在重定向处清掉的配置头会在这里被重新注入。
        // 故同时匹配源 host 的配置条目本跳不注入；只匹配目标 host 的（目标站自己的
        // 配置）照常注入。标记摘除，不外发到服务器。
        String redirectFrom = request.header("X-Muse-Redirect-From");
        if (redirectFrom != null) builder.removeHeader("X-Muse-Redirect-From");
        RedirectFrom tag = request.tag(RedirectFrom.class);
        for (Header item : headers) {
            if (!Util.containOrMatch(host, item.getHost())) continue;
            if (tag != null) {
                boolean fromMatch = false;
                for (String from : tag.hosts) if (Util.containOrMatch(from, item.getHost())) { fromMatch = true; break; }
                if (fromMatch) continue;
            }
            if (redirectFrom != null) {
                boolean fromMatch = false;
                for (String from : redirectFrom.split(",")) if (Util.containOrMatch(from.trim(), item.getHost())) { fromMatch = true; break; }
                if (fromMatch) continue;
            }
            Json.toMap(item.getHeader()).forEach(builder::header);
        }
        return builder.build();
    }

    private Response redirect(Request request, Response response) {
        return new Response.Builder().request(request).protocol(response.protocol()).code(302).message("Found").header(HttpHeaders.LOCATION, redirectMap.get(request.url().toString())).build();
    }

    private Response deflate(Response response) {
        InputStream is = new InflaterInputStream(response.body().byteStream(), new Inflater(true));
        return response.newBuilder().headers(response.headers()).body(getBody(response, is)).build();
    }

    private ResponseBody getBody(Response response, InputStream is) {
        return new ResponseBody() {
            @Nullable
            @Override
            public MediaType contentType() {
                return response.body().contentType();
            }

            @Override
            public long contentLength() {
                return -1;
            }

            @NonNull
            @Override
            public BufferedSource source() {
                return Okio.buffer(Okio.source(is));
            }
        };
    }
}
