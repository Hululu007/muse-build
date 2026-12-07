# 电视 push 线 1.8.37 修复包：浏览器输入法 + gz360 多集推送（2026-12-06）

基线：muse-build `leanback-push` **b4cb0e5（1.8.36）**，出包前确认远端头未变。**未提交、未构建。**
改动文件只有两个：
- `app/src/leanback/java/com/muse/android/tv/ui/activity/WebPlayActivity.java`
- `app/build.gradle`：只把 versionName 从 1.8.36 改成 1.8.37，签名配置不动

布局 xml 没动。`fix.diff` 打回基线后，和包里的文件逐字节一致。
修改前的快照：`~/workspace/musetv/snapshots/20261206-before-1837/`

---

## 一、电视浏览器调不出输入法

**原因（已证实）**：电视版 `activity_web_play.xml` 里，WebView 写的是 `focusable="false"` 和 `focusableInTouchMode="false"`，为的是让遥控器只在顶栏移动。从最早的电视版（种子提交 b7a99ae）起就是这样，手机版没有这两条。Android 只给拿到焦点的控件弹软键盘，WebView 拿不到焦点，所以网页怎么请求都弹不出来。右键能出「自动填充」，是因为那条通知走的是另一条路，不需要焦点。这不是黑屏修复 F 引起的：实机上 1.8.23 和 1.8.34 都一样弹不出来。

**改法（只改 WebPlayActivity）**
1. 网页触摸监听：在原来那行 `mWebHidden` 吞事件之后，抬起（ACTION_UP）时除了原有的 `showBars()`，再加一句 `scheduleImeCheck(200)`，约 200 ms 后检查一次。鼠标点击在 Android 上也是走这个触摸事件。
2. `maybeShowIme()`：
   - 黑屏修复首扫期间（`mWebHidden`）直接返回。
   - 如果 `web.onCheckIsTextEditor()` 为真，也就是网页焦点在输入框上：先临时让 WebView 可聚焦，再 `requestFocus()`，再 `showSoftInput(web, 0)`。没弹出来的话，150 ms 后再试一次。
   - 如果焦点不在输入框：收起键盘，WebView 恢复成不可聚焦，焦点交回顶栏「返回」。
3. WebView 失去焦点时，收起键盘，并恢复成不可聚焦。这样遥控器照旧只在顶栏走。
4. 黑屏修复 F 原来的按键监听已经合并进同一个 listener，没有覆盖掉：
   - 原有逻辑保持不变：`mWebHidden` 期间吞键，返回键放行。
   - 新增：WebView 有焦点、但焦点不在输入框时（键盘已经收起，或者点过空白处），按方向键或确定键，就把焦点交回「返回」，并吃掉这次按键。在输入框里时，方向键照常移动光标。
5. 返回键：键盘开着时由输入法先处理（收起键盘）。键盘收起以后，返回键还是走原来的 `onBackInvoked`：上下栏、网页后退、关闭，顺序不变。
6. `onDestroy` 里撤掉还没执行的检查。

**风险**
- 没有在真机上抓过日志。「拿到焦点就能弹」是按 Android 和 Chromium 的规则推断的。如果实机还是不弹，下一步试 `SHOW_FORCED` 兜底；这个改法没有默认用它，因为它在失焦后不会自动收起。
- 光标停在输入框里、键盘已经收起时，方向键还在网页的输入框里。要交还顶栏，可以用鼠标点一下空白处或顶栏，或者按返回键。
- 网页自己用脚本把焦点放进输入框（不是点出来的）时不会弹键盘，只有点按才检查。这是有意这样做的。

## 二、电视推送 gz360 没有多集（手机有）

**原因（已在真实页面上复现）**：gz360 由服务端按 UA 里的设备型号决定给哪一套版面。BRAVIA、SmartTV、MiTV、带 TV 字样的 UA 都拿到电脑版面；手机型号的 UA 拿到手机版面。手机上装电视版看到的「宽屏」，是手机版面按 1920 视口铺开，不是电脑版面。

