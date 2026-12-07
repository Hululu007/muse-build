# x99dh 导航站 · 推送适配全站分析（2026-12-04 晚）

现行代码：手机 main 1.10.28（x99/m2.java），电视 leanback-push 1.8.26（x99/t2.java）；两边 PROBE_JS 逻辑相同（=push 1.9.15 探针）。
方法：无头 Chrome（requests 代理 + 镜像站 `x-index-auth=authed` cookie），手机视口 412x860，注入 CLEAN_JS + PROBE_JS，模拟点播放器 + play()，记录 video/source/iframe、探针 JSON、网络里的 m3u8/mp4（按 Java isPushStreamUrl 口径算“嗅到”，并按内置广告域拦截）。按 updatePushButton() 规则推算“是否亮钮”。
电视：实站逐个只跑了手机视口；电视探针在 23 个静态页上与手机输出一致（见 stage/reg_static.txt），修法两边同改。电视实站需 Liu 实机确认。
原始数据：sv/m_hh_0*.jsonl、sv/m_rr_0*.jsonl（旧探针），sv/new_a.jsonl、sv/new_b.jsonl（新探针）。

总数：33 个入口，其中 6 个非视频站，视频站 27 个（LissAV 两个入口都算）。

## 一、正常（现行代码已能推送，12 个）

| 站 | 落地域名 / 测试页 | 类型 | 探针结果（手机） | 备注 |
|---|---|---|---|---|
| MissAV | www.missav321.net/cn/fns-281 | 单片 HLS 主清单 | 亮；mainStream=…/playlist.m3u8，declMaster 有 | 多码率走 PushMultiRes |
| LissAV | huangguo04.net/asian/zh-CN/video/cid/mrec-016 | 单片 HLS（MSE blob） | 亮；嗅到 …/720p/video.m3u8 | 目录名规律可试上级主清单 |
| Jable | jable02.net/videos/vdd-211/ | 单片 HLS（blob） | 亮；嗅到 hls m3u8 | 站方只有一档 |
| xhamster | zh.xhamster02.net/videos/towel-slip-…-xhGzvM1 | HLS 主清单多码率（blob） | 亮；嗅到 multi=144p…主清单 | 多清晰度 OK |
| 肉视频（rou66.net 镜像） | rou66.net/v/cmx4wv0v80000s6uod3bwzlia | HLS（shaka blob） | 亮；perf/嗅到 …/720p/video.m3u8 | 正牌 rou.video 见问题类 G |
| 大哥视频 | dage.one/play/728067.html | HLS（artplayer blob） | 亮；mainStream=…/index.m3u8 | |
| Pornhub | cn.pornhub6.com/view_video.php?viewkey=ph6388dd35a60d2 | mediaDefinitions 多档 HLS | 亮；hlsDefs 4 | 多清晰度 OK |
| avjoy | cn.avjoy.ws/video/1665/ | 单 mp4 | 亮；…/1665_720p.mp4 | |
| 亚洲素人 | 591av.ws/v/5wdzni/ | HLS（blob） | 亮；…/32994.m3u8 | |
| YesPorn | cn.yesporn.ws/video/75646/… | KVS get_file 多档 | 亮；kvsAll 3 档 | 多清晰度 OK |
| 爱漫岛 | www.amdcomic.art/vodplay-54368-1-1.html | MacCMS 多集（动漫） | 亮；线路1 131 集 | 是视频站 |
| ptt6 | ptt6.com/692158 | video-js HLS | 亮；…/index.m3u8 | |

## 二、有问题（15 个）

