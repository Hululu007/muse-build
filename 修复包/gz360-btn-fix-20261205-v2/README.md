# gz360 多集推送修复 + 手机保存页按钮修复 v2（2026-12-05，待 Liu 审核）

> v2 相对 v1 的三处改动见第十一节「v2 变更」。

- 手机主线 **1.10.34**：基线 muse-build `main` 1519f58（1.10.33）
- 电视 push 线 **1.8.32**：基线 muse-build `leanback-push` 6995213（1.8.31）
- 未提交、未构建。每个文件夹里的 `fix.diff` 打到基线上，结果与包内文件逐字节一致（已验证）。
- 改动前的快照在 `~/workspace/musetv/snapshots/20261205-before-gz360/`。

| 文件夹 | 改动文件 |
|---|---|
| 手机主线-1.10.34 | `app/build.gradle`（只改 versionName）、`app/src/mobile/java/.../WebPlayActivity.java`（只改 PROBE_JS）、`app/src/mobile/java/.../VideoActivity.java`（v2：非当前集预挂直链，+4/−1，含 2 行注释）、`app/src/mobile/res/layout/activity_file_transfer.xml`（按钮修复） |
| 电视push线-1.8.32 | `app/build.gradle`（只改 versionName）、`app/src/leanback/java/.../WebPlayActivity.java`（只改 PROBE_JS）、`app/src/leanback/java/.../VideoActivity.java`（v2：同手机，+4/−1） |

签名配置、CLEAN_JS、跳转逻辑和 HttpEpisodeResolver 都没动。VideoActivity 只在 v2 改了 `applyBrowserLines` 非当前集建集那一行（见十一节）。

---

## 一、gz360 为什么只推单集

### Liu 的实机事实（以此为准）
- **详情页就是播放页**，地址是 `/videoDetail/136609`（《两京十五日》，26 集）。
- 选集只改查询参数：点第 02 集会变成 `?episode=2`，并且**整页重载**。
- 26 个选集按钮在 DOM 里是 div，只有文字「01」…「26」和选中状态，没有 href。
- 「上一集 / 选集 / 下一集」也没有 href。没有线路选择器。

### Liu 的代码诊断（已核对，属实）
- 手机 `scanGenPanel` 和电视 `panelEps` 的选集候选只来自 `querySelectorAll('button,a')`，div/span 进不了候选。
- 兜底 `__museUntabbed` 只扫 `a[href]`。
- 电视 `genericTabLines()` 至少要 2 个 tab 才会跑。
- `__museSelfPlay` 只认四种地址：`123-2-5.html`、`/id/123/sid/2/nid/5`、`/vodplay|play|video|vod|v/123-2-5`、查询参数 id+sid+nid 三个齐全。它认不出「路径 id + `?episode=N`」。
- `vid` 的路径正则里没有 `videoDetail`。

结果是探针交出空表，推送只剩当前页这一集。

### 沙箱另外核实到的
gz360 是 Nuxt（Vue2）。整张选集表（含每集 m3u8 直链）在页面的 Vue 组件状态里：直接打开时在 `__NUXT__` SSR 数据里，从首页点进时由站方 JS 解密后写入组件。

## 二、方向 B（嗅探剧集接口）为什么不可行（实测）
1. 直接打开详情页（App 里外部链接、刷新、切源都是这种情况）：剧集表由服务端渲染进 HTML，**页面加载时没有任何剧集接口 XHR**，嗅探不到。
2. 从首页点进：会发 `POST haiwaiapi.1fc8ab0.com/H5/Resource/GetOnePlayList`，但**响应体是加密的十六进制串**，不是 JSON。该站其它接口也是同一套加密。
3. 要让 B 生效，只能全局 hook `JSON.parse` 去拿解密后的明文。这和 1.8.20 DIAG_JS 是同一类风险（拖慢页面、渲染进程崩溃），而且仍然覆盖不了直接打开的情况。所以不做 B。

## 三、修法：一个兜底函数 `__museDivEps()`，两端用同一份

