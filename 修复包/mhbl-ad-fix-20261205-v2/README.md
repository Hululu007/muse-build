# 修复包 v2：漫画部落首页跳转广告区 + 底部透明劫持层（手机主线 1.10.33 / 电视 push 线 1.8.31）＋ 手机「转存」界面配色与状态栏

> 这是 v2，替代上午发出的 mhbl-ad-fix-20261205.zip（那版的 lfRuns 是按推断结构写的，已撤掉）。这版依据 Liu 11:16 发来的**真实首页源码**重做。

基线：muse-build main `e358a7a`（1.10.32）、leanback-push `70969a7`（1.8.30）。改动前快照：`~/workspace/musetv/snapshots/20261205-before-mhbl-ad/`。

| 文件夹 | 内容 |
|---|---|
| 手机主线-1.10.33 | WebPlayActivity.java（广告）、FileTransferActivity.java + activity_file_transfer.xml（配色/状态栏）、app/build.gradle（只改 versionName）、fix.diff（三部分合并） |
| 电视push线-1.8.31 | WebPlayActivity.java（广告）、app/build.gradle（只改 versionName）、fix.diff |

签名配置没动。WebPlayActivity 只改 CLEAN_JS（新增一个隐藏元素的 pass + sweep 里一处调用），**跳转放行相关的 Java/JS 一行没碰**（onCreateWindow、isTapHijack、isAllowedNewWindowUrl、JUMP_PAGE_JS、mJumpHost、shouldOverrideUrlLoading、CLICK_MARK_JS 均未改，diff 里可核对）。

---

## 一、广告区：旧规则为什么没拦住（用真实页面 + 抽出的真实 CLEAN_JS 跑出来的）

真实结构：Logo 下方两个 `div#links-menu > div.col-12`，各自只装广告链接 `a.btn[target=_blank][rel=nofollow noopener][data-id]`（蓝 24 个、灰 63 个），顶栏 `ul.navbar-nav` 里还有 4 个同一套的 `a.nav-link[data-id]`。正常导航（.mobilenav、侧栏、面包屑、漫画卡片）都是站内链接，都没有 data-id。

1.10.32 / 1.8.30 实测（headless，手机 412 宽 / 电视 1920 宽）：

| | 蓝块 24 | 灰块 63 | 顶栏 4 | 底部透明层 40 |
|---|---|---|---|---|
| 手机 1.10.32 | 已隐藏 | **没隐藏** | **没隐藏** | **没隐藏** |
| 电视 1.8.30 | 已隐藏 | 已隐藏（靠 isAdLinkGrid） | **没隐藏** | 已清掉（isClickTrap） |

原因：

1. **灰块里有一个非法 href**：值是「几个全角字符 + Tab + https://…」，不以协议开头，浏览器把它当成**站内相对路径**解析。`killLinkFarms` 要求块里「一个站内链接都没有」，于是整块灰按钮被判成「含站内链接」而跳过。蓝块没有这种 href，所以被隐藏了。——这就是 Liu 实机看到的情况（他截图里主要是灰块）。
2. **电视**另有 `isAdLinkGrid` 兜底把灰块隐藏了；**手机**这条规则和 `isClickTrap`（清透明劫持层）都在 1.10.21 起嵌套断裂后不再运行的那段 pass 里，所以手机灰块和透明层都留着。（没去修那个大括号。）
3. 顶栏 4 个链接只有 4 个，任何「成片链接」规则都够不上数量门槛。

## 二、站方广告代码结构

- 页尾 jQuery：`$("a").click` → `POST /ajax.php?action=click&mid=171&linkid=<data-id>`，就是导航/友链广告插件的点击计数；广告链接 = 带 data-id 的站外 a。
- 页尾另一段：非 Mac/Win 平台用 `document.write` 写 40 个空 div（`position:fixed`、底部 4×10 排、`opacity:0.01`、`z-index:10`），绑 touch 事件把整页 `location` 改到随机子域的跳转地址——**透明点击劫持层**，盖住屏幕底部约 1/3。漫小肆章节页（顶部排）、hsck 发布页也是同一套代码（类名随机）。
- 还有两段混淆脚本（jsjiami、字符替换解码）。沙箱里外部资源全部拦截，未观察到它们再插入可见广告；本次不处理。

