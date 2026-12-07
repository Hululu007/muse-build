# 撤除图文/漫画推送：对照清单（供与 Liu 自己的回退版逐项比对）

基线：手机 muse-build main 78ed02f（1.10.37）→ 1.10.38；电视 leanback-push fe19cbe（1.8.35）→ 1.8.36。
做法：以当前版本做减法。取 1.10.30/1.8.28 那次提交里「推送漫画 + 吃瓜三态」的部分（= 1.10.29/1.8.27 + 肉视频修复 → 1.10.30/1.8.28 的差），整段反向打回当前文件。补丁 0 偏移误差（fuzz 0）全部打上；之后 1.10.31～1.10.37 / 1.8.29～1.8.35 对这个文件的所有改动（手机 69 行、电视 74 行）在新文件里原样都在（已逐行核对）。
**只改了两个文件：WebPlayActivity.java + build.gradle（只改 versionName）。** 阅读器、VideoActivity 等一律不动。

行号均为改动前文件（手机 78ed02f / 电视 fe19cbe）里的行号。

## 手机 app/src/mobile/.../ui/activity/WebPlayActivity.java（5464 → 4886 行，+8 / −586）

| 位置（旧行号） | 所在方法 | 摘除内容 |
|---|---|---|
| 2297–2298 | initWebView | `addJavascriptInterface(new PicSinkBridge(), "musePicSink")` 及注释 |
| 3747 | probePageInfoCollect | `collectPushFeed();`（每次探针顺带跑图文探针） |
| 3988–4537 整块 | — | 常量 PIC_FEED_JS（3998）、PIC_CAPTURE_JS（4040）、COMIC_FETCH_JS（4064）；接口 PicsCallback（4097）；常量 PUSH_PICS_KEEP / PUSH_PICS_MAX / PUSH_PICS_MAX_BYTES / PUSH_PICS_TIMEOUT_MS（4101–4104）；字段 mPushFeed、mPushFeedPage、mPushFeedEps、mPushFeedEpsPage、mPushFeedKind、mPushFeedPreparing、mPicCap*（Token/Dir/Total/Bytes/Files/Started/Urls/Done/Timeout/Handler/ToastAt/Io）（4106–4124）；方法 collectPushFeed（4127）、hasPushFeed（4144）、pushFeedReady（4148）、joinPics（4152）、preparePushFeed（4162）、preparePushFeedImgs（4190）、completeComic（4218）、pollComic（4250）、buildPushFeedEps（4287）、pushFeedHeaders（4321）、mergePushFeed（4333）、playFeedOnly（4362）、startPicCapture（4393）、finishPicCapture（4422）、prunePushPics（4447）、内部类 PicSinkBridge（put/step/end，4468）、pageResolvePics（4522） |
| 4549–4550 | updatePushButton | `if (hasPushFeed()) show = true;`（图文页也亮推送钮） |
| 4556–4561 | playNative | 点推送先 preparePushFeed（取图）再回调 playNative；漫画页直接 playFeedOnly |
| 4567 | playNative | `if (!playFeedOnly()) Notify.show(…)` → 恢复为直接提示「当前页面未识别到线路/集数」 |
| 4592、4605、4644、4650 | resolveSubPagesAndPlay | 同上，恢复为直接提示（4 处） |
| 4722、4760 | continuePushPlay | 同上，恢复为直接提示（2 处） |
| 5035–5051 | tryDeliverPageResolve | 后台页解析无视频流时现跑 PIC_FEED_JS、交回漫画本话 pics:// 的回退 |
| 5251 | startProbedPlay | `mergePushFeed(mPushProbeLines, episode)` → 恢复为 `mPushProbeLines`（不再把正文/图集集并进线路表） |

## 电视 app/src/leanback/.../ui/activity/WebPlayActivity.java（5667 → 5098 行，+8 / −577）