### 入口门：只在常规收表为空时运行（采纳 Liu 方案）
- **手机**：挂在 dplayer 之后，条件是 `genEpsFound===0 && !out.length`。此时 `scanGenPanel` 和 `__museUntabbed` 都已跑完，dplayer 也没出线路。
- **电视**：挂在 `genericTabLines()` 合并之后，条件是 `(!gen || (gen.epsFound===0 && gen.lines.length===0)) && !out.length`。
- 函数内部的第一道门：页面要有正在播放或声明的主视频（`hasMainPlayer()` 或 `mainStream()` 有值），否则直接返回。
- `scanGenPanel`、`panelEps`、`__museUntabbed`、`genericTabLines` 一个字都没改。

### 认选集按钮组：纯结构判断，不看类名、不按域名
满足以下全部条件才算选集按钮组：
- 先用 TreeWalker 只扫文本节点，挑出内容是**纯集号**（1–4 位数字，允许前导 0，如 `01`，两边可有空白）的文本，取其所在 div/span/button 的父级、祖父级作为候选容器（最多 200 个）。
- 候选容器的直接子元素里，纯集号文本的元素要占多数。
- 这些子元素是 div、span 或 button，没有 href，里面没有图片或链接。
- 按钮至少 2 个，占子元素的 80% 以上。
- **容器内没有任何 `<a>`**。
- 「1-26」这类分段器含「-」，过不了纯集号判定，不会被当成集。
- 全部是清晰度名（1080P、高清等）的组不做。

### 排除：防止误认成分页器或评论区
Liu 的方案和 14:05 追加的结构排除**都保留**，命中任意一条就不生效：
- 广告标记或「推荐 / 猜你喜欢」区域（沿用现有的 `hasAdMark` / `inRecCtx`）。
- 容器内有 `form`、`textarea` 或 `input`，或者往上 8 层内有 `form`。
- 容器或它往上 4 层的 class、id、role、aria-label 里有 pag、pager、paging、pagination、page-nav、pages、page-list、page-num、分页或翻页。
  - 按词边界匹配，所以 gz360 的 `detail-page` 不会误中。
- 往上 8 层内有 comment、comments、reply、replies、respond、community 或「评论」。
- 组内或紧邻的兄弟元素里有文字「上一页 / 下一页 / 首页 / 尾页 / 末页 / › / » / ‹ / « / next / prev」。
  - 「上一集 / 下一集」不算翻页字样。
- **集号要从 1 起连续、无重复**（Liu 的写法）。差异和取舍见第五节。
- **必备印证（Liu 的方案）**：当前页自己必须能确认是第几集，否则不认。印证来源有两种：
  - 标题尾部的集号，如「两京十五日 02」；
  - URL 里恰好有一个查询参数的值等于高亮按钮的号（去前导零后比较）。
- 匹配参数时，名字像分页的参数（page、p、pg、pn、pageno、cpage、offset、start 等）不算。

### 当前集怎么判定
- 先用 `isCurBtn` 同款判定：class 含 active、current、cur、selected、on 或 yH，或者有 aria-current / aria-selected。
- 都没有时，再看 class 整词 `select`（v2 新增）：**组里恰好一个按钮带 `select` 才认**；多个按钮都带 `select` 就忽略这一档。
- 同时看按钮内部可见的「正在播放」指示元素。gz360 两样都有：选中按钮 class 含 `select`，里面还有可见的 `i.playing-wave`。
- `select` 与「正在播放」图标都唯一、却指向不同按钮时，判为矛盾、不认（宁缺勿错）。
- 必须**恰好一个**按钮被判为当前集，否则不认。

### 取地址：顺序是 A' → 第一档 → 维持现状（已定案，不做第二档）
1. **A'：读页面框架自己的组件状态，拿到每集直链。**
   - 从按钮组和它的祖先上取 Vue2 `__vue__`（含 `$parent`、`$children`）、Vue3 `__vueParentComponent`、React 的 `__reactProps$` / `__reactFiber$`。
   - 在这些状态里找一个数组，同时满足：长度等于按钮数；≥90% 元素的名称和按钮文字逐个对上；≥50% 元素带 http(s) 的 `.m3u8` 或 `.mp4` 地址。
   - 失配时从 Vue 根组件广度遍历，最多 400 个组件。
   - 命中后每集 url 就是该集直链。缺地址的集 url 留空，Java 侧会跳过，结果是缺位。
   - **v2**：第一档条件同时成立时（URL 恰好一个参数值等于当前集号），每集改为 url=该集页面地址（合成，规则同第一档）+ stream=该集直链。Java 预挂直链、pageUrl 记页面：直链活着照常秒起，失效时按页面地址重解析（见十一节）。裸地址（无参数）维持 v1：url=直链，无后备。