## 三、新规则（CLEAN_JS 新函数 `lfFix`，紧跟 killLinkFarms 调用）

**总门槛（导航站/发布站保护，见第五节）**：本页站内链接 ≥20 个且 ≥全部链接的 25%，否则整个函数直接返回、什么都不做。

1. **修 killLinkFarms 的漏判**：href 里「非空字符 + 空白 + http(s)://」这种夹带地址的写法，按里面那个地址算站外（主机取嵌入地址）。以含这种链接的父容器为单位，按 killLinkFarms 原来的同一套条件判：容器内全是站外链接、≥8 个、≥8 个不同注册域、没有图片/视频/按钮/表单、链接以外文字 ≤12 字 → 隐藏容器。（只在页面上出现这种非法 href 时才会进入，正常页面不触发。）
2. **顶栏同源广告**：已被本规则隐藏的链接块里如果有 ≥8 个不同地址，页面别处 href **完全相同**、站外、无图、文字 ≤20 字的链接一并隐藏（顶栏 4 个）。只认本规则自己隐藏的块，不扩展到 killLinkFarms 原有的命中（避免波及别的站）。
3. **透明劫持层**：内联 style 写了 fixed、计算后 `position:fixed`、`opacity<0.05`、**没有子元素也没有文字**、尺寸 ≥4px 的 div → 隐藏。条件与电视已在跑的 isClickTrap 同类（手机那份不跑），这里只看空 div。

不用域名列表，不看像素尺寸；一次线性遍历，耗时与旧版同量级（下表）。

## 四、实测结果

**真实漫画部落首页**（手机 412 / 电视 1920）：广告链接可见 91 → **0**（蓝 24、灰 63、顶栏 4 全部隐藏）；透明层 40 个 → 0；站内链接 43 个全部仍可见（Logo、☰、mobilenav、侧栏分类、面包屑、漫画卡片、翻页），搜索框、访客公告弹窗不受影响。

**回归**：89 个真实静态页，手机与电视各跑「1.10.32/1.8.30 原 CLEAN_JS」对「新 CLEAN_JS」，比较可见链接/按钮（逐个）、可见 fixed 层数、最终地址：
- 手机：有实质变化的只有 3 页，都是预期：漫画部落首页（上）、**漫小肆章节页**（同款透明层 80→0）、**hsck 发布页**（同款透明层 82→2，可见链接/按钮 187→187 不变）。
- 电视：有实质变化的只有漫画部落首页（顶栏 4 个，可见 53→49）；漫小肆、hsck 的透明层电视原本就由 isClickTrap 清掉了。
- 其余标为 DIFF 的页（手机 15 页：hanime、jable、18av、xanimu、cableav、hgd、avjoy、superporn 等；电视 3 页：漫小肆章节、cableav 2 页）可见链接数和 fixed 层数都相同，新规则在这些页上**一次都没触发**（无任何 lfFix 记录）。挑手机这 16 页用「原版对原版」重跑，有 8 页同样出现 DIFF——是页面自身动态内容（计时、轮播文字）造成的抖动，不是改动。
- 吃瓜系（51cg1 6 页、chigua、heiliao、hl365）、奇优、zxzj、麦田（8000+ 链接）、gzbzj、pornhub、xhamster、hsck123、漫小肆书页、x99dh 首页：手机、电视全部 SAME。x99dh 收录站点的已存页（含各站发布/入口页）：除上述抖动页外全部 SAME。
- 耗时：同页新旧在同一量级（如麦田 586→576 ms、奇优 124→180 ms 波动范围内）。

**hsck 发布页剩余 2 个 fixed 层**（手机、电视都是这 2 个，均非透明劫持层）：
1. 右下角 50×70 小方块：定位写在 class 的 CSS 里（无内联 style），不透明，含一个空子元素。规则 3 只扫内联 style 含 fixed 的 div，所以不涉及。
2. 底部 70% 黑底横幅：内联写了 fixed，但有子元素和文字，不透明，规则按设计放过。它与之前 xhamster 镜像上的横幅是同一句文案，本次不处理。

## 五、对发布站 / 导航站的影响（Liu 11:21 要求）

