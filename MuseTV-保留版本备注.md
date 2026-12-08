# MuseTV 保留版本备注

更新：2026-12-08。本文件两部分：**一、现行基线**（四条线：主线、push 推送线、vesper、side 支线；disguise 线已废除）；**二、历史保留集**（2026-10-26 Liu 定，永久保留，清理不得删）。本文档在公开仓 Journey4U/muse-build 与私仓 Journey4U/muse 的全部现行分支同版同步（公开仓 5 个、私仓 7 个含 side 两分支，私仓 `signing` 只作存储、不放文档）；基线或保留集再变时，同步更新本文档。2026-12-02 按 Liu 令重写现行基线，2026-12-08 更新至手机主线 1.10.45 / 电视 1.8.51 验收（壳翻译日译中）。修复包原件存档在公开仓 muse-build main 的 `修复包/` 目录（只存 main 一处，索引见该目录 README）。配套文档：《MuseTV-经验教训手册.md》管经验规矩，本文档管版本。

## 一、现行基线

### 线路与分支（2026-12-02 Liu 定）

- 现行只有四条线：**主线**、**push 推送线**、**vesper**、**side 支线**。**disguise 线已废除**（Liu 2026-12-02）。
- **主线只有手机版（main），没有电视版**（Liu 2026-12-02）：需要打包电视版时，直接去 push 线，统一从 `leanback-push` 打包。

| 线 | 手机分支 | 电视分支 | 所在仓库 |
|---|---|---|---|
| 主线 | main | —（无电视版；电视版去 push 线打包） | 公开仓 + 私仓 |
| push 推送线 | push | leanback-push | 公开仓 + 私仓 |
| vesper | mobile-v119-vesper-local | leanback-v2-vesper-local | 公开仓 + 私仓 |
| side 支线 | m106-p2pfree | v41-p2pfree | 仅私仓 |

已删除分支（Liu 2026-12-02 下令，删前已记录各自最后提交，可按提交原样恢复）：

- 17:15：公开仓 `disguise-geckoview`；私仓 `mobile-netinfo-always-on`、`traffic-up-down`。
- 19:31：公开仓、私仓的 `main-leanback`（disguise 遗留，与 leanback-push 不一致，不算现行线）。
- 旧版文档所列 `mobile-disguise`、`leanback-disguise` 两分支，现已不在任一仓库中。

### 编号与命名规矩

- 各线**独立编号**，不向别的线对齐；同一条线的手机版与电视版同步编号。公开仓与私仓也各自独立编号。
- versionName 三段式：大结构→主版本、小功能→次版本、界面细微/小修→修订段；小修只抬最后一段。每次更新同步改 `app/build.gradle` 的 versionName，已交付基线不追改。
- 交付文件名用当版专属 ASCII 名（版本 + 线路 + 构建号 + ABI），如 `MuseTV-v1.10.21-mobile-main-b217-arm64.apk`，绝不复用临时名。
- 基线口径：构建成功 + 已交付 + Liu 验收通过才是基线；每批改动叠在上一批已验收版本上，不夹带、不跳版。
- 「最新版」口径（2026-11-06 Liu 立规）：验收通过就是最新版，哪怕那条线没出包。要「最新 X 发给我」而该版未出包时，先出包再发，不许拿上一个出过包的版本顶替。

### 当前版本表（2026-12-08，验收与同步实查）

| 线 | 端 | 分支 | 公开仓 muse-build | 私仓 muse | 状态 |
|---|---|---|---|---|---|
| 主线 | 手机 | main | **1.10.45** | 1.7.14 | 公开仓 1.10.45 已出包（构建 #248，Release `mobile-build-248-1`），Liu 2026-12-08 08:42 验收通过（壳翻译日译中），主线手机最新版；私仓 1.7.14 为同步版，未构建 |
| push | 电视 | leanback-push | **1.8.51** | 1.4.21 | 公开仓 1.8.51 已出包（构建 #235，Release `leanback-build-235-1`），Liu 2026-12-08 08:42 验收通过（壳翻译日译中），push 电视最新版；私仓 1.4.21 为同步版，未构建 |
| push | 手机 | push | 1.9.25 | 1.6.14 | 同步版（日译中同步自 1.10.45/1.8.51），未编译、未实机；1.9.24 为上一验收版 |
| vesper | 手机 | mobile-v119-vesper-local | 1.10.21 | 1.7.14 | 同步版（日译中同步），未编译、未实机 |
| vesper | 电视 | leanback-v2-vesper-local | 1.9.26 | 1.5.21 | 同步版（日译中同步），未编译、未实机 |
| side | 手机 | m106-p2pfree | — | 1.2.25 | 未跟本轮同步（side 低优先级，Liu 点名才同步） |
| side | 电视 | v41-p2pfree | — | 1.1.21 | 未跟本轮同步 |