2. **第一档：查询参数合成。** A' 拿不到时使用。条件是当前 URL 里**恰好一个**查询参数的值等于当前集号（参数名不限）。
   - 把这个参数替换成每个按钮的号，生成各集的页面地址。只改该参数的值，路径、host 和其它参数不动。
   - 保持原格式：原值带前导零（如 `ep=03`）时，同宽补零（`ep=01`…`ep=12`）。
   - 当前集的 url 就是当前页地址，Java 会给它配上正在播的流。
3. **维持现状。** 两档都不成就不出线路，和改前一样只推当前集。
   - **已知局限**：gz360 裸地址（默认第 1 集、URL 里没有 `episode`）而且 A' 又失败时，只推单集。这时在网页上切到第 2 集再推送，就能走第一档。
   - 实测 A' 在 gz360 上是成功的，所以这种情况只在 A' 失效时才会出现。
   - Liu 文档里的「第二档站定规则」（`/videoDetail/` 默认参数名 `episode`）**按定案没有做**，以后需要再加。

### 写表格式
- 一条线路，`{sid:'1', name:'选集', cur:1}`，和 `__museUntabbed` 的做法一致。
- 集名用 `epName()` 命名：纯数字转成「第N集」，如 01 → 第1集。非纯数字（如 205 集里的「虚天战纪导演剪辑版下」）保留原文字。
- 每集 `{name,url,cur,id:'',path:''}`，和 `panelEps` 的格式一样。`curEpName` 等于当前集名。
- 手机在 `sorted` 定稿之后接到 `out`。电视接到 `out` 后照常进入后面的流程。

### 本片识别（两端都改）
- `__museSelfPlay` 补了一式：`/videoDetail/(\d+)`（大小写不敏感）+ 查询参数 `episode|ep|nid|num` → `{v:id, s:'1', n:集号}`。
- `vid` 的路径正则补了 `videoDetail`（大小写不敏感）。所以裸地址 `/videoDetail/136609` 也能认出 vid=136609。
- 规则命中且 vid 为空时，vid 取路径最后一段数字。
- 这两处只对路径段含 `videoDetail` 的地址生效。回归里所有已有页面的输出没有变化（见第六节）。

## 四、非当前集怎么取流（逐行核对了 Java 代码）

- **A' 命中（gz360 实测就是这种情况）**：非当前集的 url 是 m3u8 直链，进入 pageUrl。
  - 手机和电视都会先走 `HttpEpisodeResolver` 的「直链快路径」，直接探活并播放。
  - 电视另有 `requestBrowserPageResolve → isDirectPageStream → deliverDirectPageStream`：直链不导航浏览器，直接交回。
  - gz360 的 m3u8 不带 Referer 也返回 200 `#EXTM3U`。
- **第一档命中**：非当前集只有页面地址，没有直链。
  - **手机**：`HttpEpisodeResolver` 解析失败后，走 `tryDeliverPageResolve`。后台浏览器 `loadUrl(?episode=N)`，嗅探站方自己起播的流再交回。整页重载的站正好适合这条路径。
  - **电视（明确核实）：可以播。** 电视 `VideoActivity.resolveWebEpisode` 的路径是：集没有 browserId 时先走 `HttpEpisodeResolver.resolve(pageUrl)`；失败后在 `onFailed` 里调用 `WebPlayActivity.requestBrowserPageResolve(pageUrl)`（push v15 e1）。这一步让后台栈里的浏览器 `applySiteUa` 再 `loadUrl(pageUrl)`，然后 `scheduleBrowserClickPoll` 轮询嗅探，超时 15 秒，并且「落页后主片优先」。
    - 所以电视**不是必须靠 A' 直链**。
    - 前提是后台浏览器还在。用户把浏览器关掉后，`requestBrowserPageResolve` 返回 false，会提示「解析失败」。这一点手机也一样。
    - 之前记录的「电视无集页取流、短剧只推当前集」**和现在的代码不符**：e1 兜底已经存在。
  - gz360 页面 HTML 里的 m3u8 是 `\u002F` 转义写法，`HttpEpisodeResolver` 的 L2 不解这种转义，所以拿不到，会正常落到后台浏览器那一层。这样反而保证了取到的是第 N 集本身。
  - **风险（其它站）**：如果某站页面 HTML 里有明文 m3u8，而那是别的集或预告的流，HTTP 层可能先拿到错的流。这一点需要实机遇到再看。