| 站 | 落地 / 测试页 | 类型 | 现行探针 | 问题与原因 | 修法（类） | 修后（无头） |
|---|---|---|---|---|---|---|
| Hanime | www.hanime19.net/watch?v=409582 | `<video>` 里 3 个 `<source size=720/480/1080>` mp4 | 亮；只取 1080 一档，kvsAll 0 | 网页自带多 `<source>` 不当作多清晰度 | A | kvsAll 720/480/1080 → 3 条档位线路 ✔ |
| Xanimu | xanimu.ws/zh-CN/26024-…/ | `<source title=high/low>` mp4 | **不亮**（mainPlayer 0） | 同上 + 主播放器未认出 | A | 亮；high/low 2 档，默认 high（网页第一个）✔ |
| OKXXX | okav.art/video/811002/ | video-js `<source label=Auto/360p/480p/720p>`（KVS） | 亮（靠嗅流）；mainStream 空，正片被当广告 | ①多 source 未收；②adPlaying 误判：时间轴「js-skip-to」链接和 kt-player 包裹层类名「vast_winding」被当成跳过广告/VAST 层 | A + E | mainStream=720p，kvs 3 档 ✔ |
| CartoonPorno | www.cartoonporno.vip/v/96697/…?hl=zh | video-js 单 mp4 | **不亮**；正片进了 adSrcs | 祖先类名「no-sidebar」被 inRecCtx 当成 sidebar（推荐区） | D | 亮（主播放器 + 嗅到 mp4）✔ |
| CableAV | cableav.men/v/178051 | 同源 iframe 播放器 player?video=/play/…m3u8 | 亮，但 mainStream=**播放器网页地址** | perfM3u8 把「参数里带 .m3u8 的 iframe 文档」当流 → 推给原生的是 HTML | C | mainStream=cableav.men/play/mrds/204700.m3u8（直取 200，#EXTM3U）✔ |
| 好色TV | hsex02.net/video-1264540.htm | 跨域 iframe player.centercdn.top/player.html?video_url=…m3u8 | 亮，但推的是播放器网页 | 同上 | C | mainStream=hsex02.net/jmpres/…/index.m3u8 ✔ |
| 黄色仓库 | www.hsck01.net/index.php/vod/play/id/356296/sid/1/nid/1.html | 同上（MacCMS 单集） | 亮，但推的是播放器网页（Java 嗅流也会把该 iframe 文档记成流） | 同上 | C（+ 建议 Java C'） | mainStream=2609.lbsl2026.com/…/index.m3u8 ✔ |
| LissAV 国产区 | huangguo04.net/domestic/zh-CN/video/vid/eac8b72b7681c46d | 单片 HLS + 下方「视频推荐/片单推荐」卡 | 亮，但线路=「视频推荐 3 集 / 片单推荐 3 集」，全是别的视频 | 推荐卡被当成线路（gzbzj 同类，本站 URL 形如 /video/vid/<id>，探针读不出自身 id） | F（建议，未暂存） | 未修 |
| 18av | 18av1.net/zh/uncensored_content/60569/070825_01.html | 同源 iframe play.php，脚本里 `videoSources=[{src:…m3u8,size:720},{…size:1080}]`，点击后才建 `<video>` | 不亮（未点击前无 video） | 实机点播放后应能嗅到当前档 m3u8；多清晰度在脚本数组里，未收 | A2（建议，未暂存） | 未修；亮钮需实机 |
| XVIDEOS | www.xvideos02.cc/video.olukvdh359b/60080866/… | 脚本 setVideoHLS(hls.m3u8)/setVideoUrlHigh/Low | 无头不亮（没触发播放） | 实机播放后会嗅到 hls.m3u8（主清单）→ 应能亮且多码率；脚本声明未被探针读取 | A2 可兜底 | 需实机 |
| SuperPorn | cn.superporn.ws/video/unbridled-sex-on-board | video-js 单 `<source>` mp4，preload=none | 沙箱连不上（ERR_FAILED×3） | 结构上 vidSrc 能取到，预计正常 | — | 需实机 |
| 321AV | 321av.art/vodplay/272460-1-1.html | MacCMS + xplayer（url=base64 {"ss":[[0,"/cn/fntr-004"]]}，转 MissAV 系后端） | 不亮（单线单集，无头未加载播放器） | 依赖播放后嗅流；MissAV 系是普通 m3u8，预计能亮 | — | 需实机 |
| rouAV | rou123.ws/vodplay/8461-1-1.html | MacCMS + xplayer（{"ss":[[3,"/api/v/<id>"]]}，转 rou.video 后端） | 不亮 | 若走 rou.video 的 PNG 封装清单则同 G，推不了 | G | 需实机 |
| 肉视频（正牌 rou.video） | rou.video/v/cmx7v54k30004s6uywxfd7ewt | shaka + VAST，/api/hls/<id> → 302 → index.png | 不亮 | 清单与分片都包在 PNG（自定义块 roUd，deflate）里，无 .m3u8 后缀，不会被嗅；即使推过去 ExoPlayer 也播不了 | G（只能本地代理拆封，属逐站，不建议） | 不修 |
| 黄果短剧 | hgduanju1.net/video/17515/ | 短剧 SPA（data-web-play，集数走 /api/videos、播放走 POST /api/media/p…） | 沙箱超时 | 未测 | — | 需实机 |
| VJAV | vjav1.sbs（SPA） | — | 未找到视频页 | 未测 | — | 需实机 |