分支 HEAD（2026-12-08 记录，仅作回执；动工前以 GitHub 实查为准。本次手册更新提交后各分支 HEAD 会再前进一格，公开仓 main 另有修复包归档提交、再前进一格）：

- 公开仓：main `1f9f2ba`（1.10.45）；push `dcba067`（1.9.25）；leanback-push `de1818a`（1.8.51）；mobile-v119-vesper-local `781ae14`（1.10.21）；leanback-v2-vesper-local `176c03a`（1.9.26）
- 私仓：main `30ed538`（1.7.14）；push `33b15bd`（1.6.14）；leanback-push `52a2fce`（1.4.21）；mobile-v119-vesper-local `cee1dc5`（1.7.14）；leanback-v2-vesper-local `4b0c019`（1.5.21）；m106-p2pfree `82068c3`（1.2.25）；v41-p2pfree `0baa8c3`（1.1.21）

同步口径（2026-12-05 Liu 定）：main、push、vesper 验收修复小同步直接做（版本尾段 +1、保签名、无令不构建）；side 低优先级不必每次跟。同步线未编译、未实机，状态如上表，不得当验收版交付。Liu 在自己电脑上打的包用他自己的版本号，不跟仓库线编号。

### 2026-12-03 至 12-08 批次（逐版过程与失败原因见《经验教训手册》第 14–19 节）

