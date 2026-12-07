# 六类 + H 修法冲突分析（2026-12-04 晚，stage2/m_final.java / t_final.java）

基线：手机 main 19b716e（1.10.28）、电视 leanback-push 1635f5d（1.8.26）的 WebPlayActivity。
改动全部在 PROBE_JS（A/C/D/E/F/F'/A2/A2b）+ CLICK_MARK_JS 末尾追加一段（H）+ ClickMarkBridge 一个分支 + 一个新方法 onJsHlsSniff（H）。

| 组合 | 可能的冲突 | 结论 / 处理 |
|---|---|---|
| A vs A2 | 同一页既有 `<video>` 多 `<source>` 又有脚本档位数组，可能重复收档 | 在 `__museKvsDecl` 里严格按顺序取：KVS flashvars → A（`<source>`）→ A2（脚本数组），前一类收到 ≥1 档就不跑后一类；同一 kvsAll 不会混两种来源。A2 只在 KVS/A 都空时生效。 |
| A2 vs mediaDefinitions（Pornhub 系） | 脚本扫描误把 mediaDefinitions 当档位 | A2 只认键名 `src/file/url`（前面是 `{`、`,`、空白），`"videoUrl"` 不命中；且 Pornhub 走 mediaDefDefault/hlsDefs 在先。静态回归 pornhub 两页旧=新。 |
| A2 vs 广告配置数组 | VAST/广告 `{src:'ad.mp4'}` 被当档 | 要求每个对象同时有清晰度键（size/label/res/quality/height）且连续成组 ≥2 档、档名互不相同；广告配置一般无清晰度键。仍属理论风险，实站回归未见。 |
| A2b（setVideoHLS）vs 嗅流 | XVIDEOS 声明主清单与嗅到的变体清单不同 | 声明主清单进 mainStream + declMaster，PushMultiRes 按既有逻辑以主清单为准（多码率交给原生播放器选）；嗅流只是后备。 |
| C vs 嗅流 / H | iframe 播放器网页被嗅成流 | C 只改探针 perfM3u8：iframe/navigation 条目只取参数里的 m3u8。H 只认 fetch/XHR 响应头 mpegurl（或 XHR 文本以 #EXTM3U 开头），HTML 文档不会命中。C'（Java 嗅流跳过 Accept:text/html）仍未做，非必需。 |
| D vs 原有推荐区/广告判定 | 去掉 no-/not- 前缀后某些站的真推荐区不再被识别 | 只去掉以 no-/not-/non-/without- 开头的整个词，`recommend`、`related` 等正向词不受影响；静态回归全部旧=新。 |
| E vs 广告判定 | 正片地址判定放过真广告 | 只在主视频当前地址 **正是网页自己声明的正片源**（自带 `<source>` 或 KVS/A/A2 档位）时才不算广告；贴片广告地址不在声明里，判定不变。 |
| F vs gzbzj / 麦田 NB 1:1 | 推荐面板规则误删真线路 | F 只在 **读不出本页视频 id**（`__museOwnV` 为空）时生效；gzbzj、麦田、zxzj、wdbay 都读得出 id，走原 round-2 规则。静态回归这些页旧=新（麦田 8179/8179 不变）。 |
| F vs 吃瓜系多视频/子帖表 | 子帖表（指向别的文章页）被当推荐丢掉 | 子帖表走 subEps 路径，不经 scanGenPanel；F 只拦 scanGenPanel 的 tab 面板。静态回归 51cg1×5、chigua×3、hl365×2、heiliao×2 旧=新。 |
| F vs 当前集是非链接的剧集面板 | 一个面板里全是别的集链接、当前集写成 `<span>`/无 href 且无 active 类 → 会被当推荐丢掉 | 已加保护：面板里任何一项是 active/self/data-id/data-path/无 href，都不判推荐。剩余风险：当前集既不是链接又没有 active 标记的站（未见实例）。 |
| F vs F'（新增：无 tab 的选集列表，已落改 m_final） | 肉视频短剧 6 集列表 | 短剧列表不在 tab 里，原探针根本不收（旧=无线路）。F' 只在没收到任何线路、读不出本页 id 时才找：同一父容器里 ≥2 个「第N集」链接、全部同 URL 模板、集号不重复、**其中一条就是本页**（或 aria-current=page）→ 一条线「选集」。与 F 正好互斥（F 要求无一条指向本页）。只做手机：电视没有「分集网页地址→流」的解析器（无 BrowserResolve），推过去非当前集放不了，所以电视短剧维持单片推送（靠 H 嗅流）。 |
| H vs 广告 m3u8 | 贴片/VAST 的无后缀 HLS 被记成流 | H 报来的地址同样过 `mPushAdSrcs`（探针广告流黑名单）；且只认同站（报告页与当前页同站）文档报的。VAST 广告一般是 .mp4 直链，本来走后缀嗅流。点推时 playNative 仍按「探针主片 > 嗅流」顺序取流。 |
| H vs 吃瓜系性能 | fetch/XHR 包装拖慢页面 | 包装只加一个 then 回调（只读响应头）/一个 readystatechange 监听；fetch 不读响应体；XHR 只在响应头不是 json/html/js/css/xml/图片/音视频 且是文本时看前 7 个字符；每页最多上报 6 条。不读大响应体、不改请求。 |
| H vs 已有后缀嗅流 | 同一流报两次 | 地址带 .m3u8/.mp4 的 JS 不报（Java 后缀嗅流已覆盖）；Java 侧 `url.equals(mPushLastSniff)` 去重。 |
| H vs 原生播放器 | 无后缀地址 ExoPlayer 按渐进式打开失败 | 既有机制：ExoPlayerEngine.handleError 对 PARSING_CONTAINER_UNSUPPORTED/MALFORMED/IO_UNSPECIFIED 调 retryFormat → 改按 M3U8 重来（ExoUtil.getMimeType）。所以不需另加提示，代价是起播多一次失败重试（约一次请求）。需实机确认。 |
| H vs 分片 `.png` 后缀 | HLS 分片叫 C-000.png | 完整 GET 返回裸 TS（0x47 开头）；ExoPlayer HLS 按内容嗅探容器，应能播。需实机确认。 |
