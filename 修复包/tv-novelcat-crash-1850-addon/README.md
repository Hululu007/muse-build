# 电视 1.8.50 追加修复包（可选）：小说/漫画目录 NovelCatalogDialog 三处崩溃修复

基线：NovelCatalogDialog 1.8.46 版（与 1.8.50 选集回退包里未动的版本相同）。
只出包，未提交、未构建。改动文件只有 `NovelCatalogDialog.java` 一个；
**不改 build.gradle**——并入 1.8.50 时版本号不变（仍 1.8.50），签名不动，无 xml 改动。
fix.diff 相对 1.8.46 基线该文件。是否并入由 Liu 决定；不并入则 1.8.50 包照原样。

## 背景
1.8.50 选集回退包（tv-epdialog-rollback-1850.zip）保留了三处崩溃修复，
但小说/漫画目录 NovelCatalogDialog 未动。本包把同款三处移植过来。
核过 1.8.46 版 NovelCatalogDialog，三处风险均同构成立（见下）；
遥控/触屏操控逻辑一行不动（不含 1.8.47–1.8.49 的对齐手机操控改动，
本对话框本来也没有那些改动）。

## 风险核实（1.8.46 原代码）
1. **目录活引用**：`names()` 直接 `this.names = names`，无拷贝。调用方传的
   若是阅读器目录活引用，后台刷新/换源原地 clear+重填同一列表时，
   对话框开着、目录被换小，旧页数/下标即越界。成立。
2. **选中回调同步 notify**：`onChildViewHolderSelected`（页签焦点移动）直接
   调 `setPage`，原 `setPage` 同步 `notifyItemRangeChanged`/`notifyDataSetChanged`；
   leanback 选中回调在 `GridLayoutManager.onLayoutChildren` 内部派发，
   撞 layout 抛 `assertNotInLayoutOrScroll`——与 1.8.47 选集实机崩溃同因、
   回调形状相同。成立。
3. **格子绑定无钳制**：`GridAdapter.onBindViewHolder` 里
   `absolute = getPageFrom(page) + pos` 后直接 `catalogLabel(absolute)`，
   内里 `names.get(i)` 无钳制；预取/旧页绑定或目录换小即越界崩。成立。
   附带核过不改的：`RangeAdapter` 绑定走 `getPageTo(global)`，
   内里 `Math.min(..., names.size())` 已兜底，段号越界只会显示怪区间、不崩，
   故不硬改；`flipRanges` 的 notify 在按键/触摸回调里触发、不在 layout 回调中，
   与选集版同理未动。

## 三处改动（与选集版一一对应）
1. **目录快照拷贝**（对应选集 `episodes()`）：`names()` 打开时
   `new ArrayList<>(names)` 拷贝，与后台活引用解耦；显示打开时的目录，
   点选回传的仍是同一序号。null 仍传 null（onStart 空目录自动关照旧）。
2. **选中回调延后刷新**（对应选集 `setPage`/`refreshPage`）：`setPage` 先记状态，
   正在 layout（ranges/grid 任一 `isComputingLayout()`）时刷新延后一帧
   （`post`）并加 80ms 补刷兜底；不在 layout 时立即刷新，手感不变。
   新增 `refreshPage()` 幂等，仍在 layout 时再延一帧，绝不在 layout 中 notify。
3. **绑定下标钳制**（对应选集格子 `onBindViewHolder`）：`absolute` 越界
   （或 names 为 null）直接返回，挡预取/旧页绑定。
另加 `import java.util.ArrayList;` 一行。除此之外与 1.8.46 逐行相同。

## 实机清单（并入 1.8.50 后与选集一起验）
1. 小说目录遥控：左右移焦点切段（格子/高亮对应）、屏边整屏翻（末段按右翻下一屏、
   首段按左翻上一屏）、确定进格子、打开落当前章，不崩不回归。
2. 触屏滑段条：整屏翻到下一屏/上一屏，落点与遥控一致，格子同步切段。
3. 点章跳转：点任意章正确跳到该章并关目录；点段标签切段、焦点进格子照常。
4. 漫画目录同验：漫画阅读器目录（复用本对话框）重复 1–3，点话跳转正确。
5. 长目录连切不崩：千章级目录连点多段、遥控连切多段、连滑段条多屏，
   不崩不卡，段号/章号不错位。
6. 目录刷新时开着：后台目录刷新/换源期间目录开着不崩；关掉重开是新目录。

## 校验
- JDK 17 替身类（rollback/stub/，未补新替身）类型检查编译通过（-encoding UTF-8）。
- 与 1.8.46 文件逐行比对：差异只有上述三处崩溃修复（+ArrayList import），
  遥控/触屏逻辑一行不动。
- fix.diff 0-fuzz 打回 1.8.46 基线逐字节复现。不等于云端完整编译，未实机验收。