（上表 16 行 = 15 个入口 + 「肉视频正牌 rou.video」一行补充说明（肉视频入口本身已在“正常”里按 rou66 镜像计）。15 个里：确认有毛病 9 个（Hanime、Xanimu、OKXXX、CartoonPorno、CableAV、好色TV、黄色仓库、LissAV 国产区、18av），沙箱测不了/未测 6 个（XVIDEOS、SuperPorn、321AV、rouAV、黄果短剧、VJAV）。）

## 三、非视频站（不适用，6 个）
禁漫天堂 18comic19.net（漫画）、99漫画 wnacg03.net（漫画）、Hentai cn.acgmh.art（图库 /api/v2/galleries）、情色小说 99xs.sbs（小说）、成人影片数据库 javdb02.com（资料库）、奶豆Ai naidou.one（AI 图片 SPA）。

## 四、问题分类与结构化修法

| 类 | 现象 | 修法（全结构化，不认域名、不看像素） | 状态 | 覆盖站 |
|---|---|---|---|---|
| A | `<video>` 自带多个 `<source>`（size/label/res/data-quality/title，或地址里 NNNp）没当多清晰度 | 探针 __museKvsDecl 在 KVS 没取到时，收主视频的 `<source>` 当档位（去重，≥2 档才算），复用现有 kvsAll → buildKvsLines 档位线路，Java 不用改；无数字档（high/low）按网页顺序，默认网页第一个 | 已暂存 | Hanime、Xanimu、OKXXX |
| C | 「参数里带 .m3u8 的 iframe 播放器网页」被当流推出去 | perfM3u8 遇到 initiatorType=iframe/navigation 的条目，只取其参数里的 .m3u8 地址（按 iframe 地址解析成绝对地址），网页本身不当流 | 已暂存（JS） | CableAV、好色TV、黄色仓库 |
| C' | Java 嗅流同样把 iframe 文档（…player.html?video_url=…m3u8）记成 mPushLastSniff | shouldInterceptRequest 里，请求头 Accept 以 text/html 开头（文档/iframe 导航）的不记为嗅流 | 建议，未暂存 | 同上（兜底） |
| D | class/id 里带否定前缀（no-sidebar、no-ads…）被当成“推荐区/广告” | ctxStr / frameStream 的 cx 先去掉 no-/not-/non-/without- 开头的词再判断 | 已暂存 | CartoonPorno（Xanimu 主播放器也受益） |
| E | 正片在放却被判成广告在放（时间轴 skip-to、播放器状态类 vast_*） | adPlaying 开头：主视频当前地址正是网页自己声明的正片源（自带 `<source>` 或 KVS 档位）→ 不是广告 | 已暂存 | OKXXX |
| F | 推荐卡（指向别的视频页）被收成线路 | 线路里的链接全是“同模板、不同 id 的别的视频页”且没有一条指向本页 → 判为推荐列表，丢弃（gzbzj round-2 规则的推广：自身 id 读不出时用“同路径模板、末段 id 不同”） | 建议，未暂存（需再跑 gzbzj/mtyy/吃瓜系全回归） | LissAV 国产区 |
| A2 | 多清晰度只在脚本里声明（`{src:…,size:720}` 数组、setVideoUrlHigh/Low/HLS），包括同源 iframe 里 | 探针扫脚本（含同源 iframe 文档）里成组的 `{src|file:…m3u8/mp4, size|label|res:…}` 对象数组，≥2 档当档位，同 A 走 kvsAll | 建议，未暂存 | 18av、XVIDEOS（兜底） |
| G | 清单/分片加封装（PNG+自定义块），无媒体后缀 | 结构化通用办法不存在；只能本地代理拆封，属逐站补丁，不建议 | 不修 | 肉视频正牌 rou.video、rouAV（推测） |

