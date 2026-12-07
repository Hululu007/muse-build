# MuseTV 电视版两处修复（推送线 leanback-push）

仓库/分支：Journey4U/muse-build  leanback-push
每个文件夹里的文件按仓库路径放置，覆盖到对应位置即可；fix.diff 是该次的完整改动对比。
两次都只改了 versionName，签名配置未动。

## 1-垫条修复-v1.8.11（1.8.10 → 1.8.11）
- 提交：83f8648（父 a1c2359），同步自主线手机 1.10.24（89dd89e）
- 构建：Actions #192，tag leanback-build-192-1；Liu 2026-12-03 02:17 真机验收通过
- 文件：app/src/leanback/.../ui/activity/WebPlayActivity.java、app/build.gradle
- 内容：网页播放页去广告脚本 kill() 前加 __museSpacer / __museEmptySpacer：
  页面顶部、全宽、padding-top ≥24px、内部没有视频的占位垫条（如 P 站 .bottomNav），
  不再整块删除，只清空里面的内容并标记 data-muse-spacer="1"。
  原来删掉垫条后内容整体上移，吸顶热词栏盖住播放区顶部（播放区“矮了一截”）。

## 2-源搜索修复-v1.8.12（1.8.11 → 1.8.12）
- 提交：d66f892（父 83f8648）
- 构建：Actions #193，tag leanback-build-193-1；Liu 2026-12-03 10:16 真机验收通过
- 文件：app/src/leanback/.../ui/dialog/SiteDialog.java、app/build.gradle
- 内容：applyFilter() 原判断 filterRecycler 不可见才切换，但新建的结果列表默认可见，
  完整列表从未隐藏，两表各占一半宽并排（结果挤在右侧、焦点进不去）。
  改为：完整列表没隐藏或结果列表没显示时就切换；焦点原在完整列表里则移到第一个结果。
  清空关键字恢复完整列表（原逻辑）；点击结果传的是 Site 对象，切源不会错位。
