# 手机 main 1.10.43：放大后双指拖动查看（修手势拦截）

基线 main 2ad6378（1.10.42）。未提交、未构建。

## Liu 诉求
双指缩放后 / 点击（按钮）缩放后，双指要能滑动显示：图片变大后双指拖动查看左上角等各角。

## 真因（不是公式）
1.10.42 公式已对，但事件根本送不到：
- 放大后 syncPagerInput() 调 ViewPager2.setUserInputEnabled(false) 锁翻页。
- ViewPager2 内层 RecyclerViewImpl 的 onInterceptTouchEvent/onTouchEvent 在输入禁用时直接短路返回 false（AndroidX 源码），挂在内层 RecyclerView 上的 OnItemTouchListener（mPanListener）收不到任何事件。
- 后果：按钮放大后双指/单指平移全死；捏合放大在同一手势内能边捏边移，但手势一结束就锁定，下一段手势拖不动。正是「缩放后双指无法移动」。

## 改法（ImageActivity.java + versionName）
1. 横翻输入恒开，永不禁用；防误翻页只靠 mPanListener 拦截接管（OnItemTouchListener 在 RecyclerView 自身滚动判定之前被问）。
2. 单指平移接管阈值 12dp 改系统 touch slop：同一 MOVE 里监听先于横翻滚动接管，页面不先被拖走；不超过 slop 的点按仍显隐工具栏。
3. 单指平移中第二指落下转捏合（已拦截后拦截回调不再来，在 onTouchEvent 处理 POINTER_DOWN）；三指松一指重定基准不跳。
4. 接管时 requestDisallowInterceptTouchEvent(true) 保险。

## 方向语义
手指往右下拖 → 画面往右下移 → 露出左上角内容；往左上拖露出右下角。1:1 跟手，松手不回弹（平移量保留在 translation，不做回弹动画）。到边钳制按图实际显示尺寸：放大后超出屏幕的方向可拖到图边与屏边齐平，四角都能看；某方向放大后仍不满屏则该方向居中（该边本来就全可见），不推出空边。

## 实机清单
- 按钮放大到 150%/200% 后：双指同向拖，画面跟手；拖到左上/右上/左下/右下四角都能看清，松手停住不回弹。
- 双指捏大后松手，再双指拖动查看各角（1.10.42 这一步是死的，重点验）。
- 边捏边移不跳；单指拖动平移不误翻页；单指平移中加第二指转捏合。
- 未放大左右滑翻页、点按显隐照常；放大时点按显隐照常；重置回 100% 平移归零。
- 条漫滚动、条漫双指平移照旧。

## 校验
JDK17 替身类型检查（新逻辑原文抽取）通过；全文 javac 错误数与基线同为 100（仅缺 Android 依赖）；fix.diff 0-fuzz 复现逐字节一致；手势模拟（方向/四角钳制/锚点）全 PASS。不等于云端完整编译。