另：“按内容识别无后缀 m3u8”（hook fetch/XHR 看到 #EXTM3U）这次全站只有 rou.video 一家需要，而它是 PNG 封装，该方案帮不上，暂不做。

## 五、覆盖率
- 现行代码：12 / 27（另有 3 站亮钮但推的是网页地址、3 站只推一档）。
- 暂存修法 A+C+D+E 后（无头已验证）：19 / 27。
- 加上结构上预计能推、沙箱测不了的 XVIDEOS、SuperPorn、321AV：预计 22 / 27。
- 再做 F + A2：预计 24 / 27（剩 rou.video 正牌、rouAV（G 类）、黄果短剧/VJAV 未知）。

## 六、暂存与回归
- 暂存：stage/m2.java（手机 WebPlayActivity，1.10.28 基础）、stage/t2.java（电视，1.8.26 基础），只改 PROBE_JS 常量；抽出的 JS：stage/m2.java.PROBE_JS.js、stage/t2.java.PROBE_JS.js；替换脚本 stage/replA.py、replC.py、replAll.py（含 D、E），重编码工具 stage/jsrepl.py。未提交、未构建、未动仓库。
- 注意：jsrepl.py 把 PROBE_JS 整段按 150 字符重新切行，diff 行数大（逻辑改动只有 4 处）；正式提交时宜按原切行手工落改，或沿用这套脚本生成后只看 JS 级 diff。
- 静态回归（stage/reg_static.txt，新旧探针 × 手机/电视）：wdbay×2、51cg1×5、chigua×3、pornhub、heiliao×2、hl365×2、hohoj、zxzj、gzbzj 剧集页 + 电影 mock、mtyy 播放页 + 详情页，共 21 页 ×2 端输出**完全相同**；只有 hanime、xanimu 变化（多了档位，符合预期）。
- 实站新探针（sv/new_a.jsonl、new_b.jsonl）：CableAV、好色TV、黄色仓库、CartoonPorno、OKXXX、Xanimu 全部转好。

## 七、需 Liu 实机确认
沙箱测不了：SuperPorn（连不上）、黄果短剧（超时）、VJAV（SPA 没找到视频页）、321AV / rouAV / 18av / XVIDEOS（无头没触发播放，要点播放后看嗅流）；电视实站全部（只做了静态页电视回归）。
肉视频：请 Liu 说明当时落在哪个域名——rou66.net 镜像无头下能亮钮（普通 m3u8）；若跳到正牌 rou.video，则是 PNG 封装清单（G 类），推不了。

