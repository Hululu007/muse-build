# 推送线电视 1.8.19：P站相关改动 + hsck 去广告（Liu 2026-12-03 15:24 电视验收通过）

分支 muse-build `leanback-push`，提交 3a95f6d（run #201，tag leanback-build-201-1）。
签名配置未动，build.gradle 只改了 versionName。

## 目录
- `1-最终文件-v1.8.19/`：3a95f6d 上的完整文件，路径与仓库相同，可直接覆盖
  - `WebPlayActivity.java`（电视浏览器，P站与去广告的改动都在这里）
  - `Setting.java`（共用代码，浏览器缩放默认档位）、`SettingActivity.java`（只改了注释）
  - `app/build.gradle`（versionName 1.8.19）
- `2-分项改动diff/`：按功能拆开的 diff，方便逐项看
  - `00-总改动-v1.8.12到v1.8.19.diff`：d66f892 → 3a95f6d 三个源码文件的全部改动
  - `01-P站换手机身份-v1.8.13.diff`
  - `02-浏览器缩放默认1920-v1.8.16.diff`
  - `03-P站半截修复-视口缩放兜底-v1.8.17.diff`
  - `04-hsck去广告-加载器+点击链接-v1.8.17.diff`
  - `05-P站UA只设一次-去掉Mobile判断-v1.8.19.diff`
- `3-hsck广告分析资料/`：分析笔记、站内加载器解码、三个远程广告脚本（原文 + 解码）、拦截前后截图

## 一、P站

### 问题来由
电视 WebView 的 UA 带电视型号（如 BRAVIA），P站按型号给电视专版（/tv/main.js），电视专版用鼠标点播放按钮播不了。

### 1.8.13：换手机身份（01 号 diff）
只对 `pornhub.com` 和 `*.pornhub.com`：把 UA 里 `(Linux; Android X; <型号> Build/…; wv)` 换成 `(Linux; Android X; K; wv)`，并在 `Safari/` 前补 `Mobile`。离开P站就还原原 UA；用户自己设的非 Android UA（比如桌面）不动。
相关代码（最终文件行号）：`TV_UA_DEVICE` 3329、`toMobileUa` 3343、`applySiteUa` 约 3355、`loadPage` 约 3380。生效点：空白页恢复、允许的新窗口、restoreClickTarget、浏览器选集点击、loadPage。
副作用：部分情况下P站首次进入只显示半截，还能左右滑（1.8.13 起出现）。

### 1.8.17：半截修复——视口缩放兜底（03 号 diff）
- `viewportJs(view, density)`（约 1590 行）：注入的 viewport 写明比例，例如 `width=1920, initial-scale=0.5000`（WebView 的 CSS 宽 ÷ 缩放档位）。以前只写 `width=`，没有 initial-scale，冷启动时可能沿用页面自己的 initial-scale=1.0，结果 1920 宽的页面按 1.0 显示，就只看到左半边。
- `ensureFitWidth()`（1607 行）：注入后 300ms 和每次 onPageFinished 各查一次。如果没铺满就 `zoomBy(可见宽 ÷ 页面宽)`，并把横向滚动归零（纵向不动），同时写调试日志「fit width zoomBy …」。全屏看视频时跳过。

### 1.8.19：UA 只设一次（05 号 diff）
- `setUaOnce()`（3371 行）：只有 UA 确实变了才设，设之前先停掉正在进行的加载。原因是内核在加载中途换 UA 会强制整页重载，跟随后的 loadUrl 抢同一个页面。
- `loadPage`：先算出最终 UA（还原站点改写 → 片源 header 的 UA → 按站点换手机形态），最后只设一次。以前会连设两次。
- 去掉了 1.8.17 加的「UA 已带 Mobile 就不改」：电视 WebView 的 UA 同样带 Mobile，这条判断让电视又拿到了电视专版。P站认的是型号，不是 Mobile。

### 走过的弯路（备查）
- 1.8.14 虚拟鼠标：已作废并撤回。
- 1.8.17 带 Mobile 判断：电视上又成了电视专版。
- 1.8.18 接受电视专版 + 菜单键网页模式：电视上确认键和点击都播不了，已撤掉。模拟环境里看，电视专版的播放按钮其实认普通点击，点了会去请求 `/video/tv_media`；去广告规则没拦它。电视上为什么播不了没查到（模拟环境里这个请求被P站 403 了）。
- 半截是 setUaOnce 治好的，还是缩放兜底治好的，没有单独验证，两样都保留着。如果以后又出现半截，看调试日志里有没有「fit width zoomBy」。

## 二、hsck 去广告（04 号 diff + 3 号资料目录）

### 广告怎么来的（读源码得出）
- 站内桩脚本 `/nnn2/188.js`，hsck123.com 和 hsck123.26img.com 都有，混淆过，解码见资料目录。只在非 Windows/Mac 设备上运行，所以电脑上看不到。
- 它按日期算出一个 9–10 位的随机 .com 域名，每 6 小时换一次，然后插入
  `https://<随机>.com/<13位毫秒时间>.<22位id>.<活动号>.<随机后缀>?rid=<同一个毫秒时间>`。
  后缀从 js/json/html/png/jpg/txt 等 20 个里随机挑；脚本加载失败就 fetch 同一地址后 eval。每页 3 个加载器，活动号 2141/2448/3033，底部大横幅对应 2141。
- 远程脚本自带广告配置：点击链接 `https://<随机>.com/a?akey=…&wkey=…&aid=…&wid=…`，图片在 cdn88cloud.com。高度 = 120/375 × 页面宽，**所以每台设备的广告尺寸都不一样**。它用随机 id 的 canvas/svg/iframe 画广告，z-index 拉到最高，盖一层全屏透明点击层，还用 MutationObserver 监视，删掉会再补回来。所以删元素没用，得在网络层拦。

### 规则（不靠域名名单，也不靠尺寸）
1. 加载器地址形态 `DGA_AD_LOADER`（3259 行）：
   `^https?://[a-z0-9]{8,12}\.com/(\d{12,14})\.[A-Za-z0-9]{16,32}\.\d{1,6}\.[a-z]{2,5}\?rid=\1$`
   关键是 rid 必须等于路径里的时间，正常网站不会这样拼地址。放在 `isAdLoaderUrl()`（2820 行），返回空响应，fetch 兜底也走这里。
2. 点击链接 `isAdClickUrl()`（3261 行）：路径正好是 `/a`，并且 akey、wkey、aid、wid 四个参数都在，域名不管。两处调用：`isAdLoaderUrl()`（2821 行，拦子资源）和 `shouldOverrideUrlLoading`（2394 行，拦主框跳转，记「主框」广告跳转日志）。

### 和奇优 wdbay.com 不是一家
奇优是 gdw.js + /static/jquery.js，用 atob 域名表 + localStorage + WebSocket 拉远程代码；hsck 是按日期算域名 + script src，没有 WebSocket。原有的奇优规则不受影响，新规则在 wdbay 页面上 0 命中。

### 测试
- 模拟环境：电视 1920/1600/1280 多种密度、手机 412/360 下都是 0 广告，三个加载器全被拦。
- 回归：pornhub、51cg1、wdbay 上新规则 0 命中。
- 电视实测：Liu 2026-12-03 确认两个站的广告都没了。
- 风险：如果广告商改了拼地址的方式（去掉 rid、不用 .com），规则要跟着改。

## 同步
P站、缩放、hsck 这几处修改正在同步到另外 4 个电视分支：muse-build leanback-v2-vesper-local，私有 muse 的 leanback-push、leanback-v2-vesper-local、v41-p2pfree。只同步不打包，v41 手动移植。