电脑版面里有两组 26 个集按钮：一组是播放器里隐藏的选集浮层（外层 class 带 `sidebar`），另一组是播放器下方看得见的集格子。`__museDivEps` 按数量挑候选，挑中了先出现的那个隐藏浮层，接着被推荐区检查（`inRecCtx`）整个拒掉，返回空，结果只推了单集。电视 PROBE_JS 从 1.8.32 到 1.8.36 逐字节没变，所以这个问题一直都在。

**改法（只改电视 PROBE_JS，不改 UA，不加域名清单）**
- **补丁 1**：挑候选时就先跳过广告区和推荐区（`hasAdMark` 或 `inRecCtx`）；数量相同时，优先选看得见的那组（`getClientRects().length>0`）。后面原有的那道检查保留。
- **补丁 2**：`__museDivEps` 认出集表时，把当前集自己的直链（stream 或 url，限 m3u8/mp4）作为主片地址，优先级排在 `dp.curUrl` 之后、`mainStream()` 之前。这是为了修电脑版面里页内切到第 N 集后，主片还停在第 1 集的问题。

从 Java 里重新抽出来的 PROBE_JS，和 `~/workspace/musetv/tv1836/probe_t_fix2.js`（已验证的版本）逐字节一致。其余 JS 常量逐字节没变：CLEAN_JS、CLICK_MARK_JS、JUMP_PAGE_JS、VIDEO_PROBE、PUSH_META_JS、PRELOAD_*、FIT_CHECK_JS、PAUSE_MEDIA_JS、VIEWPORT_JS_TPL、SITE_NAME_BOILERPLATE。

**验证（沙盒，不算验收）**
- 实时抓 gz360.tv/videoDetail/136609（每种等 20 秒）：

  | 场景 | 1.8.36 | 1.8.37 |
  |---|---|---|
  | 华为 UA，1920 视口 | 选集 26 集 | 一样 |
  | 华为 UA，412 视口 | 选集 26 集 | 一样 |
  | BRAVIA UA，1920 视口 | 没有线路 | **选集 26 集** |
  | BRAVIA UA，`?episode=2` | 没有线路 | **选集 26 集，当前第 2 集，主片是第 2 集的流** |

- 离线回归 66 个页面：新旧探针结果全部相同（`tv1836/reg_t_cmp.txt`，same=66 diff=0；1.8.37 的 PROBE_JS 和这次回归用的探针逐字节一致）。
- Java 语法检查：用 JDK 17 解析器把整个文件解析一遍，0 个错误（基线也是 0），所以所有字符串字面量都在本行闭合。没有 Android SDK，没做带类型检查的完整编译。新代码只用到标准 API：View.setFocusable、setFocusableInTouchMode、requestFocus、hasFocus、postDelayed、removeCallbacks、getWindowToken、setOnFocusChangeListener，WebView.onCheckIsTextEditor，InputMethodManager.showSoftInput、hideSoftInputFromWindow，Context.INPUT_METHOD_SERVICE。

手机探针里有同一段候选代码，但手机拿到的是手机版面，碰不到这个问题。这次没有改手机，等电视验收后再同步。

## 实机检查清单（索尼 75X91L）
1. 鼠标左键点网页搜索框，弹出输入法，能输入并搜索。
2. 键盘开着时点网页空白处，键盘收起。
3. 键盘开着时按返回键，先收起键盘，不会直接退出网页或后退。
4. 键盘收起、点过空白处以后，按遥控器方向键，焦点回到顶栏（返回、刷新、切源、推送），之后能正常在顶栏移动。
5. gz360 剧集页推送，推出「选集」26 集（以 136609 为例）；页内切到第 N 集再推，播放的是第 N 集。
6. 黑屏修复不受影响：plmm 等页面正常出画面，首扫前的近透明期间点击照样被吞掉。
7. 页面没加载完就点推送，不死机（1.8.36 的检查项，继续看）。
