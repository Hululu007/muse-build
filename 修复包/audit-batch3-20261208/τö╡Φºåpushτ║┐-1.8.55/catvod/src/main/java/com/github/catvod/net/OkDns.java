package com.github.catvod.net;

import androidx.annotation.NonNull;

import com.github.catvod.bean.Doh;
import com.github.catvod.utils.Util;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import okhttp3.Dns;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.dnsoverhttps.DnsOverHttps;

public class OkDns implements Dns {

    private final ConcurrentHashMap<String, String> map;
    private volatile Supplier<Doh> supplier;
    private volatile DnsOverHttps doh;

    public OkDns() {
        this.map = new ConcurrentHashMap<>();
    }

    public synchronized void setDoh(Doh item) {
        HttpUrl url = HttpUrl.parse(item.getUrl());
        // 审计 P2-16：DoH 查询走应用代理。此前裸 new OkHttpClient() 不带 proxySelector，
        // 配了代理时 DoH 仍直连、与普通请求分流不一致。不用 OkHttp.client().newBuilder() 衍生：
        // 衍生会继承 dns=OkDns 自身（DoH 服务器域名解析递归回 lookup()）、Cookie/配置头拦截器，
        // 以及全局信任证书（DoH 的 TLS 反而从系统校验降级）。只借代理两件套，
        // 其余保持系统默认（Dns.SYSTEM 解析 DoH 服务器、系统证书校验、默认超时）。
        // 注：代理规则按 host 匹配，DoH 域名命中规则或系统代理时才走代理，与普通请求同口径。
        OkHttpClient client = new OkHttpClient.Builder().proxySelector(OkHttp.selector()).proxyAuthenticator(OkHttp.authenticator()).build();
        this.doh = url == null ? null : new DnsOverHttps.Builder().client(client).url(url).bootstrapDnsHosts(item.getHosts()).build();
        this.supplier = null;
    }

    public synchronized void setDoh(Supplier<Doh> supplier) {
        this.supplier = supplier;
    }

    public void clear() {
        map.clear();
    }

    public void addAll(List<String> hosts) {
        map.putAll(hosts.stream().filter(Objects::nonNull).map(host -> host.split("=", 2)).filter(splits -> splits.length == 2).collect(Collectors.toMap(s -> s[0].trim(), s -> s[1].trim(), (oldHost, newHost) -> newHost)));
    }

    private String get(String hostname) {
        String target = map.get(hostname);
        if (target != null) return target;
        for (Map.Entry<String, String> entry : map.entrySet()) if (Util.containOrMatch(hostname, entry.getKey())) return entry.getValue();
        return hostname;
    }

    @NonNull
    @Override
    public List<InetAddress> lookup(@NonNull String hostname) throws UnknownHostException {
        Supplier<Doh> supplier = this.supplier;
        if (supplier != null) initDoh(supplier);
        return (doh != null ? doh : Dns.SYSTEM).lookup(get(hostname));
    }

    private synchronized void initDoh(Supplier<Doh> supplier) {
        if (supplier != this.supplier) return;
        setDoh(supplier.get());
    }
}