## 五、「从 1 连续」vs「组内连续」，以及缺集

现在按 Liu 的写法实现：集号必须**从 1 起连续、无重复**。下表是实测出来的差异：

| 情形 | 从 1 连续（现实现） | 若改成「组内连续」 |
|---|---|---|
| gz360 两京十五日 01–26 | 认 | 认 |
| 分段第二段 51–100（mock m7） | **不认**，只推当前集 | 认 50 集，但只有当前段，段外的集认不到 |
| 缺集 1、2、4、5（mock m6） | **不认**，只推当前集 | 「组内连续」也不认；要认就得允许缺号，然后在缺处留空 |
| 评论分页 1–5 | 被结构排除挡住 | 一样被挡住。分页器多数从 1 起，所以「从 1 连续」本身挡不住分页器，主要靠排除规则和必备印证 |

建议：第一版先按 Liu 的写法。若以后要支持分段：
- 「组内连续」放宽本身风险很小，因为有必备印证加分页排除。
- 但分段的问题在于只能拿到当前段，推送语义「一一对应、不多不少」做不到。最好等分段切换的逻辑一起做。
- 缺集同理，可以放宽成「允许缺号，缺处留空」。

## 六、验证（沙箱 headless；不算验收，以 Liu 实机为准）

### 真实 gz360（手机 412 宽、电视 1920 宽）

| 页面 | 结果 |
|---|---|
| `/videoDetail/136609` 直接打开 | 手机、电视都推 **26 集**，第1集…第26集，每集都是 m3u8 直链（A'），当前集 = 第1集，vid=136609 |
| `/videoDetail/201` 凡人修仙传 | 手机、电视都推 **205 集**，最后一集「虚天战纪导演剪辑版下」，当前集 = 第1集 |
| `?episode=2` / `?episode=26` / `201?episode=3` | 见下面两点 |

- 在沙箱里，站方没有按 `?episode=N` 渲染：页面标题仍是「…01」，高亮仍在 01，和 Liu 实机不同。所以这里只能验证「跟页面一致」：跳过主视频门后，同样出 26 集 / 205 集，当前集 = 页面高亮的第1集。
- 首次评估时播放器还没起来（`hasMainPlayer` = 0），所以门挡住了。探针在加载后有重试，播放器起来后就能通过。
- **`?episode=2` 当前集是否落在第2集，需要实机确认。**

### 第一档（无框架状态的 mock，等于 A' 失效）
- **gz360 结构复刻**：span 按钮、`i.playing-wave` 指示、标题「两京十五日 NN」、下方有评论区。
  - `?episode=2`：26 集，当前集 = 第2集，地址 `…/videoDetail/136609?episode=1` … `?episode=26`，vid=136609。
  - `?episode=26`：当前集 = 第26集。
  - 裸地址：**不生效**（按定案只推当前集）。