- **不碰任何跳转逻辑**：只隐藏元素。onCreateWindow / isTapHijack / isAllowedNewWindowUrl / JUMP_PAGE_JS / mJumpHost / shouldOverrideUrlLoading / CLICK_MARK_JS 全部原样。
- **导航站/发布页上不运行**：以站外链接为主体的页面（站内链接 <20 个或 <25%）整个 lfFix 直接返回——连透明层那条也不跑。导航站的站点卡片（哪怕带 data-id）不会被隐藏。x99dh 首页本身全是 button，站内链接也不够门槛，lfFix 不运行。
- **x99dh 跳转复测**：用当前 1.10.32 的 CLICK_MARK_JS + 新 CLEAN_JS 跑 x99dh 首页，「直接访问」与「优选访问→选线路」两条都照旧产生 own 标记和 window.open（目标地址、jump 判定与 1.10.32 完全一致），33 张卡片按钮全部可见。
- **自动跳转不受影响**：隐藏透明层只是去掉一个触摸目标，不拦 location 跳转、meta refresh、倒计时跳转（这些不经过这些 div）；用户点按正常按钮时反而不会再被底部透明层截走。
- 吃瓜/黑料/每日大赛/hsck 等的发布页、地址页（已存静态页）全部回归：可见链接、按钮不变；hsck 发布页只是底部透明层被清掉。

## 六、保存界面配色与状态栏（仅手机，合并自另一修复；FileTransferActivity）

### 1. 配色
- 现象：羊皮纸、护眼绿主题下「转存到本地源扫描目录」页路径、搜索框、文件夹列表、文件名框等几乎全白，看不清；深棕正常。
- 原因：这是铺壁纸的整页 Activity，布局文字用的是 Material 深色主题的 colorOnSurface（浅色），目录列表用系统 simple_list_item_1；浅色壁纸只换 museTone* 这组属性，这页没用它们。全仓同源问题只此一处。
- 修法：`applyThemeColors()` 末尾新增 `applyLightTone()`，**深色壁纸直接返回、完全原样**；浅色时用项目现成的 museToneText / museToneTextSub（和同页底部按钮、搜索页、设置页一致），给路径、↑、输入框文字/hint/下划线、目录列表项、提示、大小着色。不写死色值。

### 2. 顶部压状态栏
- 原因：所有页面都开了 edge-to-edge，其它铺壁纸整页靠根布局 `fitsSystemWindows="true"` 留出系统栏，`activity_file_transfer.xml` 漏了这一句 → 第一行压在状态栏时间上。
- 修法：根 LinearLayoutCompat 加 `android:fitsSystemWindows="true"`（与 activity_file / activity_folder 同写法，insets 由系统给）。
- **影响：底部按钮栏会上移，让出手势条/导航栏的高度**（和其它页面一致，不再压手势条）；壁纸仍铺满到状态栏下；深浅主题无关。
- 与 WebPlayActivity 改动不重叠。

## 七、检查

- 两端 WebPlayActivity、FileTransferActivity javalang 语法检查 OK；新增 Java 行的字符串字面量逐行检查，都在本行闭合；改后 Java 重新抽出的 CLEAN_JS 就是上面测过的 JS。
- 两个 fix.diff 打到远端基线后与包内文件逐字节一致；themefix 的基线已对照远端 main e358a7a 核实。
- build.gradle 只改 versionName（1.10.32→1.10.33、1.8.30→1.8.31）。
- **未编译**（沙箱无 Android 构建），靠云端编译。

## 八、风险 / 需实机确认

1. 漫画部落首页：蓝灰两块、顶栏 4 个都没了；底部点按不再乱跳；分类、卡片、翻页、搜索正常。
2. 漫小肆章节页、hsck 发布页：顶部/底部透明层清掉后，正常点按与自动跳转照旧。
3. x99dh 两种跳转、各发布页自动跳转照旧。
4. 手机「转存」页：羊皮纸/护眼绿下文字清楚、深棕不变；第一行不再压状态栏；底部按钮栏上移一点。
5. 混淆脚本若在真机上另插广告，本次未覆盖。
6. 门槛「站内链接 ≥20 且 ≥25%」：站内链接很少的小站上，这三条都不会运行（宁可漏，不误伤导航站）。