---
## 2026-12-04 晚 复核补记（肉视频 / 进度）
- **线路2 = rou07.net**：x99 弹层线路名 = `n.name || "线路"+(index+1)`，按 urls 顺序（rou66.net, rou07.net, rou07.com, …）。
- **视频分类（cmx4wv0v80000s6uod3bwzlia）可推**：rou66/rou07 注入 customplyr+explyr 替换站方 shaka，取 `/private-test/<id>/play`，第一源 `s551.vcjudch73.com/.../720p/video.m3u8` 是正片全长（249 段、34.48 分钟，需 Referer），之前嗅到的就是它，不是广告。
- **先前“镜像 /api/hls 是 PNG 封装”系误判**：分片 C-NNN.png 只有 bytes 0-31 的小范围请求才返回假 PNG 头，完整 GET 是裸 TS（0x47）。只有正牌 rou.video 的 /api/hls 是真 PNG（G 类，不可推）。
- **短剧（cmx7v54k30004s6uywxfd7ewt，6 集）**：播放源只有 `rou66.net/api/hls/<id>`（302→轮换 CDN 边缘的 index.png，实为 #EXTM3U）。网页能否播取决于命中的 CDN 边缘：本轮在 rou07 上**加/不加真实 CLEAN_JS 各跑一次，结果相同**，都在 currentTime 0–3 秒卡住（日志 s6_none.log / s6_clean.log：缩略图 vtt 502、多个边缘 ERR_FAILED）；上一轮命中好边缘时两种方式都能播（s5_none.log / s5_clean.log）。结论：**不是我们的 CLEAN_JS/广告拦截/弹窗拦截造成的，是站点 CDN 边缘不稳**（vcbrhtly.sbs 连不上，vcbrealty.top/vcriteria.sbs/vcmarrycdn.sbs 502）。短剧推送当前不亮钮的原因：/api/hls 无 .m3u8 后缀，嗅不到 → 修法 H（按内容嗅 #EXTM3U/mpegurl 的无后缀 HLS），已设计、未暂存。
- **进度**：F / A2 / H 尚未落改；最小 diff 版 A/C/D/E 在 stage2/m_acde.java、t_acde.java（每端 13 行 diff）；离线回归工具 stage2/run.py + cmp.py 已就绪（首轮抽查：A 在 hanime/okav 新增 kvsAll 三档，其余页旧=新）。

---
## 2026-12-04 晚 最终版（六类 + F' + H，stage2/m_final.java / t_final.java）
- 落改：A、C、D、E（最小 diff，沿用 m_acde/t_acde）+ **F**（推荐面板：读不出本页 id 时，面板内全是同模板的别的视频页、无一条指向本页、无 active → 丢弃；只手机，电视本来就不收这类面板）+ **F'**（新增，只手机：无 tab 的选集列表——同一容器 ≥2 个「第N集」链接、同 URL 模板、其中一条就是本页 → 一条线「选集」；肉视频短剧 6 集 1:1、第1集为当前）+ **A2**（脚本/同源 iframe 里 `{src|file|url, size|label|res…}` 成组数组 → kvsAll 档位；18av 720p/1080p）+ **A2b**（`html5player.setVideoHLS(...)` 主清单 → mainStream + declMaster；XVIDEOS 多码率交给原生播放器）+ **H**（CLICK_MARK_JS 包 fetch/XHR，只看 GET 响应头 mpegurl 或 XHR 文本以 #EXTM3U 开头、地址无 .m3u8/.mp4 → 报 `hls`；Java `onJsHlsSniff` 记为嗅流，推原始 `/api/hls/<id>`；原生播放器靠既有 ExoPlayerEngine.retryFormat 自动改按 M3U8）。
- diff：stage2/fix_m.diff（对 main 19b716e，−15/+46 行）、stage2/fix_t.diff（对 leanback-push 1635f5d，−11/+42 行）。冲突分析：stage2/CONFLICTS.md。回归：stage2/REG_FINAL.md。
- 肉视频：线路2 = rou07.net；「视频」分类可推（explyr 720p m3u8）；「短剧」分类网页本身能不能播取决于站方 CDN 边缘（502/连不上，非我们拦截）——修后手机能推 6 集表，当前集靠 H 嗅到 `/api/hls/<id>`（无头实测 H 已上报）；电视短剧只推当前一集（电视无分集网页解析器）。正牌 rou.video 仍是 G 类（PNG 封装）。

### 最终覆盖率（视频站分母 27）
- 现行 1.10.28/1.8.26：12 / 27。
- 修后无头已验证能推：**22 / 27**（12 + Hanime、Xanimu、OKXXX、CartoonPorno、CableAV、好色TV、黄色仓库、18av、XVIDEOS、LissAV 国产区（假线路已去掉，按单片嗅流推，同 LissAV 主入口））。
- 结构上应能推、沙箱触发不了播放：SuperPorn、321AV → 预计 **24 / 27**。
- 剩余 3：rouAV（转 rou.video 后端，推测 G 类）、黄果短剧（沙箱超时）、VJAV（SPA 没找到视频页）——都需实机看。