- `?ep=3` 纯 div 按钮：12 集，当前集 = 第3集，地址 `?ep=1` … `?ep=12`。
- 前导零 `?ep=03&from=x`：12 集，地址 `?ep=01&from=x` … `?ep=12&from=x`，当前集 = 第3集。
- span + 指示元素 + `/videoDetail/555?episode=4`：8 集，当前集 = 第4集。
- **以下都不生效，输出与改前相同**：
  - 无对应参数（`/play/777`，选中 1）；
  - 只有标题印证、没有参数（标题印证通过，但没有可替换的参数，而且 A' 失败）；
  - 清晰度按钮组；
  - **评论分页** `?page=2`（评论区里 1–5 + 选中 2）；
  - 「下一页」紧邻的分页（`?cp=2`）；
  - `.pagination` 容器（`?x=2`）；
  - 参数名 `pg=2`；
  - 缺集 1、2、4、5；
  - 分段 51–100；
  - 无视频页面。

### 回归
- push26/stage2 全集（push25 static + push26 static2 + push25 mocks），手机、电视各一份新旧比对：**128 组相同，0 差异**。
  - 覆盖 51cg1、chigua、hl365、heiliao（吃瓜系），mtyy 麦田，gzbzj，zxzj，wdbay，hohoj，pornhub ×2，xhamster，missav，jable，hanime，rou 系，xanimu 等。
- x99dh 导航首页（`x99/home.html`）新旧相同。合计 **130 组相同，0 差异**（手机 65 + 电视 65）。
- 已有站点里**没有一个页面**被新规则命中（强制调用新函数统计，命中数 0）。

## 七、性能
实测（沙箱 headless Chrome，桌面 CPU；手机实机大约慢 2–4 倍）：

| 场景 | 新代码耗时 |
|---|---|
| 已有站点 65 页 × 手机/电视（实装路径：门槛 + 可能的函数调用） | 中位 1.2 ms，90% 分位 3.1 ms，最大 17.6 ms；其中 56/130 次 < 0.05 ms（有线路，门槛一比较就跳过） |
| 同上，但强制调用新函数（最坏情况：所有页都当成空表） | 中位 1.7 ms，最大 11.8 ms，命中 0 |
| gz360 两京十五日 26 集（触发，A'） | 首次 5–35 ms（含冷启动），再次 3–5 ms |
| gz360 凡人修仙传 205 集（触发，A'） | 首次 7–18 ms，再次 4–5 ms |

原型的第一版是「全 DOM 元素逐个取 textContent」，在 pornhub 等大页面上空跑要 15–30 ms。所以改成了现在的「只扫文本节点 + 先找候选再查主视频」，同样页面降到 1–9 ms。

- **运行时机**：PROBE_JS 只在两种时候运行：页面加载后的推送探测（含少量重试），以及点推送的时候。它**不在** CLEAN_JS 的周期清理里（手机每 2 秒、电视每 5 秒那一套），所以不会带来持续卡顿。
- **门槛顺序**（便宜的在前）：
  1. 已有线路或集数时（`genEpsFound > 0`、`out` 非空），只做一次比较就跳过，函数根本不会被调用。
  2. 用 TreeWalker 扫文本节点，只挑纯数字文本，一般页面只有几个到十几个候选。
  3. 找到候选按钮组之后，才调 `hasMainPlayer()` / `mainStream()` 查主视频（这两个各约 2–6 ms，所以放在后面）；没有主视频就不生效。语义和「有主视频才运行」相同，只是先做便宜的。
- **遍历上限**：
  - Vue 根组件广度遍历 ≤400 个组件。
  - 每个元素的 React fiber 向上 ≤8 层；祖先 ≤9 层。
  - 状态对象扫描深度 ≤4，访问对象总数 ≤4000，每个对象 ≤300 个键，每个数组 ≤50 项。
  - 按钮数 ≤3000。

## 八、对现有站点的影响
- 只在「常规收表 + dplayer + `__museUntabbed`（手机）/ `genericTabLines`（电视）都是空表」时才运行。已有能出线路的站，函数一行都不执行。回归 128 组 0 差异。
- 本来出空表、只推当前集的站：只有同时满足以下条件才会变成多集：
  - 有主视频；
  - 有纯数字、无链接的按钮组，且从 1 连续；
  - 不在分页、评论或表单区域；
  - 当前集能被标题或 URL 参数印证。
  
  任何一条不满足，就维持现状。
- `__museSelfPlay` 和 `vid` 的补充只对路径含 `videoDetail` 的地址生效。
- 跳转、广告清理（CLEAN_JS）、导航站和发布站的跳转逻辑都没动。

