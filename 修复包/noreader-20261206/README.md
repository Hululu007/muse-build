# 阅读器三态/漫画推送残留清理 + 电视输入法/gz360 分段/旧表小修（手机 1.10.39 / 电视 1.8.38）

基线：手机 muse-build `main` e7f821d（1.10.38）；电视 `leanback-push` f6e596b（1.8.37）。出包前已确认两个远端头没变。
改之前的快照：`~/workspace/musetv/snapshots/20261206-before-noreader/`。
**本包未提交、未构建。** build.gradle 只改了 versionName，签名配置没动。

## 一、删了什么

删的都是 1.10.30–1.10.31 / 1.8.28–1.8.29 为「浏览器图文/漫画推送」加在阅读器侧的代码。1.10.38 / 1.8.36 撤掉浏览器取图以后，这些代码就只剩浏览器推送才走得到了。

**两端都删**
- `app/src/main/.../ui/comic/StripUnscramble.java`：**整个文件删除**。它是禁漫切条还原，只认 `|jmsc=` 标记，这个标记只有已经撤掉的漫画推送探针会产生，py 源都不产生。
- ImageActivity 里 Glide 加载前的 `StripUnscramble.strips/clean/transform` 挂接点，恢复成原来的 `new GlideUrl(url, …)`。电视有两处，`stripRequest` 和 `loadImage`；手机一处。
- VideoActivity `applyBrowserLines` 里的 `feed` 集分支（`novel://` / `pics://` 集原样入表），以及 `firstVideoIndex()`。嗅到的流挂首集时恢复成 `list.get(0)`。
- VideoActivity 打开图片阅读器时的 PUSH 分支：用 `playHeaders` 补图床防盗链请求头；手机端还有 `player().stop()`，电视端还有站点键置空。
- ImageActivity 里 `SiteApi.PUSH` 的两处守卫，恢复成 1.10.29 / 1.8.27 的判断。

**只有手机**
- NovelReaderActivity：`REQUEST_PUSH_NOVEL`（1101）、`PUSH_PLACEHOLDER`（`pushep://`）、`EXTRA_PUSH_RETURN`、`pushReturn`，以及以下两处逻辑：
  - `open()` 里遇到非正文集就回传集位；
  - `turnPageSmart()` 翻到章节边缘就跨集，相关的 `atChapterEdge()` 和 `startForPush()` 一起删掉。
- VideoActivity `startNovel` 的推送分支（带全集表、占位符进阅读器），代码顺序恢复成 1.10.29 原样。
- 推送详情页 finish 逻辑：`onActivityResult` 不再认 `REQUEST_PUSH_NOVEL`。
- ImageActivity 的 `showPicsEpisode()` 和切话时「目标以 `pics://` 开头就页内换图」的分支（1.10.30 随漫画推送加的）：删掉（Liu 16:51 定）。py 漫画源每一话要先经源解析才拿到图，切话一直走 1.10.29 原路（回传集位 → 详情页重解析 → 重开阅读器），用不上这个分支。

**只有电视**
- NovelActivity：`pushEdgeStep()`，以及左右键里的两处调用（站点键为空时翻到章节顶部/底部就跨集；只有推送入口会传空站点键）。
- VideoActivity `onActivityResult` 里「推送图文同样关本页」的写法，恢复成 1.8.27 的单行 `finish()`。
- 电视 ImageActivity 自己的 `showPicsEpisode` 比 1.8.28 还早，不是三态加的，**没动**。

**两端都删（Liu 16:51 定）**
- **mReaderPick（1.10.32 / 1.8.30）**：字段、`onReclaim` 里的判断（恢复成直接 `mVod.refresh()`）、`onResume` 里清空它的那个覆写方法、`onActivityResult` 里的赋值和注释全部删掉，三处写法恢复成 1.10.29 / 1.8.27 原样。它修的是「推送详情页里从阅读器切到视频集，回来又被刷回阅读器那一集」，只有推送三态会触发；1.10.29 时 py 源（51吃瓜等）走同一条返回路径，从没出过这个问题。