- **12-03**：电视快搜+简介链接（1.8.10 验收）；Pornhub 底部 spacer 修复（手机 1.10.24）；电视源列表搜索（1.8.12）；Pornhub 电视布局手机 UA 改写（1.8.13），虚拟鼠标 1.8.14 试后废除（崩回主页/慢/够不着小链接，回退为 1.8.15）；缩放默认 1920（1.8.16）；半宽问题 1.8.17–1.8.19（1.8.17 按 Mobile 跳过改写是错的、1.8.18 MENU 模式撤下、**1.8.19 验收**：手机 UA 恒改写只设一次+viewport+hsck 两规则）；hsck 广告规则手机 1.10.25 验收；xHamster 电视设置齿轮 1.8.20–1.8.23（1.8.21 结构守卫致 xhamster 首页渲染崩溃、诊断 JS 致吃瓜系卡死，均撤；**1.8.23 验收**）。
- **12-04**：推送探针大修——长集数卡顿（CLEAN_JS 判定顺序，麦田 24 秒→0.56 秒）、单线 3000 集上限、URL sid 线优先（push 手机 1.9.15 验收）；x99dh 不跳转修复（手机 1.10.28 / 电视 1.8.26 验收）；33 站推送普查六类修复（1.10.29 / 1.8.27）。
- **12-05**：漫画/三态推送建成（1.10.30–1.10.33 / 1.8.28–1.8.31；首版构建因生成 JS 字面量拆行编译失败，Liu 审出）；gz360 多集（1.10.34 / 1.8.32 验收）；plmm 广告锚点修复（1.10.35 / 1.8.33 验收，side 未同步）。Rou 短剧、plmm+VPN 按 Liu 令关闭不改。
- **12-06**：黑视频方案 F（1.10.36 / 1.8.34 验收，残余黑屏仍有）；壳翻译（1.10.37 / 1.8.35 验收）；**三态/漫画推送整体删除、只推视频**（Liu 令：加载未完成点推送死机；1.10.38/1.8.36 浏览器侧、1.10.39/1.8.38 阅读器侧）；电视输入法+gz360 电视布局（1.8.37 真机修复成功，1.8.38 含分段长剧与旧表清理，验收）；电视选集对话框 1.8.39 **真机失败**（80dp inset 裁第 5 排、focusOutFront 缺失）→1.8.40 验收，手机 1.10.40 验收。
- **12-07**：小说/漫画目录对话框 1.8.41（电视通过、触屏段条不能滑+网格横拖不回弹）→1.8.42 验收；阅读器轻点显隐工具栏 1.8.43 验收；图片阅读器缩放/平移三轮：1.10.41/1.8.44（条漫去缩放行、横翻捏合+按钮，钳制按视图尺寸空边问题 Liu 审包指出并改按图实际尺寸）→1.10.42/1.8.45（手机锚点公式抵消双指位移、电视加切换按钮；实机双指仍拖不动）→**1.10.43/1.8.46 验收**（真因：手机锁翻页杀触摸事件、电视坐标被缩放倍数除；电视工具栏单行改版）。验收后同步 push/vesper/私仓各线（见上表），side 未跟。
- **12-07 晚**：手机全屏选集后台换表崩溃（push 1.9.23 实机，海贼王 1178 集，活引用被详情晚到换成 436 集、旧 59 段页预取 subList 越界）→快照拷贝+钳制+后台换表自动关选集，**主线 1.10.44（`fca39f9`，构建 #246）18:51 验收**；push 1.9.24（`d26c01b`，构建 #247）19:30 一并验收通过；同步 vesper 手机 1.10.20、私仓 main 1.7.13 / push 1.6.13 / vesper 手机 1.7.13（未构建）。电视选集对齐手机触屏三连败：1.8.47（`6c871d0`，#231）点段崩（leanback 选中回调在 layout 内同步 notify；另 Liu 审出 GridLayoutManager 用错继承线）；1.8.48（`5b66a6b`，#232）延后刷新治崩但落指抑制吞点选、点段不切；1.8.49（`2b0c071`，#233）点段能切、格子滑仍不行。Liu 定方案 3 回退：**电视 1.8.50（`90a4450`，构建 #234 双 ABI）19:14 验收**——回退 1.8.46 形态，与 1.8.46 差异只有三处防崩（快照拷贝、绑定下标钳制、选中回调延后刷新+80ms 补刷）+ArrayList import（Liu 逐行核实），并入小说/漫画目录同款三处防崩；同步 vesper 电视 1.9.25、私仓 leanback-push 1.4.20 / leanback-v2 1.5.20（未构建），side 未动。
- **12-08**：壳翻译日译中。Liu 07:27 问是否只有英译中——接口层四接口源语言全自动识别（谷歌词典 `sl=auto`、微软 `fromLang=auto-detect`、gtx `sl=auto`、appworlds `from=auto`），挡住日文的是判定门 `needs()` 汉字占比 ≥30% 不翻，日文汉字与中文同码位，「進撃の巨人」「東京の物語」被误判中文，实际等于只有英译中。只改 Translator.java（两端逐字节相同）：含假名（平/片/半角）即按日文翻不看汉字占比、单字不翻；纯汉字无假名（如「進撃巨人」）与中文分不开仍不翻（已知取舍）；译文验收 `usableOut` 加严须含中文且不残留假名，防接口原样退回误收挡回退。接口顺序/回退/跳过冷却/缓存/显示范围不变，搜索推送历史收藏仍原文；自定义接口模板写死 en 翻不了日文会回退内置，建议 auto。接口实测：谷歌词典日文「進撃の巨人→进击的泰坦」「葬送のフリーレン→葬礼弗里伦」、韩文「오징어 游戏→鱿鱼游戏」、俄文「Война и мир→战争与和平」（韩/俄判定门本来放行，此前已可翻）；appworlds 日文可翻、俄文原样退回被验收拒继续回退；gtx 沙盒 IP 429（共享出口限流，代码已有 429 跳过 10 分钟）。「・」(U+30FB) 边角：原算假名，中文名「约翰・列侬」会被误判送翻（显示安全：接口原样返回带 ・ 中文被验收拒，四接口轮完显示原文，只浪费请求；中文常用 ·(U+00B7)/•(U+2022) 不在假名范围不受影响）；Liu 提 ・ 只在旁边有其他假名时算假名，定版两头一起改、一处实现——`isKana` 排除 U+30FB，判定门 ・ 单独不触发、译文验收留 ・ 接受、残留其他假名仍拒；代价只有汉字+・ 的日文标题（如「東京・物語」）不翻。样例 32 条全过、替身编译通过、diff 0-fuzz 复现。**主线手机 1.10.45（`1f9f2ba`，构建 #248，Release `mobile-build-248-1`）+ 电视 1.8.51（`de1818a`，构建 #235，Release `leanback-build-235-1`）一次编译通过、校验全过（证书 `0ff9845a…`、0 重复类、残留 0），Liu 08:42 验收通过**；同步 8 线（未构建、side 不动、读回全过）：手机 muse-build push 1.9.25（`dcba067`）、vesper 1.10.21（`781ae14`）、私仓 main 1.7.14（`30ed538`）/ push 1.6.14（`33b15bd`）/ vesper 手机 1.7.14（`cee1dc5`）；电视 muse-build vesper 1.9.26（`176c03a`）、私仓 leanback-push 1.4.21（`52a2fce`）/ vesper 电视 1.5.21（`4b0c019`）。修复包 `translate-ja-20261208` 存档 muse-build main `修复包/`。

