# 审计第二批修复包（2026-12-08，待 Liu 审阅，未提交/未构建）

基线：手机主线 1.10.47（main `edecb95`）→ 暂定 **1.10.48**；电视 push 线 1.8.53（leanback-push `5541f5c`）→ 暂定 **1.8.54**。
版本号待第一批（1.10.47/1.8.53）实机验收后再定，本包只是先备好审阅；签名不动（build.gradle 只改 versionName）。
两套完整文件在 `手机主线-1.10.48/`、`电视push线-1.8.54/`，各自含 `fix.diff`（相对基线，可直接 patch 回基线逐字节复现包内文件）。
本批 7 条：P1-2/3/4/6/7/8/9。P1-15 签名、P1-16 AVIF 已核实为本地 debug 产物假象，不在本批；第一批 9 条未重复。

共享文件两树现状：`ParseJob`、`ExoMediaSourceFactory`、`ProxyRedirectInterceptor` 两树逐字节相同，改后仍相同；
`HttpEpisodeResolver`、`VodPlaybackController` 两树原本就有既有分叉（注释/子页逻辑等），本批对两树施加同一组锚点修改，未顺手对齐既有分叉。

## 逐条说明

- **P1-2 手机 PROBE_JS 缺 segOf/SEG（仅手机 WebPlayActivity）**：根因是 gz360 分段逻辑只同步到了电视，手机
  `__museDivEps` 要求按钮号从 1 连续，非第一分段（PC 布局、如 251–300 号按钮）直接判空、只能单集推送。
  修法：把电视版 `segOf` 定义、`SEG` 校验与 SEG 全集收表块**原样**移植进手机 PROBE_JS（与电视文本逐字节一致，
  已比对），插入点与电视相同（`var nums=[]` 前、`cn` 连续性检查处、`if(hit)` 前）。手机移动布局原本就能收全集，
  本条只补 PC 布局非第一分段。范围限制：电视版候选面板选择还有「跳广告/推荐候选、同数时优先可见」一小段
  （gz360 patch 1），手机版没有——那是电视 PC 布局选错隐藏侧栏的问题，手机未复现，本批未带，避免扩大面；
  如手机切 PC UA 后也选错面板，再单独同步。CLEAN_JS 未动（手机括号嵌套保持原样）。

- **P1-3 销毁后 evaluateJavascript 回调（两端 WebPlayActivity）**：审计列 3 处/端，复核后真正暴露 2 处/端：
  ① `checkJumpPage` 的 3 秒匿名 `postDelayed` 复核——`onDestroy` 撤不掉，销毁后进来直接对已 destroy 的
  WebView 调 `evaluateJavascript`；② `evaluate()` 规则脚本递归链——回调在退出后到达会发下一段脚本。
  两处入口加 `isFinishing() || isDestroyed()` 守卫（`evaluate` 另查 `mBinding.web` 非空）。
  第 3 处「新窗口劫持后 600ms 补点」同样补一行同口径守卫（Liu 审包指出：匿名任务 onDestroy
  撤不掉，`loadUrl("about:blank")` 导航未必已提交，不能靠 getUrl 比对兜底——原推理未证实，
  已撤）。正常路径（未退出）行为不变。

- **P1-4 mBlockedHosts 并发写（两端 WebPlayActivity）**：普通 `HashSet` 在 `shouldInterceptRequest`
  多网络线程并发 `add`，扩容时可损坏结构。改 `ConcurrentHashMap.newKeySet()`，只作日志去重，语义不变。