**结果对照**：这几个阅读器文件和三态之前的版本逐行比过（手机 1.10.29 = cceaddc，电视 1.8.27 = 4c6d8ea）。
- 手机 NovelReaderActivity、手机 ImageActivity、电视 NovelActivity、电视 ImageActivity：**逐字节相同**。
- 两端 VideoActivity：只多出后来的翻译和 gz360 预挂直链（stream 分支），逐个 hunk 见下面「四、校验」。

## 二、保留了什么

- **1.10.31 以后的其他修复全部保留**：翻译、gz360 stream 分支、黑屏 F、HlsAdsParser、保存页等。
- **手机 WebPlayActivity 和所有 JS 常量完全没动**，这个文件不在本包里。
- 上一版包里说要保留的 mReaderPick 和手机 showPicsEpisode，理由是推测 py 源也会用到，核对代码后不成立，这一版已经删掉（见上）。

**拿不准、留给 Liu 决定的**：无。最接近边界的一处是 ImageActivity 的 PUSH 守卫：删掉后，手动推送 `pics://` 字串时恢复 1.10.29 的行为。

## 三、电视 1.8.38 另外合入

- **(a) 输入法交互**，来自 `~/workspace/musetv/ime2/`，基线就是 f6e596b，+24/−1：
  - 鼠标按下就让网页拿焦点；
  - 不是输入框时，150 ms 后复查一次，确认后再交回「返回」；
  - 网页拿着焦点时按菜单键，收起键盘并回到「返回」（按下和抬起都吃掉）。
  - 2441 个 Java 字符串字面量和 1.8.37 逐个相同，PROBE_JS、CLEAN_JS 等 JS 常量都没变。
- **(b) gz360 分段推满全集**（来自 `~/workspace/musetv/gz360seg/`，只改电视 PROBE_JS 里的 `__museDivEps`）：
  - 原因：电脑版面按 50 集一段分页，DOM 里只有当前段的按钮；探针要求集号从 1 开始，所以第 1 段只出 50 集，切到 251-300 段就整个出不了表。Java 侧页内换集（pushState）不触发 onPageStarted，点推重探空表又不覆盖旧表，于是选第 276 集也推了旧的 1-50 表。
  - 修法：在页面文字里认出首尾相接的分段标签链（1-50→51-100→…），当前按钮组正好是链上某一段时，从页面 Vue 组件状态里收全部集的直链，按位置排成 1..总集数；页面地址带集号参数时，每集同时带合成的页面地址做兜底。当前集按页面实际高亮的按钮。认不出分段链时走原逻辑，结果与 1.8.37 完全相同。不按域名特判。
  - 验证（实时抓 gz360 海贼王，BRAVIA UA）：落地页 1.8.37 出 50 集 → 1.8.38 出 1181 集；页内切 251-300 段再选 276，1.8.37 无表 → 1.8.38 出 1181 集、当前第 276 集、主片是第 276 集的流；抽查第 1000 集、末尾特别篇的直链都等于页面实际在播的流。短剧 136609 新旧完全相同（26 集）。离线回归 67 次对比全部相同。
  - 从 Java 反抽出的 PROBE_JS 与 `probe_t_seg.js` 逐字节一致；PROBE_JS 以外的 JS 常量（含 CLEAN_JS）都没变；每个字符串字面量在本行闭合。
  - 已知限制：当前集是末段特别篇（集名不是数字）时不出线，推单片，与现在相同。一次推 1181 集探针 JSON 约 250 KB，走 1.8.24 起的进程内暂存，不经 Binder。