| 位置（旧行号） | 所在方法 | 摘除内容 |
|---|---|---|
| 2333–2334 | initWebView | `musePicSink` 桥注册 |
| 3765 | probePageInfo | `collectPushFeed();` |
| 3994、4010、4049、4057 | resolveSubPagesAndPlay | `if (!playFeedOnly())` 前缀，恢复为直接提示（4 处） |
| 4121–4670 整块 | — | 与手机同一组常量/字段/方法：PIC_FEED_JS（4131）、PIC_CAPTURE_JS（4173）、COMIC_FETCH_JS（4197）、PicsCallback（4230）、PUSH_PICS_*（4234–4237）、mPushFeed* / mPicCap*（4239–4257）、collectPushFeed（4260）、hasPushFeed（4277）、pushFeedReady（4281）、joinPics（4285）、preparePushFeed（4295）、preparePushFeedImgs（4323）、completeComic（4351）、pollComic（4383）、buildPushFeedEps（4420）、pushFeedHeaders（4454）、mergePushFeed（4466）、playFeedOnly（4495）、startPicCapture（4526）、finishPicCapture（4555）、prunePushPics（4580）、PicSinkBridge（4601）、pageResolvePics（4655） |
| 4684–4685 | updatePushButton | 图文页亮钮 |
| 4691–4696 | playNative | 先取图再推 / 漫画页单推图文 |
| 4707 | playNative | 恢复直接提示 |
| 4797、4865 | continuePushPlay | 恢复直接提示（2 处） |
| 5212–5219 | pollBrowserEpisodeClick | 漫画非当前话：落地页无视频候选时交回 pics://（电视没有 tryDeliverPageResolve，这里是它的对应处） |
| 5461 | startProbedPlay | mergePushFeed → mPushProbeLines |

## 两端未变（字节级核对）
- 文件里所有 JS 字符串字面量行：除了被删的三个常量那 86 行，其余全部逐字节相同。也就是 PROBE_JS、CLEAN_JS（含 lfFix）、CLICK_MARK_JS、VIDEO_PROBE、PROBE_PRELOAD_JS、PUSH_META_JS、JUMP_PAGE_JS 等都没动，推送探针的输出必然和 1.10.37/1.8.35 一样。
- 删掉的声明，在新文件里已没有任何引用（逐个 grep 核对过）。

## 保留的推送相关修复（都在新文件里，未改动）
- 肉视频 MSE 正片清单优先（1.10.30/1.8.28 的 rou 部分：广告流黑名单逐页累积、mPushManifest、pushPreferManifest）
- gz360 `__museDivEps` 多集 + 直链/页面地址回退（1.10.34/1.8.32，PROBE_JS）
- 漫画部落 lfFix（CLEAN_JS，1.10.33/1.8.31）——这是去广告，不是推送，保留
- 黑屏修复 F（1.10.36/1.8.34）
- x99dh 自有按钮跳转（1.10.27–28 / 1.8.25–26）、trapWhy 提速、麦田千集/NB 线修正、gzbzj、push-adapt 六类（A/C/D/E/F/F'/A2/H）
- 翻译（1.10.37/1.8.35）不在这个文件里，不受影响
- plmm HlsAdsParser（1.10.35）不在这个文件里，不受影响

## 阅读器侧：一律不动（没有摘除 pushep 等分支）
理由：这些代码在推送里只能由「feed:1 的正文/图集集」触发，而这类集只由已删的 mergePushFeed / playFeedOnly 生成。删掉后它们永远走不到，是无害的死代码；动它们反而可能碰到 py 源的三态和阅读器路径（这些路径 1.10.32 起已验收）。
- 手机 VideoActivity：applyBrowserLines 里的 `feed` 集分支、firstVideoIndex()、推送下阅读器返回的处理、mReaderPick（1.10.32，py 源也受益）——保留。
- 手机 NovelReaderActivity：startForPush、PUSH_PLACEHOLDER = "pushep://"、翻页到头进下一集——保留（推送下不再有入口）。
- 电视 VideoActivity / NovelActivity 推送分支——保留。
- 两端 ImageActivity 阅读器内切集、StripUnscramble（禁漫条带还原，只认 `|jmsc=` 标记，现在没人再产生这个标记）——保留。
如果 Liu 要连这些也一起摘掉，可以单独再出一版；建议放在之后，避免一次改动面太大。

## 行为变化（相对 1.10.37 / 1.8.35）
- 吃瓜图文帖、漫画页：推送钮不再因为「有图文」而亮；按了提示「当前页面未识别到线路/集数」（和 1.10.29 一样）。
- 吃瓜帖里有视频：只推视频，不再在前面插「正文」「图集」。
- 推送时不再滚动页面取图，不再弹「正在取图 n/N」。
- 旧版本已经存在 cacheDir/push_pics/ 下的图片缓存不会自动删（新版不再读写它），系统清缓存或「清除缓存」即可清掉。

## 补充
- 电视 onPageStarted（清 mPushManifestHeaders 之后、cancelPushProbeRetry 之前）新增 2 行：注释 + `mBinding.pushPlay.setVisibility(View.GONE)`（Liu 方案 §九.3，Liu 13:32 确认要补）。