- **P1-6 跨站重定向泄漏 Cookie/配置头（三处，两端）**：本站凭据是字面 header（CookieSync 注入的 Cookie、
  ResponseInterceptor 按 host 注入的配置头、蜘蛛 token 头），OkHttp 原生只清 Authorization 不够。
  ① `ProxyRedirectInterceptor.redirect()`：跨源（scheme/host/port 任一变化）时只保留白名单头
  （UA/Accept*/Range/If-*/Cache-Control/X-Requested-With/Content-* 等与身份无关的），
  Cookie/Authorization/Origin/配置头/自定义头全清；② `HttpEpisodeResolver.get()/head()` 与
  ③ `VodPlaybackController.probeGet()/probeHead()` 手动跟随是 **host 口径+降级**，与拦截器的
  三轴（scheme/host/port）判定不同：只比 host 是否变化（同 host 换端口/升 https 不清，
  https→http 降级清），头集合已知、只清 Cookie/Authorization/Proxy-Authorization/Origin、
  Referer 削 origin，其余头保留（影响可忽略：同 host 换端口仍是同一站）。**Referer 取舍（与审计「一并清」不同，请 Liu 定夺）**：跨 host 不全清，
  只削到源站 origin（`https://host/`，浏览器 strict-origin-when-cross-origin 同款）——CDN 防盗链多按 host 判，
  全清容易把「跳 CDN 播放」打挂；削到 origin 后完整播放页地址不再泄给第三方。https→http 降级则连 Referer 一并清。
  子域名同样按跨 host 处理（字面 Cookie 无法区分 host-only 与 domain cookie，宁可清掉；www→cdn 子域靠登录
  Cookie 的站会受影响，属已知取舍）。同 host/同源跳转请求头原样不变。**配置头重注入已修**
  （Liu 审包指出）：ResponseInterceptor 是网络拦截器、每跳重跑，配置 host 写裸域（如
  `example.com`）时 `containOrMatch` 是 contains 匹配、会命中 `cdn.example.com`，原会在下一跳把
  刚清掉的配置头重新注入。修法：跨 host 时源 host 记进 Request tag（拦截器路径，多跳累积）
  或 `X-Muse-Redirect-From` 头（手动跟随路径，网络层摘除不外发）；ResponseInterceptor 跳过
  同时匹配任一源 host 的配置条目，只匹配目标 host 的配置（目标站自己的）照常注入。
  新增文件 `catvod/.../net/RedirectFrom.java`，ResponseInterceptor 两树同改。

- **P1-7 短直链被丢弃（两端 ParseJob，文件相同）**：`checkResult` 原判据 `url.length() > 40`，
  `https://a.b/c.m3u8` 这类短直链被当解析失败，长垃圾串反而放行。改按 URL 形状判（新 `directUrl()`）：
  http/https（另含 rtmp/rtsp 直播源）+ 带点域名/IP/localhost/IPv6 字面量（`[::1]`、
  `[2001:db8::1]:8080`，Liu 审包指出原判据会误拒，已放行合法形状）+ 非空路径、无空白引号尖括号；
  协议相对 `//host/path` 补 `https:`。与审计建议的偏差：① 多收了 rtmp/rtsp（旧长度判据下长 rtmp 串本来能过，
  不收等于回归）；② magnet:/ftp: 等非 http 长串旧判据能过、新判据拒收保留——已核：壳子内
  HttpEpisodeResolver 本就主动剔除 magnet 候选，解析结果下游播放器无 magnet/ftp 播放路径，
  无源靠解析接口回这类地址播放；拒收只会让它报解析失败而非误播。`fatal=false`（superParse 并行分支）静默丢弃的语义不变，只是判据换了。

- **P1-8 Exo 共享可变请求头（两端 ExoMediaSourceFactory，文件相同）**：原实现在 `createMediaSource` 里改
  共享 Factory 的默认头、`nbManifestHost` 是共享字段 DataSource 创建时才读，同一实例连续建源
  （切集/retryDecode/预加载交接）时旧集残留分片请求会带新集的头。改每次建源建独立
  `OkHttpDataSource.Factory` 并冻结本集头副本与 NB 主机（照 `ExoDiskPreload` 经
  `createUpstreamDataSourceFactory(headers)` 的现成做法），共享字段全部删除；缓存仍是全局 SimpleCache 不变。
  单集正常播放行为不变（同样的头、同样的缓存、同样的 NB 分流规则，只是头绑在源上不再绑在共享 Factory 上）。
  构造器里的 `defaultMediaSourceFactory` 现在只供 `getSupportedTypes()` 查询、不带任何一集的头。