### 2026-12-02 批次：吃瓜系 + xhamster 去广告补丁

- 内容（Liu 在其他设备上调试完成的补丁，改 `WebPlayActivity.java`、`AdDomains.java`）：吃瓜系（chigua.com / mrds.com / hl365.com）弹窗、浮标、广告卡片清除；xhamster 顶部横幅（`/ff/out`）、片头广告域名 `mulewosizeseha.com`、跳过按钮、广告后自动播正片、年龄验证自动确认、多清晰度；播放器设置菜单守卫。
- 签名：Liu 的补丁包里 `build.gradle` 切成了调试签名（他自己调试用），合入时一律保留仓库原有正式签名配置，只改 versionName。
- 已合入全部现行分支（两仓），各分支 versionName 按自身编号抬修订段。
- side 支线（m106-p2pfree / v41-p2pfree）代码较旧，为逐段手工移植：缺 xhamster 多清晰度（无所依赖的取流代码）与一处 sspUnlock 菜单守卫（该函数不存在）；未经真机测试。
- 出包与交付：
  - 主线手机 **1.10.21**：Actions 手机构建 #217，Release `mobile-build-217-1`，arm64；Liu 真机验收通过。
  - push 电视 **1.8.9**：Actions 电视构建 #190，Release `leanback-build-190-1`，arm64 + arm32；Liu 2026-12-02 19:27 验收通过。
  - 两包均已校验：包名 com.muse.android.tv、targetSdk 28 / minSdk 24、v1/v2/v3 签名、证书 SHA-256 `0ff9845a…`（CN=MuseTV-fix）、DEX 0 重复类。
- 同日较早交付（补丁合入前）：主线手机 1.10.7（构建 #216）、push 电视 1.8.7（复用构建 #188）。

### 电视构建入口

- `build-apk-tv.yml` 已于 2026-12-02 放回 main（提交 `882f93e`），网页上才显示「Run workflow」按钮；内含守卫：所选分支没有 `app/src/leanback` 即报错退出。网页手动跑电视构建时，分支下拉框须改选 `leanback-push`（或 `leanback-v2-vesper-local`），不要用默认的 main。

## 二、历史保留集（2026-10-26 Liu 定）

保留集：主线手机 v119、电视 v51；支线手机 m106 全屏版、电视 v41 OK 修复版。共 4 个版本、6 个 APK，与《MuseTV-基线说明.md》一致。保留集再变时，同步更新本文档。

### 主线基线（旧编号）

#### 手机 v119——删 P2P

- 文件：MuseTV-v1.0-mobile-v119（删P2P）-dexfix.apk（arm64，80278818 B，sha256 9f602ad3081d24b7cadaa5f895d75a90a0c4c28fd692776527742927afcecd2a）
- 提交：d86ca6d4（父 d439f3ec）
- 构建：手机 #123，Release mobile-build-123-1
- 交付：2026-10-26，验收：2026-10-26 18:50 通过
- 变化：删 P2P 全量（3 个 P2P AAR、Force/JianPian/TVBus 抽取器、forcetech/jianpian/tvbus 死目录，Source 去 3 注册，build.gradle fileTree 改显式只留 customactivityoncrash-2.4.0.aar，manifest 删 ed2k/magnet/jianpian 深链 filter 等，共 43 项 blob diff）；去 PCDN（迅雷 thunder 早已清）；含华为蜘蛛复制修复（Platform.getApplication() + proguard keep）；含全屏上一集/下一集入口、自动播放默认关；MANAGE_EXTERNAL_STORAGE、SYSTEM_ALERT_WINDOW 缺席。
- 地位：主线手机验证通过基线。

#### 电视 v51——OK 键修复