## 九、手机保存页（转存页）按钮修复
只改 `activity_file_transfer.xml`，Java 不动。基线 xml 与 btnfix 的基线 md5 相同。

**原因**：底部栏三个可见的 MaterialButton 都是 `0dp + weight=1`、`wrap_content` 高，用的是 M3 默认样式：左右内边距各 24dp、14sp 字号、允许多行。
- 412dp 宽时，每个按钮放字宽约 81dp。「新建文件夹」「保存到这里」5 个字，系统字体放大约 1.15 倍以上就折成两行。360dp 宽时，1.0 倍字体也会折。
- 折行的按钮更高。横向 LinearLayout 默认按基线对齐，单行的「取消」被往下推，三个按钮高度和顶端都不齐。

**修法**：
- 底部栏 `baselineAligned=false`。
- 高度固定 56dp，上下 inset 6dp，可见胶囊 44dp。
- `maxLines=1` + `ellipsize=end`（v2），左右内边距 8dp。
- `autoSizeTextType=uniform`，从 14sp 起，最小 9sp。
- 按钮之间各 3dp 间距。
- 颜色、背景和圆角都没动。

**尺寸核算**：放字宽 =（屏宽 − 24）/ 按钮数 − 6 − 16。

| 情形 | 每按钮放字宽 | 1.0 倍字体 | 1.3 倍字体 |
|---|---|---|---|
| 412dp，3 个按钮 | ≈107dp | 5 字 70dp，原样 14sp | 91dp，原样 14sp |
| 360dp，3 个按钮 | 90dp | 原样 14sp | 自动缩到 13sp |
| 360dp，4 个按钮（「选择保存位置」可见） | 62dp | 缩到 10sp | 9sp × 1.3 仍超，末尾显示「…」（v2 已加 `android:ellipsize="end"`；v1 没设，这种极端组合实际是直接裁切，不是省略号） |

## 十、风险与需要实机确认的项
1. 《两京十五日》`/videoDetail/136609` 直接打开、`?episode=2`、`?episode=26` 三种方式推送，都是 **26 集**；落在网页当前集（01 / 02 / 26）。
2. 《凡人修仙传》`/videoDetail/201` 推送 **205 集**。
3. 推送后在播放页**点任意集都能播**。A' 直链应当秒起；如果走了第一档，手机和电视都会由后台浏览器加载 `?episode=N` 取流，最多等 15 秒。
4. **电视**（1.8.32）同样是 26 集 / 205 集，换集能播。若在推送后关掉了网页浏览器，非直链集会提示解析失败（已有行为）。
5. 已知局限：裸地址第 1 集且 A' 失效时只推单集，切到第 2 集再推即可。
6. 其它站的风险：「HTML 里有别集明文流」的整页重载站，HTTP 层可能先取到错的流（见第四节）。
7. 手机保存页底部三个按钮：同高、顶端对齐、不折行（大字体下也看一下）。
8. 本包未编译。Java 字面量已逐行检查（每行本行闭合），javalang 解析通过；唯一报错是基线就有的 `instanceof` 模式匹配行，与本次无关。

---

## 十一、v2 变更（2026-12-05，按 Liu 15:33 三条审核意见）

版本号不变：手机 1.10.34 / 电视 1.8.32。仍未提交、未构建。基线未变（main 1519f58、leanback-push 6995213，开工前用 git ls-remote 复核过）。

### 1. 当前集判定加 `select`（两端 PROBE_JS，`__museDivEps` 内）
- 原有 class 名单 active/current/cur/selected/on/yH、aria-current、aria-selected **一个都没动**，仍然最先判定。
- 名单里一个都没命中时，统计组内 class **整词**为 `select` 的按钮：
  - **恰好一个**带 `select` → 认它为当前集。
  - **零个或多个**带 `select` → 忽略这一档，照 v1 往下走：「正在播放」图标唯一 → URL 参数 / 标题印证。
