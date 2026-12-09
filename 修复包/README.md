# MuseTV 修复包存档

2026-12-07 Liu 令存档：单独的修复包（含 README 说明、fix.diff、完整改动文件）存入发布仓库 muse-build。**只存 main 分支一处**，不往各线分支重复塞；逐版修复过程、失败原因与验收结果见仓库根目录《MuseTV-经验教训手册.md》第 14–22 节，版本现状见《MuseTV-保留版本备注.md》。

存档方式：每个包解包存为同名目录（原 zip 的 SHA-256 记在下表，可核对原件）；不含 APK、签名密钥与私人文件；包内 `app/build.gradle` 均为仓库正式签名配置（`signingConfigs.release`，无调试签名），仅 versionName 随包版本。pornhub-hsck 包内 2 张 PNG 分析截图为二进制、未存入，其余文件齐全。今后新修复包验收后按同样方式追加本目录并更新下表。

| 包 | 对应版本/内容 | 状态 | 文件数 | 原 zip SHA-256（前16位） |
|---|---|---|---|---|
| [audit-batch1-20261208](audit-batch1-20261208/) | 审计第一批九条（P1-14/1/5/13/10/11/12 + P2-23/2/22，手机 1.10.47 / 电视 1.8.53） | 已验收（2026-12-08） | 16 | `d676907d01c8c524…` |
| [audit-batch2-20261208](audit-batch2-20261208/) | 审计第二批七条 P1（P1-2/3/4/6/7/8/9，手机 1.10.48 / 电视 1.8.54） | 已验收（2026-12-08） | 21 | `c9145fdcefa1e461…` |
| [black-video-fix-20261206](black-video-fix-20261206/) | 黑视频方案 F（手机 1.10.36 / 电视 1.8.34，含未上的后备 A） | 已验收 | 12 | `c55ffb019aa29856…` |
| [epdlg-1840](epdlg-1840/) | 电视 1.8.40 选集对话框 | 已验收 | 5 | `bc720aab9c9161fd…` |
| [epdlg-stale-20261206](epdlg-stale-20261206/) | 手机 1.10.40 旧表清理 + 电视 1.8.39 选集对话框 | 手机已验收；电视 1.8.39 真机失败，被 1.8.40 取代 | 9 | `a016c3112964716a…` |
| [gz360-btn-fix-20261205-v2](gz360-btn-fix-20261205-v2/) | gz360 多集 v2 | 已被 v3 取代 | 30 | `dbbfd6f34a7eb3f6…` |
| [gz360-btn-fix-20261205-v3](gz360-btn-fix-20261205-v3/) | gz360 多集 v3（手机 1.10.34 / 电视 1.8.32） | 已验收 | 34 | `8b4d3cb3f49501e0…` |
| [gz360-btn-fix-20261205](gz360-btn-fix-20261205/) | gz360 多集 v1 | 已被 v3 取代 | 27 | `15f014feb0c97230…` |
| [mhbl-ad-fix-20261205-v2](mhbl-ad-fix-20261205-v2/) | mhbl 广告规则 v2 | 已被后续取代（12-06 三态整体删除） | 9 | `c70e4e05f1f829c2…` |
| [mhbl-ad-fix-20261205](mhbl-ad-fix-20261205/) | mhbl 广告规则 v1 | 已被 v2 取代，后随三态删除 | 7 | `be33de567bd7ec77…` |
| [mobile-epdialog-crash-20261207](mobile-epdialog-crash-20261207/) | 手机全屏选集后台换表崩溃（主线 1.10.44 / push 1.9.24） | 主线 1.10.44 已验收（2026-12-07 18:51）；push 1.9.24 一并验收通过（2026-12-07 19:30） | 9 | `8d9efa0618f4d033…` |
| [mobile-pan-11042](mobile-pan-11042/) | 手机 1.10.42 双指平移公式修复 | 已被 1.10.43 取代（实机事件真因另在） | 4 | `b7961b36f3a7b3e3…` |
| [mobile-pan2-11043](mobile-pan2-11043/) | 手机 1.10.43 双指拖动事件修复 | 已验收（2026-12-07） | 4 | `006098b58143a282…` |
| [mobile-strip-nozoom-11041](mobile-strip-nozoom-11041/) | 手机 1.10.41 条漫去缩放行+横翻捏合 | 已被 1.10.43 取代 | 5 | `803da190270a99ab…` |
| [no-feed-push-20261206](no-feed-push-20261206/) | 删三态/漫画推送浏览器侧（手机 1.10.38 / 电视 1.8.36） | 已验收 | 8 | `433f3690275b9904…` |
| [noreader-20261206](noreader-20261206/) | 删阅读器三态残留（手机 1.10.39 / 电视 1.8.38） | 已验收 | 14 | `e608a907b79c6db1…` |
| [novelcat-1841](novelcat-1841/) | 电视 1.8.41 小说/漫画目录对话框 | 电视通过、触屏问题被 1.8.42 取代 | 5 | `ffe5e7b1cc110239…` |
| [plmm-ad-fix-20261205](plmm-ad-fix-20261205/) | plmm 广告锚点（手机 1.10.35 / 电视 1.8.33） | 已验收 | 53 | `f1dc9ca3b73e39f4…` |
| [pornhub-hsck-fix-v1.8.19](pornhub-hsck-fix-v1.8.19/) | 电视 1.8.19 Pornhub/hsck（附分析资料，2 张 PNG 截图未存入） | 已验收 | 19 | `9fff2672e36de069…` |
| [push-adapt-fix-20261204](push-adapt-fix-20261204/) | 推送多站适配 | 已验收 | 10 | `eec6e63c9d29119c…` |
| [push-comic-rou-20261205](push-comic-rou-20261205/) | 漫画/三态推送 | 已被后续取代（12-06 三态整体删除） | 13 | `945f8d897af0929b…` |
| [push-feed-nav-fix-20261205](push-feed-nav-fix-20261205/) | feed 推送导航 | 已被后续取代（12-06 三态整体删除） | 9 | `6a59f819bba00146…` |
| [push-feed-video-fix-20261205](push-feed-video-fix-20261205/) | feed 推送视频 | 已被后续取代（12-06 三态整体删除） | 7 | `f6136ef15cfb5eac…` |
| [push-probe-fix-20261204](push-probe-fix-20261204/) | 推送探针/长集数卡顿（push 1.9.14/1.9.15 基础） | 已验收 | 13 | `bd8f337726969d1b…` |
| [reader-tap-toolbar-20261207](reader-tap-toolbar-20261207/) | 电视 1.8.43 阅读器轻点显隐工具栏 | 已验收 | 5 | `3a644af7cb4d3e51…` |
| [tabswipe-1842](tabswipe-1842/) | 电视 1.8.42 目录触屏滑动 | 已验收 | 6 | `1ef577743a3f4bc6…` |
| [translate-20261206-v2](translate-20261206-v2/) | 壳翻译 v2（手机 1.10.37 / 电视 1.8.35） | 已验收 | 31 | `e57ce6f7110ad95d…` |
| [translate-20261206](translate-20261206/) | 壳翻译 v1 | 已被 v2 取代 | 29 | `686568946dbd8df0…` |
| [translate-ja-20261208](translate-ja-20261208/) | 壳翻译日译中（手机 1.10.45 / 电视 1.8.51） | 已验收（2026-12-08） | 7 | `6f3ff9d0336e101c…` |
| [translate-reject-20261208](translate-reject-20261208/) | 壳翻译原样退回拒收、继续轮接口（手机 1.10.46 / 电视 1.8.52） | 已验收（2026-12-08） | 7 | `006ab91ddf0ce043…` |
| [tv-epdialog-crash2-1848](tv-epdialog-crash2-1848/) | 电视 1.8.48 选集延后刷新治崩 | 失败（点段不切），被 1.8.50 回退取代 | 4 | `32983e59a4bac932…` |
| [tv-epdialog-rollback-1850](tv-epdialog-rollback-1850/) | 电视 1.8.50 选集回退 1.8.46 形态+三处防崩 | 已验收（2026-12-07 19:14） | 4 | `1db70f6f2204b5f9…` |
| [tv-epdialog-switch-1849](tv-epdialog-switch-1849/) | 电视 1.8.49 选集 dispatch 观察+落点兜底 | 失败（格子滑仍不行），被 1.8.50 回退取代 | 4 | `c5b5a696e721ab6a…` |
| [tv-epdialog-touch-1847](tv-epdialog-touch-1847/) | 电视 1.8.47 选集全部段页签+格子滑翻段 | 失败（点段崩），被 1.8.50 回退取代 | 4 | `a9442af9ae4eaa27…` |
| [tv-ime-gz360-1837](tv-ime-gz360-1837/) | 电视 1.8.37 输入法+gz360 电视布局 | 已验收（后续 1.8.38 完善） | 4 | `8e959d86abe42060…` |
| [tv-modebtn-1845](tv-modebtn-1845/) | 电视 1.8.45 条漫/横翻切换按钮 | 已被 1.8.46 取代 | 5 | `e10b2b95bdfdfc20…` |
| [tv-novelcat-crash-1850-addon](tv-novelcat-crash-1850-addon/) | 电视 1.8.50 小说/漫画目录同款三处防崩（追加包） | 已验收（随 1.8.50，2026-12-07 19:14） | 3 | `8eb406df55b6d97a…` |
| [tv-pan-1846](tv-pan-1846/) | 电视 1.8.46 双指拖动坐标修复+工具栏单行改版 | 已验收（2026-12-07） | 5 | `98ecad2d636198a7…` |
| [tv-pornhub-mobile-ua-fix-v1.8.13](tv-pornhub-mobile-ua-fix-v1.8.13/) | 电视 1.8.13 Pornhub 手机 UA | 已验收 | 4 | `d10a060855eb2e03…` |
| [tv-quicksearch-desc-fix-v1.8.10](tv-quicksearch-desc-fix-v1.8.10/) | 电视 1.8.10 快搜+简介链接 | 已验收 | 9 | `0b051beb60ed43bd…` |
| [tv-single-zoom-1844](tv-single-zoom-1844/) | 电视 1.8.44 横翻缩放+左右滑 | 已被 1.8.46 取代 | 5 | `5b827162d484a025…` |
| [tv-spacer-sitesearch-fix-v1.8.11-v1.8.12](tv-spacer-sitesearch-fix-v1.8.11-v1.8.12/) | 电视 1.8.11/1.8.12 spacer+源列表搜索 | 已验收（1.8.12） | 7 | `f2c3367d3079bbd4…` |
| [tv-xhamster-menu-fix-v1.8.23](tv-xhamster-menu-fix-v1.8.23/) | 电视 1.8.23 xHamster 菜单守卫 | 已验收 | 4 | `0634f8631059d868…` |
