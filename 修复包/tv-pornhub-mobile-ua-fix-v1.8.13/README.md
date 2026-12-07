# P站电视换手机身份（UA）修复 — 推送线电视 leanback-push

- 首次提交：1.8.13（commit 00b2680，Liu 2026-12-03 10:45 验收）
- 本包源码取自当前 1.8.15（commit 2bc4aa1，撤掉虚拟鼠标后）。WebPlayActivity.java 与 1.8.13 逐字节相同，build.gradle 只有 versionName 不同。
- 只改了电视版代码（app/src/leanback），手机版不受影响。签名配置没动。

## 文件
- `app/src/leanback/java/com/muse/android/tv/ui/activity/WebPlayActivity.java`：改好的完整文件，可直接覆盖
- `app/build.gradle`：versionName "1.8.15"，签名配置是仓库原样（不是调试签名）
- `fix.diff`：相对 1.8.12（d66f892）的改动，只涉及 WebPlayActivity.java

## 原理
P站按 UA 决定给什么页面。电视自带的 UA 里带电视型号（如 BRAVIA），而且没有 "Mobile"，所以P站会给电视版页面（/tv/main.js），鼠标点不了播放。
这次的修复：只在访问 pornhub.com 和 *.pornhub.com 时，把 UA 里的 `(Linux; Android X; <型号> Build/…; wv)` 改成 `(Linux; Android X; K; wv)`，并在 "Safari/" 前加 "Mobile"，这样P站就给手机版页面了。离开P站后恢复原来的 UA。用户自己设的非安卓 UA（如桌面 UA）不会被改。

## 代码位置（行号按本包文件）
- 辅助方法约 3263–3310 行：`TV_UA_DEVICE`、`mSiteUaBase`、`wantsMobileUa()`、`toMobileUa()`、`applySiteUa()`
- `loadPage()`：先恢复之前站点改过的 UA，再按原逻辑套用源自带的 UA 头，最后调用 `applySiteUa(url)`
- 另外 4 处加载页面前调用 `applySiteUa`：空白页恢复（约 2566 行）、允许打开的新窗口（约 2659 行）、restoreClickTarget（约 3042 行）、网页选集点击（约 4269 行）

## 已知限制
如果从别的站点的页面里直接点链接跳到P站，而且这次跳转是网页自己处理的（不经过上面这几处代码），那次请求还是会用旧 UA。P站这个源是通过 loadPage 打开的，正常用不会碰到。

## 已同步的分支（都没打包，也没真机测过）
- muse-build leanback-v2-vesper-local 1.9.12（fcd0341）
- 私有 muse leanback-push 1.4.7（24c73d1）
- 私有 muse leanback-v2-vesper-local 1.5.7（7d320a0）
- 私有 muse v41-p2pfree 1.1.18（b93f63d，手工移植，只有 3 处加载点）
