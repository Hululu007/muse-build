# 推送图文：阅读器选「正片」切不到视频 修复（手机 1.10.32 / 电视 1.8.30）

基线：手机 main `4b201a9`（1.10.31）、电视 leanback-push `bb7a40a`（1.8.29）。只改 VideoActivity 一个文件和 build.gradle 的 versionName。未编译、未提交、未构建。

## 现象（Liu 2026-12-05 09:15 录屏）
- 正文或图集的「目录」里点「3.正片」：阅读器关掉，又立刻被拉起来。录屏 13.7 s 点正片后正文页重新滑入；17.4 s 再点，详情页一闪（选中的是「图集」），随后图集页被拉起。
- 图集最后一话点「下一话」，结果一样。
- 正文 ↔ 图集互切正常。

## 原因
阅读器本身没问题：选正片时它按 `episode_position=2` 回传 RESULT_OK，VideoActivity 也执行了 `selectEpisode(正片)`。问题出在回到详情页以后：

1. 系统先调 `onActivityResult`，再调 `onResume`。
   - 手机：`VideoActivity.java:3534` 执行 `mVod.selectEpisode(正片)`。
   - 电视：对应位置是 `:3113`。
2. 正片带 http 地址和 pageUrl，所以 `VodPlaybackController.requestPlayer` 走 `probeStoredStream`（main `VPC:615`，tv `:606`）。这一步在后台线程探活，是异步的，期间不设置 pendingRequest。
3. 接着执行 `PlaybackActivity.onResume`（`:606`），进入 `resumePlayback`，判断 `shouldReclaim()`。
   - 这次推送一直只开过阅读器，播放器从来没拿到本集的 PlaySpec。
   - 因此 `isOwner()` 为 false（`PlaybackActivity:131`，播放器的 key 不等于 historyKey），于是走 `onReclaim()`。手机在 `:3276`，电视在 `:2867`。
4. `onReclaim()` 调 `mVod.refresh()`（VPC main `:415` / tv `:406`）。
   - refresh 用 `restorePlaybackSelection(playingRequest)` 把选中恢复成上次在播的正文或图集，然后重新发起请求，阅读器就又被拉起来了。
5. 正片的探活回调（VPC main `:643` / tv `:634`）发现 `!episode.isSelected()`，直接 return。结果就是正片什么都没播。

为什么正文 ↔ 图集正常：这两个集走 `requestPlayerContent`，会同步设置 pendingRequest，同时把 playingRequest 清掉。refresh 因此恢复不到旧集，重发的仍是刚选的那一集。

电视走的是同一条路径，会有同样的问题。区别只在入口：
- 电视的正文页里选正片：`NovelActivity.dispatchEpisode`。推送时 siteKey 为空，走 `returnPosition`。
- 电视的图集页里选正片：结果先回到 NovelActivity，再由它 `returnPosition`。
- 两条最后都落到 `VideoActivity.onActivityResult` 里的 `selectEpisode`，再到 `onResume`，再到 `onReclaim`，再到 refresh。
- 电视的 PlaybackActivity 与手机完全相同，探活逻辑也一样。

## 修法（手机、电视对称，各约 15 行）
VideoActivity 新增字段 `mReaderPick`：
- `onActivityResult` 在 `selectEpisode` 之前，把阅读器选中的集记到 `mReaderPick`。
- `onReclaim()`：如果 `mReaderPick` 仍是当前选中集，就不执行 refresh。这一集已经在 selectEpisode 里起播了，探活或现解完成后会自己播放。否则照旧 refresh。
- 新增 `onResume` 覆写：在 `super.onResume()` 之后清掉 `mReaderPick`。这样它只管这一次回到详情页，不影响以后的回收。

正片起播后播放器 key 等于 historyKey，`isOwner` 恢复为 true。返回链不变：正片按返回关掉详情页，回到浏览器原帖。阅读器没选集就返回时，仍按 1.10.31 / 1.8.29 的逻辑 finish 回浏览器。

## 风险
- 只影响「阅读器回传选集后回到详情页的那一次 onResume」。普通 reclaim，比如被别的页抢走播放器后再回来，仍会 refresh。
- 阅读器选正文或图集时，本次也会跳过 refresh。原来 refresh 会对同一集重复发一次请求，现在只发一次，行为上更干净。
- 非推送的漫画或图文源（REQUEST_IMAGE / 阅读器回传选集）同样适用这条逻辑，属于同类修正。
- 原因是根据代码加录屏推断的，沙箱里没能复现，需要 Liu 实机确认。要测的点：
  1. 正文目录选正片：回到详情页并播放正片。
  2. 图集目录选正片：同上。
  3. 图集最后一话点「下一话」：同上。
  4. 正文最后一章点「下一章」：同上。
  5. 正片播放中按返回：回到浏览器原帖。
  6. 正片播放中再选正文或图集：阅读器能正常打开，返回后回到浏览器。
- 如果正片的地址已经失效，探活会走现解（HttpEpisodeResolver 或后台浏览器），起播会慢几秒。这是原有逻辑，不在本次改动范围内。

## 检查
- javalang 语法检查通过（4 个文件：基线和改后的手机、电视各一）。
- 跨行的 Java 字符串字面量为 0。本次改动不含任何字符串字面量。
- build.gradle 只改了 versionName：手机 1.10.31 → 1.10.32，电视 1.8.29 → 1.8.30。签名配置未动。
