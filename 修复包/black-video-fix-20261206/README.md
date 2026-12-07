# 内置浏览器「有声无画」黑屏修复包 · 方案 F（2026-12-06）

- 手机主线：1.10.35 → **1.10.36**（基线 muse-build main `1dcd3b6`）
- 电视 push 线：1.8.33 → **1.8.34**（基线 muse-build leanback-push `adfdf45`）
- 只改 `WebPlayActivity.java`，build.gradle 只改 versionName，签名不动。**未提交、未构建**，等你审。
- 改动前快照：`~/workspace/musetv/snapshots/20261206-before-blackfix/`（两分支原文件 + 头 SHA）。

## 1. 现象（摘自你的诊断文档）

华为 Mate 40 Pro 装电视版，plmm 98745（线路 1 `/vodplay/98745-2-1/`、线路 2 `/98745-1-1/`）：内置浏览器播放框全黑、声音照常、点按出不来控制栏；开头定胜负、时好时坏；真 Chrome 正常。

## 2. 根因（你定位的 v96，代码已核对）

`onPageStarted` 里 `view.setVisibility(View.INVISIBLE)`，等 `evalCleanJs` 回调再 `VISIBLE`，5 秒 `mForceShowWeb` 兜底。手机/电视两端都有（手机约 2553/2555/3020 行，电视约 2580/2582/3026 行）。

WebView 设成 INVISIBLE 时，内核会把页面当成「后台/不可见」：停止合成画面，媒体管线也可能对后台视频做省电处理（关视频轨、只留音频）。站方播放器在这段时间里自动起播，视频画面层就挂不上——之后显示出来也救不回来，于是「有声无画、黑层盖住控制栏」。显示在先、起播在后则一切正常，所以是竞态。

本次核实的 plmm 播放器结构：播放页通过 MacCMS 把 `/static/player/ckplayer.html` 放进 **同源 iframe**，里面是 **DPlayer + hls.js，`autoplay: true`**。沙箱 headless 实测（电视 1920×1080）：播放器 iframe 文档在主页面 DOMContentLoaded 之前就开始加载，早于 CLEAN_JS 首扫回调——起播落在 v96 隐藏期里是完全可能的。
（headless 局限：headless 里 `document.visibilityState` 始终是 `visible`，且无头 Chrome 不带 H.264 解码，复现不了黑屏；「INVISIBLE → 页面后台 → 画面层挂不上」这一环只在 Android WebView 上成立，最终要靠实机。）

## 3. 方案 F 做法

**藏页面的方式从 INVISIBLE 改成近透明，WebView 始终保持 VISIBLE**，内核一直认为页面在前台，「不可见时起播」这件事不再存在。

| 位置 | 原来 | 现在 |
|---|---|---|
| onPageStarted（v96） | `setVisibility(INVISIBLE)` | `hideWebForClean(view)`：`mWebHidden=true` + `setAlpha(0.01f)` |
| 5 秒兜底 mForceShowWeb | `setVisibility(VISIBLE)` | `showWebAfterClean(view)`：`mWebHidden=false` + `setAlpha(1f)` |
| evalCleanJs 回调 | `setVisibility(VISIBLE)` | `showWebAfterClean(view)` |

- **透明度用 0.01 而不是 0**：alpha=0 时系统渲染层可能整块跳过这个 View 的绘制，相当于又让页面「停画」；1% 透明度肉眼看不出来。
- 全文核对过：WebView 的可见性只有 v96 这一条链路在改；没有任何代码读取 `web.getVisibility()`。全屏、顶栏等其他可见性一律没动。
- 页面切换时状态自动复位：每次 `onPageStarted` 都重新藏，回调或兜底再放开（和原来时序完全一样）。
- 中文注释统一标「黑屏修复 F」。

### 3.1 隐藏期间拦输入（原来 INVISIBLE 天然不接收输入，现在要自己拦）

- **触摸（两端）**：WebView 上原本就有一个 `setOnTouchListener`（点页面唤回顶栏，返回 false 不消费）。没有另加监听，而是在它最前面加一句：`mWebHidden` 时直接 `return true` 吞掉——触摸不会穿透到看不见的页面，也不会唤顶栏。电视上的鼠标点击走的也是这条触摸事件，一并拦住。
- **电视另加三项**（原来 WebView 上都没有这些监听，不冲突）：
  - `setOnHoverListener`：隐藏期间吞鼠标悬停（防止触发页面 hover 菜单）；
  - `setOnGenericMotionListener`：隐藏期间吞鼠标滚轮等；
  - `setOnKeyListener`：隐藏期间吞遥控按键，**返回键放行**（照常退回/关浏览器）。
  - 不隐藏时三个监听都返回 false，事件原样交给页面，和现在完全一样。