- 文件：MuseTV-v1.0-leanback-v51-arm64（OK键修复）-dexfix.apk（80315566 B，sha256 ed246d05e33a0bf20add95c984c6ed57da038d9eae671a6fea39c6b78b957c4c）；MuseTV-v1.0-leanback-v51-arm32（OK键修复）-dexfix.apk（69260534 B，sha256 a7fee51d0018ae5e16de501b8aa6d26721a31a3d3f83bff20cdb82b655cc34d5）
- 提交：95c6bc82（父 d86ca6d4）
- 构建：leanback #81，Release leanback-build-81-1
- 交付：2026-10-26，Liu 2026-10-26 20:29 定为主线基线（取代 v50）
- 变化：在 v50（删 P2P）基础上只修 OK 键 1 个文件（CustomViewPager.dispatchKeyEvent 照原版 super||g 顺序，先正常分发再走左右边缘翻页；此前 pager 页内按键全被吞，只有 pager 外的首页按钮有反馈）；去 P2P；去 PCDN；含华为蜘蛛复制修复；MANAGE_EXTERNAL_STORAGE、SYSTEM_ALERT_WINDOW 缺席。
- 地位：主线电视验证通过基线。

### 支线基线（旧编号）

#### 手机 m106——删 P2P + 全屏上一集/下一集（#125）

- 文件：MuseTV-v1.0-mobile-m106（删P2P+全屏上一集下一集）-dexfix.apk（arm64，80278818 B，sha256 7ecb2553077c65a985678c3c7cd1f15d761f6c11a84004cfbbfddd0a6936dce2）；上传副本名：MuseTV-mobile-m106-p2pfree-fullscreen-arm64.apk
- 提交：96decef0（m106-p2pfree 分支，父 c40cd5b4）
- 构建：手机 #125，Release mobile-build-125-1
- 交付：2026-10-26，Liu 2026-10-26 20:21 定为支线基线
- 变化：基于 m106（cat_js 解析支持）+ 去 P2P + 只加全屏上一集/下一集入口（复用 checkNext/checkPrev，多集显、单集藏，不加新方法/新串/新类）；去 PCDN；老基线自带的 MANAGE_EXTERNAL_STORAGE 仍在；华为 Platform.getApplication() 修法未带入本支线。
- 地位：支线手机基线。

#### 电视 v41——删 P2P + OK 键修复（#82，已验收通过）

- 文件：MuseTV-v1.0-leanback-v41-arm64（删P2P+OK键修复）-dexfix.apk（80315566 B，sha256 f3124092581ee76c39cd8c09fd672e3e0c2c2420c2a2542699aa50c0705960c1）；MuseTV-v1.0-leanback-v41-arm32（删P2P+OK键修复）-dexfix.apk（69260534 B，sha256 fa299fdd7d868c3a7c0def13b30857cc92502f6ad967a1d074a422687d722d5e）
- 提交：554d1dda（v41-p2pfree 分支，父 e2d5c73d）
- 构建：leanback #82，Release leanback-build-82-1
- 交付：2026-10-26，Liu 2026-10-26 20:10 确认 OK 键修复成功，20:21 定为支线基线
- 变化：基于 v41（首次无配置不卡转圈）+ 去 P2P + 修 OK 键（与主线 v51 同一修法）；去 PCDN；老基线自带的 MANAGE_EXTERNAL_STORAGE 仍在；华为 Platform.getApplication() 修法未带入本支线。
- 地位：支线电视基线。

### 保留集说明

以上 4 个版本为 2026-10-26 20:35 Liu 下令按清单清理后的保留集。已清理的版本：电视 v50、电视 v41（删 P2P，未修 OK 键）、电视 v41 原版（首次无配置不卡转圈）、手机 m106（删 P2P，未加全屏入口）、手机 m106 原版（v106 cat_js 解析支持）——本地文件已移入回收站（2026-11-25 前可恢复），GitHub Release+标签已删（leanback-build-79-1、leanback-build-80-1、mobile-build-124-1），Muse 链接已删 5 条。提交历史未动，原版 v41（991db9d6）、m106（ddf76b17）的树仍可从 Git 取回，仅作文件系统移植历史对照，与现行基线是两回事。

另：2026-10-26 16:35 Liu 纠正——电视 v41、手机 m106 也要保留，今后清理不得再删。Liu 的上传文件与源码备份一律保留，不得删除。