- 额外加了一道矛盾检查（Muse 自加，提请审核）：`select` 唯一、「正在播放」图标也唯一，但二者指向**不同**按钮时，整组不认，不出线路（宁缺勿错）。gz360 两者指向同一按钮，不受影响。
- 「整词」指 `select` 是 class 里独立的一个词；`selected`、`select-item`、`unselect` 都不算（`selected` 本来就在原名单里）。

### 2. 手机保存页四个按钮加 `android:ellipsize="end"`
- `activity_file_transfer.xml` 底部 4 个 MaterialButton 都加了。其余属性与 v1 相同。
- 更正 v1 第九节的说法：v1 只设了 `maxLines=1`，没设 ellipsize，所以极端组合（360dp、4 个按钮、1.3 倍字体，缩到 9sp 仍放不下）实际是**直接裁掉末尾**，不会显示省略号。v2 加了 ellipsize，这种情况下末尾才显示「…」。正常情形（412dp/360dp、3 个按钮）不触发，和 v1 一样完整显示。

### 3. A' 直链 + 页面地址后备
**条件**：A' 命中（读到框架状态里的每集直链），**并且**第一档条件同时成立（URL 里恰好一个参数的值等于当前集号，例如 `?episode=2`）。

**探针输出**（这种情况下每集）：
- `url` = 该集页面地址：只把那个参数换成该集号，前导零按原宽度保留（`ep=03` → `ep=01`…），其它参数、路径不动。当前集 url 就是当前页地址。
- `stream` = 该集直链（新增字段）。
- 线路 mode 记为 `state+page`。

**Java 改动（只此一处，两端对称，各 +4/−1，其中 2 行是注释）**：`VideoActivity.applyBrowserLines` 里非当前集的建集分支，原来 `Episode.create(name, "")`（url 空、只记 pageUrl），改为：探针给了 `stream` 且以 http 开头时，`Episode.create(name, stream)`，pageUrl 仍是 `url`（手机变量名 `url`，电视 `pageUrl`）。没有 `stream` 的集（现有所有站、所有其它探针路径）和原来完全一样——现有探针都不输出 `stream`（已 grep 核对）。WebPlayActivity 存探针 JSON 是原样存（`storePushProbeLines` 直接存 json 字符串），`stream` 字段能带到 VideoActivity。

**之后的播放路径（按现有代码逐行读的，没有改）**：
- 点非当前集 → `VodPlaybackController.requestPlayer`：url 是 http 且有 pageUrl → `probeStoredStream`（push v4，Referer = 页面地址）。
  - 直链活着 → 直接播，和 v1 秒起一致。
  - 直链失效 → `resolveWebEpisode`：因为 url 非空，跳过 browserEpId 分支 → `HttpEpisodeResolver.resolve(pageUrl)` → gz360 的页面 HTML 里只有 `\u002F` 转义的地址，HTTP 层解不出（15:40 左右用 curl 核对过 `?episode=3` 的 HTML）→ `requestBrowserPageResolve(pageUrl)`（push v15 e1，后台浏览器加载 `?episode=N`，最多 15 秒，嗅站方自己起播的流）→ `episode.setUrl(新流)` 再播。手机有 `probeReparseTried` 防重入，只重解一次。
- 前提和 v1 一样：后台浏览器还在。关掉浏览器后直链失效的集会提示解析失败。

**不变的情况**：
- **裸地址**（如 `/videoDetail/136609`，URL 没有集号参数）：第一档不成立，维持 v1：`url` = 直链，没有页面后备。真实 gz360 复测确认：裸地址 26 集，url 都是直链，无 `stream`。
- A' 没命中：和 v1 一样走第一档纯页面地址，或者不出线路。
- **某集在框架状态里没有直链**：仍是 url 留空 → 缺位（v1 语义，没改）。如果 Liu 希望这种集在第一档成立时退而用页面地址（让后台浏览器去取），是一行改动，需要再说。