- 隐藏期最长 5 秒（兜底），通常是 CLEAN_JS 首扫的时长。

## 4. 对 hsck 横幅防闪（v96 本意）的影响

保住了：首扫前页面只有 1% 透明度，hsck 首页顶部那排横幅照样看不见，首扫隐藏后才变不透明。时序和原来一样（同一个回调、同一个 5 秒兜底）。

## 5. 风险

1. **未实机验证**：F 是否一定消除华为上的黑屏，只能实机看（核心假设：WebView 保持 VISIBLE + 近透明时，内核不会把页面当后台）。
2. 1% 透明度理论上并非绝对不可见；在极亮的横幅 + 极暗背景下，差值约 2–3 个灰阶，正常看不出。
3. 电视：如果导航开始时焦点正好在 WebView 上，隐藏期（≤5 秒）内方向键也被吞掉（原来 INVISIBLE 时 WebView 会直接失焦，焦点去别处）。电视浏览器本就按鼠标设计，影响很小。
4. 隐藏期 WebView 仍在正常绘制（只是近透明），比 INVISIBLE 多一点 GPU 合成开销；电视原本就开着硬件层，影响很小。
5. Java 只在沙箱里做了语法解析，加上对新增代码片段用真实 JDK 17 + Android 接口桩的编译检查；整文件编译要等云端构建。

## 6. 后备 A（不在本包代码里，见「后备A/」文件夹）

**F 实机无效时再启用。**做法照你文档的 A：显示后 300ms，对「正在播（`!paused`）且已有画面数据（`readyState>=2`）」的 video 做一次 pause → play，每页只做一次（`mVideoReattached`，onPageStarted 复位）。我改了两处：
- `play()` 放进 `setTimeout(…, 50)`，不跟 pause 同步执行（同步的话内核可能根本没重建画面层）；`play()` 返回的 Promise 加 catch，避免控制台报错。
- 主框找全部 video（`querySelectorAll`，不只第一个）。
- 只找主框 + **一层同源 iframe**；**跨域 iframe 读不到 contentDocument，这类播放器 A 无效**。plmm 的播放器 iframe（`/static/player/ckplayer.html`）是同源的，A 能找到。

提供两种底：
- `A-叠加在F上.diff`：F 保留，A 加在 `showWebAfterClean` 里（推荐，F 的拦输入保留）；
- `A-用于原版(撤F).diff`：直接作用于 1.10.35 / 1.8.33 原版（你文档的原始设计）。

沙箱验证：A 的 JS `node --check` 通过；在本地页面（主框 1 个自动播 video + 1 个用户暂停的 video + 同源 iframe 里 1 个自动播 video）实测：两个正在播的被暂停、约 50ms 后恢复，进度不丢（2.01 秒 → 2.52 秒）；暂停着的那个没被碰。javalang 解析通过、字面量都在本行闭合。

## 7. 实机验证清单

沿用你文档的 8 条，另加 2 条：

1. 98745 线路 1 反复进 10 次：开头是否还有黑框，控制栏点按是否出现。
2. 98745 线路 2 反复进 10 次：同上。
3. 播过广告、切到正片后（线路 1 约 26 秒后、线路 2 约 53 秒后），画面是否还在。
4. （F 没有「顿一下」；若启用 A）显示后那一下顿感是否可接受。
5. 用户手动暂停的视频，显示后不会被自动恢复播放。
6. hsck 首页：赌博横幅不闪（v96 防闪还在）。
7. 千集页面：进出与滑动不卡。
8. 推送、探针、去广告均不受影响。
9. **新增**：页面刚开始加载（首扫完成前）点按/鼠标点击/滚轮，不会穿透到页面（不误点广告、不跳走）；返回键照常可用。
10. **新增**：手机版 1.10.36 也测一遍（手机线有同一段 v96 代码）。

## 8. 文件

- `手机主线-1.10.36/`：`app/src/mobile/java/com/muse/android/tv/ui/activity/WebPlayActivity.java`、`app/build.gradle`、`fix.diff`
- `电视push线-1.8.34/`：`app/src/leanback/java/com/muse/android/tv/ui/activity/WebPlayActivity.java`、`app/build.gradle`、`fix.diff`
- 两个 fix.diff 打回基线后与包内文件逐字节一致。手机 Java +23/−3，电视 Java +28/−3。
- `后备A/`：手机、电视各两份 diff（叠加在 F 上 / 用于原版），以及 `REATTACH_VIDEO_JS.js`（展开后的 JS，便于阅读）。