- **P1-9 API_CLOSED 瞬时失败永久禁用 L0（两端 HttpEpisodeResolver）**：原静态 Set 一次失败整会话跳过
  MacCMS Provide 快路径。改带到期时刻的表：只有确证关闭才记永久（本会话）——404/410、或 200 且回
  JSON 对象（以 `{` 开头）却无可用集表；瞬时失败（超时/异常 -1、5xx、429、403、200 空体、
  回 `[]` 等非对象、回 HTML 验证页）只冷却 5 分钟（200 回 `[]` 走冷却不是永久关闭，Liu 审包确认），
  到期自动重试，成功即清标记。进程重启即清（仍是静态表）。日志区分 `api closed` 与 `api cooldown`。
  范围仍是单站单剧（origin+vid），不影响其他剧。

## 实机清单

1. 手机浏览器切 PC 布局（或 gz360 类分段站）：长剧选到非第一分段（如海贼王第 276 集）点推，应收全集表且
   落在当前集；第一分段、移动布局、普通选集站推送照旧。
2. 两端浏览器：进跳转页 3 秒内按返回、弹窗劫持拦截后立刻退出、规则脚本站加载中退出——不闪退。
3. 跨站重定向：带 Cookie 的站跳 CDN/第三方能播（防盗链按 host 的站）；解析接口/蜘蛛带自定义头且跨域
   重定向的源重点看（白名单会清掉自定义头，若有源靠它在目标域鉴权会挂，需回报站名再议）；
   同站内跳转、登录态站照旧。
4. 解析：短直链解析结果能播；解析接口回错误文案时仍报解析失败、不误播。
5. Exo 连续切集（不同站 Referer/Cookie 不同）、NB 与非 NB 交替、预加载交接：不串头、不 403；
   单集播放/拖动/缓存照旧。
6. L0：Provide API 临时 500/超时后等 5 分钟再选集，应恢复走 L0（日志 `api cooldown` 后 `api open`）；
   API 真关闭的站仍只试一次（日志 `api closed`）。
7. 回归：第一批 9 条、翻译、选集、推送照旧。

## 校验（沙箱内，不等于云端编译/实机）

- 手机 PROBE_JS 抽出后 `node --check` 通过；移植的 segOf/SEG 三块与电视版逐字节一致；
  segOf 分段逻辑样例 9/9（1181 集非第一分段/第一分段/末段、无标签、按钮不满段、标签冲突、链断裂、
  单分段、en-dash 标签）。电视 PROBE_JS 未改（与基线逐字节相同）；手机 diff 只有 4 个 hunk，CLEAN_JS 未动。
- 全部改动文件字符串字面量逐行闭合检查通过（2026-12-05 教训）；除 WebPlayActivity 外 Java 语法解析
  （javalang）通过——WebPlayActivity 基线本身就过不了 javalang（既有），非本批引入。
- ParseJob `directUrl` 样例 31/31（短直链/短链/IP/localhost/IPv6 字面量/协议相对/rtmp 放行；空/错误文案/长垃圾/
  JSON 残片/无路径/无点域名/含空格引号/ftp/magnet/坏端口/坏 IPv6 拒绝），JDK 17 编译运行。
- ProxyRedirectInterceptor 用最小 OkHttp 桩编译真文件 + 行为样例 15/15（跨 host 清 Cookie/Auth/配置头/
  Origin、Referer 削 origin、UA/Range 保留、同 host 全保留、子域清 Cookie、降级清 Referer、换端口清 Cookie）。
- 两套 `fix.diff` 打回基线逐字节复现包内文件。