### v2 验证（沙箱 headless；不算验收，以 Liu 实机为准）
- **基线复核**：远端 main / leanback-push 头与 v1 基线相同。改动前快照补存了两端 VideoActivity 原件（`snapshots/20261205-before-gz360/`）。
- **Java**：四个改动的 Java 文件逐行检查，没有跨行的字符串字面量；javalang 解析通过（把基线就有的 `instanceof` 模式匹配写法临时去掉后解析，与本次无关）。
- **PROBE_JS 抽回比对**：从两端 Java 解码出 PROBE_JS，与测试用 JS 逐字节一致；把 v1 包 PROBE_JS 里的 `__museDivEps` 整段换成 v2 版，结果与 v2 包完全一致（说明 PROBE_JS 只有这一个函数变了）。
- **全量回归**（push26/stage2 全部静态页 + x99dh + v1 的 gz 型 mock，共 81 页，手机/电视各三版：基线、v1、v2，对**完整探针输出 JSON** 逐字比对）：
  - v1 → v2：81 页 × 2 端 **全部一致**。
  - 基线 → v2：只有 6 个 gz 型 mock 有差别（m1、m2、m9、g1、g2 出线路，g3 补 vid），和 v1 相对基线的差别完全相同。0 意外差异。
- **fix.diff**：两端 fix.diff 都按快照基线重新生成，打回基线后与包内文件逐字节一致；build.gradle 的差别只有 versionName 一行。
- **真实 gz360**：见下方「v2 真实站复测」。
- **未做的验证（需说明）**：本轮给第 1、3 条准备的新 mock 页（只一个 select / 全部带 select / gz 结构 / 直链 404 回落等）在生成时被运行环境的安全检查拦下，按规定没有加载、也没有拿它们测试。所以 **`select` 唯一/多个的分支、`state+page` 输出格式、直链失效回落页面解析这三条，没有 mock 实测**，只有代码阅读和回归「不变」的证据。直链失效回落这条本来也只能实机验（沙箱没有 App 播放链）。

### v2 真实站复测（2026-12-05 约 15:55–16:02，headless，手机/电视两版探针）
| 页面 | 视口 | 结果 |
|---|---|---|
| 两京十五日 `/videoDetail/136609`（裸地址） | 412 / 1920 | 1 条「选集」线路，**26 集**，当前集第1集；每集 url 为直链，无 `stream`（裸地址维持 v1，符合预期） |
| 凡人修仙传 `/videoDetail/201`（裸地址） | 412 | **205 集**，当前集第1集，末集「虚天战纪导演剪辑版下」；url 为直链，无 `stream` |
| `136609?episode=2`、`201?episode=3` | 412 / 1920 | 沙箱里页面实际渲染的是第 1 集（标题「… 01」，播放器也没起），与 URL 的集号对不上，按规则**不出线路**——不会放错集；与 v1 在沙箱里的表现完全相同 |

- 裸地址第 1 集在这些页面上本身就靠 `select` + `playing-wave` 认出当前集，结果与 v1 一致。
- `?episode=N` 的 `state+page`（直链 + 页面后备）格式在沙箱真实站上**出不来**（沙箱渲染不到第 N 集），只能 Liu 实机看。

### v2 性能（真实 gz360，`__museDivEps` 单独计时）
- 两京十五日（26 集）：首次约 5.8 ms，二次 4.8–5.6 ms；整段 PROBE_JS 首次 49 ms（含冷启动），之后 10–17 ms。
- 凡人修仙传（205 集）：首次约 25 ms，二次约 7 ms。
- `?episode=N`（不出线路）：2–4 ms。
- 只在常规收表为空时才跑，回归 81 页里已有站点的输出与 v1 全同，已有站点额外开销与 v1 相同（v1 实测中位 1.2 ms）。

### v2 需要 Liu 实机确认
1. 两京十五日：裸地址、`?episode=2`、`?episode=26` 三种推送都是 26 集，落在网页当前集（01 / 02 / 26）。
2. 凡人修仙传 205 集；点任意集都能播（直链秒起）。
3. 在 `?episode=N` 页推送后，换集照常秒起（直链有效时与 v1 一致）。直链失效时（例如过一段时间签名过期）换集应当回到页面地址、由后台浏览器取到**对应那一集**（最多 15 秒）。
4. 电视 1.8.32 同上。
5. 手机保存页四个按钮：大字体、窄屏下不折行，放不下时末尾显示「…」。
6. 本包未编译。
