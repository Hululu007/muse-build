# 推送适配修复包（x99dh 全站分析）2026-12-04

未提交、未构建。只改 WebPlayActivity.java（手机 −15/+46 行，电视 −11/+42 行）+ build.gradle 的 versionName。签名配置保持仓库原样。

| 目录 | 基线 | 新版本 |
|---|---|---|
| 手机主线-1.10.29 | muse-build main 19b716e（1.10.28） | 1.10.29 |
| 电视push线-1.8.27 | muse-build leanback-push 1635f5d（1.8.26） | 1.8.27 |

每个目录：完整 WebPlayActivity.java（仓库相对路径）、app/build.gradle、fix.diff（对基线，已核对能干净打上）。

## 修法（都按页面结构判断，不用域名名单）

- **A 网页多个 `<source>` 清晰度**：KVS 没取到档位时，把主视频的 `<source>` 按 size/label/res/title/地址里 NNNp 收成多档（≥2 档），走现有 kvsAll → buildKvsLines。Hanime、Xanimu、OKXXX。
- **A2 脚本里的清晰度数组**：脚本或同源 iframe 里成组的 `{src/file/url, size/label…}` 收成多档。优先级 KVS > A > A2，不重复。18av。
- **A2b**：读 `setVideoHLS(...)` 主清单作主片流。XVIDEOS。
- **C 播放器网页当成流**：iframe 播放器网页的参数里带 m3u8 时，只取参数里的 m3u8（转绝对地址）。CableAV、好色TV、黄色仓库。
- **D 否定前缀类名**：判断类名/id 前去掉 no-/not-/non-/without- 开头的词（no-sidebar 不再算推荐区）。CartoonPorno。
- **E 正片当广告**：主视频当前地址就是网页自己声明的正片源时，不算广告在放。OKXXX。
- **F 推荐卡当线路（仅手机）**：读不出本页 id 时，面板里全是同模板的别的视频页、没有一条指向本页、也没有选中项 → 丢弃。LissAV 国产区。读得出 id 的站（gzbzj、麦田）仍走原规则。
- **F' 散列分集（仅手机）**：同一容器 ≥2 个「第N集」链接、同模板、集号不重复、且其中一条是本页 → 收成一条线「选集」，与 F 互斥。肉视频短剧 6 集。电视没有分集网页解析，只推当前集。
- **H 无后缀 HLS（两端）**：JS 轻包 fetch/XHR（只看 GET，只看响应头或开头 #EXTM3U，不读大响应体，每页最多 6 条），无 .m3u8/.mp4 后缀的清单上报；Java `onJsHlsSniff` 只收同站、非广告流，记为嗅到的流（带 Referer/UA/Cookie），推原始地址。起播靠现有出错重试按 M3U8。肉视频短剧 `/api/hls/<id>`。

## 回归

离线 132 组（手机 412×860 + 电视 1920×1080；push25/static、static2、15 个 mock 等）：113 组旧=新，19 组都是上面这些预期变化。gzbzj、麦田（8179/8179 一一对应）、zxzj、wdbay、吃瓜系、hohoj、pornhub 全部旧=新。实站无“旧版有、新版没了”的退化。详见 REG_FINAL.md、CONFLICTS.md、ALLSITES.md。

覆盖率（视频站 27 个）：现行 12 → 修后无头验证 22，预计 24（SuperPorn、321AV 沙箱没能触发播放）。

## 风险 / 待实机确认

1. 沙箱没有 javac，Java 只做了语法检查，能否编过要看 CI。
2. 无后缀地址要先出错一次再按 M3U8 重试，起播会慢一点；肉视频分片叫 .png 实为 TS，要看能不能播。
3. 肉视频短剧网页本身能否播取决于站方 CDN 节点（502/连不上，不是我们拦的）。
4. rouAV、黄果短剧、VJAV 需实机看页面；正牌 rou.video 是 PNG 封装，推不了。
