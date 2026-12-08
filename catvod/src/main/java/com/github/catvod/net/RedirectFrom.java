package com.github.catvod.net;

import java.util.ArrayList;
import java.util.List;

/**
 * 审计 P1-6：跨 host 重定向链的源 host 记录（挂在 Request tag 上，不外发）。
 * ResponseInterceptor 据此跳过同时匹配任一源 host 的配置头注入，防止配置 host
 * 写裸域时 contains 匹配在下一跳把刚清掉的配置头重新注入。手动跟随路径
 * （HttpEpisodeResolver/VodPlaybackController）用 X-Muse-Redirect-From 头传递
 * 同样信息（逗号分隔多跳源 host），网络层摘除该头。
 */
public final class RedirectFrom {

    public final List<String> hosts = new ArrayList<>();

    public RedirectFrom(String host) {
        if (host != null && !host.isEmpty()) hosts.add(host);
    }
}
