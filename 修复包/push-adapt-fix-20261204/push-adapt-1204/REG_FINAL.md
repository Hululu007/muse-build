# 最终回归（2026-12-04 晚）旧 = 1.10.28 / 1.8.26 探针，新 = m_final / t_final

## 1. 离线全量（run.py，手机 412x860 + 电视 1920x1080）
范围：push25/static 全部 + push26/static2 + 15 个 mock + 额外页（18av iframe、XVIDEOS），跳过空/404 文件 303ad75514、abe4808111。
结果 `reg_final_static.txt`：132 组比较，**same=113，diff=19，全部是预期变化**：

| 页面 | 手机 | 电视 | 对应修法 |
|---|---|---|---|
| Hanime | kvs 无 → 720p/480p/1080p | 同 | A |
| Xanimu | 无流 → mainStream + high/low | 同 | A |
| OKXXX (okav) | kvs 无 → Auto 360p/480p/720p | 同 | A/E |
| CartoonPorno | 无流 → mp4 主片，mp=1 | 同 | D |
| CableAV | 缩略图 jpg → 真 m3u8 | 同 | C |
| 好色TV (hsex) | 缩略图 webp → hls m3u8 | 同 | C |
| LissAV 国产区 (huangguo04 domestic) | 假线路「视频推荐/片单推荐」→ 无 | 本来无（不变） | F |
| rou66 / rou07 短剧 | 无线路 → 「选集」6 集 1:1，第1集当前 | 不变（电视不做 F'） | F' |
| 18av iframe | 无 → m3u8 + 720p/1080p | 同 | A2 |
| XVIDEOS | 无 → setVideoHLS 主清单（declMaster） | 同 | A2b |

其余（gzbzj、麦田 8179/8179、zxzj、wdbay、51cg1、chigua、hl365、mrds、heiliao、hohoj、pornhub、15 mock 等）旧=新。

## 2. 实站（push25/regress.py，同次加载跑旧/新探针）
`reg_live_m.txt`（手机）/`reg_live_t.txt`（电视）。沙箱网络抖动大，电视轮很多站 ERR_FAILED（同站离线已覆盖）。
- 旧=新：MissAV、Jable、xhamster（电视；手机超时）、Pornhub、321AV、rou123、18av 文章页、Xanimu(9478)、SuperPorn、591av、YesPorn、amdcomic、rou66 视频页、黄果 asian（电视）。
- 预期变化：hsex（C，手机+电视）、CableAV（C）、CartoonPorno（D/E，mp=1）、OKXXX（E：主片不再被判广告 → mainStream）、LissAV 国产区（F，假线路消失）、rou66/rou07 短剧（F'，手机 6 集）、rou07 视频页（手机这次抓到 explyr 720p m3u8，属加载时序，只增不减）、**dage.one**（新得到 mainStream `vostrely.com/.../index.m3u8`，curl 核实是正片主清单 720p——C/A2 带来的增益，非回归）。
- 黄色仓库(hsck) 的 C 修法变化见上一轮 sv/new_a.jsonl（推的从播放器网页变成参数里的 m3u8），本轮离线页无 hsck 播放页。
- 没有一处 旧有→新无 的退化。
- H 实测：rou66 短剧页 MARKS = `hls https://rou66.net/api/hls/cmx7v54k30004s6uywxfd7ewt`（一次上报，正是 shaka/hls.js 的 XHR，响应头 application/vnd.apple.mpegurl）；`?kind=thumbs` 的 502 HTML 没被报。
- 性能：探针耗时新/旧同量级（多数 +1~4 秒为同次加载第二轮跑、页面仍在加载所致，非探针本身）；H 包装未见页面变慢。

## 3. 未能在沙箱验证
- Java 未编译（无 javac），tree-sitter 语法 0 错误，符号齐全；需 CI 构建确认。
- 原生播放器播无后缀 /api/hls/<id>（靠 retryFormat 改 M3U8）、`.png` 名 TS 分片——需实机。
- XVIDEOS 电视实站已验证（新得 setVideoHLS 主清单 mainStream + declMaster）；手机实站和 Hanime 实站本轮 ERR_FAILED，只有离线页结果。