- **(c) 旧表小修**（Liu 16:52 批准，WebPlayActivity +19 行）：新增字段 `mPushLinesWebUrl`，探针写入非空线路表时记下 `web.getUrl()`，onPageStarted 和「重探空表清旧表」处一起清空。点推现跑探针时，如果拿到空表、且当前地址已经和记下的不同（页内切走了），就清掉旧表，按没有线路处理（走原来的取流顺位，取不到就提示），不再推旧表。地址相同时行为不变。

## 四、校验

- 用 JDK 17 解析所有改过的 Java 文件（手机 3 个，电视 4 个含 WebPlayActivity），**0 个错误**。
- 手机 NovelReaderActivity、ImageActivity 与 1.10.29（cceaddc）逐字节相同；电视 NovelActivity、ImageActivity 与 1.8.27（4c6d8ea）逐字节相同。
- 两端 VideoActivity 对 1.10.29 / 1.8.27 剩下的差异，逐个 hunk：
  - 手机（9 处）：`import Translator`；`Translator.raw(mBinding.name)` 两处；gz360 v2 `applyBrowserLines` 预挂直链（stream）一处；`Translator.bind(mBinding.name, …)` 三处；`Translator.bindPart(control.title, …)` 一处；`Translator.spans(view)`（导演/演员/简介）一处。
  - 电视（8 处）：`import Translator`；`Translator.raw` 一处；gz360 v2 stream 分支一处；`Translator.bind` 三处；`Translator.bindPart(widget.title, …)` 一处；`Translator.spans(view)`（导演/演员）一处。
- grep：`mReaderPick` 全包 0；手机 `showPicsEpisode` 0；`StripUnscramble`、`jmsc`、`pushep`、`startForPush`、`pushEdgeStep` 在 Java 文件里都是 0。剩下的 `SiteApi.PUSH` 都是 1.10.30 之前就有的视频推送和手动推送逻辑。
- 电视 WebPlayActivity：输入法部分与 `ime2` 版本一致；除 PROBE_JS 外 12 个 JS 字符串常量与 CLEAN_JS 和 ime2 版本逐字节相同。
- 把 `fix.diff` 打到快照上，结果和包里的文件逐字节一致（StripUnscramble.java 被删除）。
- **没有做带 android.jar 的类型检查编译**，沙箱里没有安卓类库，最后要靠云端构建确认。

## 五、风险

- 手动推送一段 `pics://` 或 `novel://` 字串，这种情况很少见，行为恢复成 1.10.29 / 1.8.27：
  - 阅读器返回时关掉推送详情页；
  - 图片阅读器里遇到直链视频话，会按推送 id 强播。
- 浏览器推送已经不会再产生这类集。
- 删掉 mReaderPick 后，如果 py 源真有「阅读器回来被刷回原集」的情况，会和 1.10.29 一样表现出来；1.10.29 时没出现过。
- 电视输入法改成「按下即拿焦点」以后，每次点网页，页面都会多收到一次 focus 和 blur。个别播放器失焦会暂停，要实机看一下。

## 六、实机检查清单

1. py 源三态（51吃瓜、黑料不打烊、每日大赛等）：正文、图集、视频照常互相切换，返回路径照常。手机和电视都要测。
2. 禁漫等 py 漫画源：图片照常显示，切话照常（手机和电视）。
3. 普通推送照常：麦田等多线路站推送不变、plmm 等。
4. 电视 gz360：打开海贼王推送，推出 1181 集；页内切到 251-300 段再选 276，推过去落在第 276 集，主片也是第 276 集；短剧（26 集）结果不变；页内切集后推送正确。
5. 电视：鼠标**单击一次**搜索框就弹键盘，多换几个站试。
6. 电视：在输入框里按**菜单键**，键盘收起，焦点回到「返回」；再点输入框能重新弹出。
7. 电视：点视频播放钮或点一下画面，焦点交回以后，视频**不会自己暂停**。
8. 电视：返回键在键盘开着时先收键盘；黑屏修复 F 不受影响；页面没加载完点推送不死机。
