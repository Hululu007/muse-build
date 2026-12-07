# MuseTV 电视版 快搜 + 简介超链接 修复（leanback-push 1.8.9 → 1.8.10）

- 仓库/分支：Journey4U/muse-build  leanback-push
- 提交：a1c2359（父提交 b41691f）
- 构建：Actions #191，tag leanback-build-191-1
- 验收：Liu 2026-12-02 23:26 真机验收通过

## 文件（按仓库路径放置，直接覆盖到对应位置）
共用代码 app/src/main/（手机、电视共用）：
- model/ViewModelSearchRunner.java：每个源的搜索结果切回主线程逐条交出
- model/SiteViewModel.java：search::postValue 改为 search::setValue（不再合并丢结果）
- playback/vod/VodFallbackPolicy.java：新搜索清空来源；各源结果累加去重（站 key + id）；空结果忽略；片名比对两边都繁转简；只排除同站同 id 的当前影片

电视专用 app/src/leanback/：
- ui/adapter/QuickAdapter.java：新增 setItems() 整表替换
- ui/activity/VideoActivity.java：快搜结果整表替换；「快搜中」提示；结果行自动滚入屏幕；15 秒无结果提示「快搜没有找到其他源」；简介弹窗用 Sniffer.buildClickable 渲染 [a=cr:…] 超链接，点击后搜索并关闭弹窗
- utils/PartUtil.java：去掉纯标点芯片（如「-」）

app/build.gradle：只改 versionName 1.8.10，签名配置未动。

fix.diff：完整改动对比（git diff b41691f a1c2359）。

注意：手机版若要用这三个共用文件，手机 VideoActivity.renderSources 需从 addAll 改为整表替换，否则结果重复。
