# 电视 1.8.48 修复包：选集点段标签崩溃（layout 中 notify）

基线：leanback-push 6c871d0（1.8.47）。只出包，未提交、未构建。
改动文件：`EpisodeDialog.java` + `app/build.gradle`（只改 versionName 1.8.47 → 1.8.48，签名不动），无 xml 改动。

## 崩溃（Liu 实机，2026-12-07 17:18）
全屏选集点段标签 26-50、51-75 后崩，重开选集也崩。视频抽帧可见：页签焦点已到
51-75、格子还停在 1-20、高亮还在 1-25——崩在切段刷新那一刻，格子没来得及换。
栈：`IllegalStateException: Cannot call this method while RecyclerView is computing
a layout or scrolling`，`ranges`（leanback HorizontalGridView）上
`notifyItemChanged ← onChildViewHolderSelected ← leanback GridLayoutManager
.fireOnChildViewHolderSelected / dispatchChildSelected / onLayoutChildren`。

## 根因
leanback 的 `onChildViewHolderSelected` 不是在 layout 之后回调的，它在
`GridLayoutManager.onLayoutChildren` 内部经 `dispatchChildSelected` 派发。
1.8.47 的选中回调里直接 `setPage()`，`setPage` 里立刻
`rangeAdapter.notifyItemChanged(...)`——在 layout 进行中改 adapter，
撞 RecyclerView 的 `assertNotInLayoutOrScroll`，必崩。
点段标签时焦点先落到新段、触发选中回调（layout 中），所以点哪段崩哪段；
遥控左右移焦点切段走同一回调，同样在 layout 中派发，一并受影响。
（本次触屏联动让点段/焦点切段成为高频路径，问题暴露成必崩。）

## 修法（只改 setPage，拆出 refreshPage）
- `setPage` 先更新状态（page/rangeScreen），随后进来的选中回调/点击看到的已是新段，不重复切段。
- 若页签行或格子正在 layout（`isComputingLayout()`），只记状态，界面刷新
  `post` 延后到下一帧；不在 layout 时照旧立即刷新，手感不变。
- `refreshPage` 执行前再查一次 layout，仍在 layout 就再延一帧，绝不在 layout 中 notify。
- 连续切段合并成一次刷新：页签只刷上次高亮段与当前段两格（notifiedPage 记账），
  格子 `notifyDataSetChanged` + `setSelectedPosition` + 页签行平滑定位都在延后刷新里做。
- 遥控整屏翻（flippingRanges）已对齐屏首，延后刷新时跳过平滑定位（pendingSkipSync 记账），
  不和对齐打架；整屏翻本身的 scrollToPosition/setSelectedPosition 在按键回调里、不在 layout 中，不动。

## 顺查：选集内其他 notify/scroll 调用
- `initView` 的 scrollToPosition/setSelectedPosition/post 对齐：打开时、监听注册前，不在 layout 回调中，安全。
- `flipRanges` 的 scrollToPosition/setSelectedPosition：按键拦截回调中，安全；
  它触发的选中回调进 setPage 时 page 已是目标段，直接返回。
- 格子左右滑 `setPage`：触摸抬起回调中，一般不在 layout；万一撞上 layout，
  新逻辑同样延后刷新，安全。
- 页签点击 `setPage` + `grid.requestFocus()`：点击回调中，安全；
  若焦点先行触发选中回调切了段，点击里 page 已相等、不重复切，焦点照常交给格子。
- `syncRangesToPage` 的 smoothScrollToPosition：只在 refreshPage（已确认不在 layout）里调用。
- `fitGridToWindow` 的 preDraw 改高度：不 notify，返回 false 重绘，安全。
- 注：小说/漫画目录 NovelCatalogDialog 有同构的选中回调+notify，本包未动，
  移植触屏联动时一并按此修法处理。

## 实机清单
1. 全屏选集点段标签 26-50、51-75、远段：不崩，格子切到对应段、高亮跟上、焦点进格子。
2. 重开选集、连续快速点多段：不崩，高亮与格子始终对应当前段。
3. 遥控：左右移焦点切段、屏边整屏翻（落点/对齐照旧）、确定进格子、打开落当前集、5 排全显。
4. 触屏：拖页签行浏览不切段、点段切段、格子左右滑翻段且页签行同步定位高亮。
5. 长集数（如 1178 集）点末段、滑格子连翻多段：高亮段在可视区，不崩不卡。
6. 详情未完/切线路时开选集：不崩（1.8.47 快照拷贝照旧）。

## 校验
JDK 17 替身类类型检查编译通过（stub 已补 isComputingLayout）；fix.diff 0-fuzz
打回 1.8.47 基线逐字节复现。不等于云端完整编译。
