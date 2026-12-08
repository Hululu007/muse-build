# 审计第3批修复包 + wdbay 去广告（手机主线 1.10.49 / 电视 push 线 1.8.55）

基线：手机主线 1.10.48、电视 leanback-push 1.8.54（审计第二批已验收版）。签名不动，build.gradle 只改 versionName 末段 +1。先审，未提交、未构建。

不要第4批：P2-7 SSL 错误放行、P2-11 Exo 强制最高码率、P2-13 全局信任证书一律未动。

## wdbay 去广告（并入）

横幅由 `/static/gdw.js` 注入，旧代码拦 gdw.js/xs.js/xs2.js 却 gate 在奇优站判定（key 含 qiyou / 站名含奇优 / host 含 qiyou），wdbay 三者皆无整条漏过；手机 CLEAN_JS 兜底又因已知嵌套断裂不跑。两端去 gate，按结构化 path 拦：path 含 `/static/` 段且 basename 精确为 gdw.js/xs.js/xs2.js（兼容 js_ 前缀），query 不参与判定，别站 `/js/xs.js`、jquery.min.js 不误伤。电视补 xs.js 与手机对齐。`isQiyouSite()` 整删。加载器若挪出 `/static/` 拦不到，与 `/static/jquery.js` 同取舍。

## 第3批逐条

- **P2-1 CLEAN_JS observer 降频**（两端）：MutationObserver 防抖 100ms→500ms，页面有 video 正在播放时延到 2000ms（进度条样式变化不再高频全量扫）；仍跑同一个 run()，pass 集合不变，手机嵌套断裂未动、死 pass 未复活，定时器与专用 observer 不受影响。
- **P2-3**（两端）：onDestroy 撤 mForceShowWeb，不再滞留持有 WebView/Activity。
- **P2-4**（两端）：探针/CLEAN_JS 异常限频诊断日志（同类 60 秒至多一条，只记异常类名与短消息），不再静默吞。
- **P2-5**（手机）：探针补跑照电视口径延长——快补跑后仍无表且 MacCMS 播放页或 tab 待定时每 5 秒补跑，最多第 14 次约 60 秒；探到表/切页/销毁即停。手机 PROBE_JS 不产 tabsPending，用独立标志位承载。
- **P2-6 电视 IME 点按优化：跳过。** 已验收的 IME v2 行为（落指取焦、抬指检查、MENU 收键盘）判定输入框靠焦点检查，点按前无法可靠预判目标是否为输入框，硬改有回归风险；代价有界（每点 2 个延迟任务），不值。
- **P2-8**（两端）：JS 桥/拦截器/静态入口跨线程字段加 volatile（mBinding/mEmpty、跳转链、浏览器解流/点选回调等）。
- **P2-9**（两端 catvod）：OkHttp.client(timeout) 按 timeout 值缓存衍生 client（上限 32，超限现建不缓存）。注：衍生 client 本就与 client() 共享连接池与 Dispatcher，缓存省的是每次 newBuilder 拷贝；审计「连接无法复用」口径偏重，实际收益小于审计估计。
- **P2-10**（两端）：PlayerManager.release() 自身 stopParse + 清 spec/pendingPreload，滞后解析回调按 player==null 丢弃，关键方法判空。
- **P2-12**（两端）：HlsAdsParser 入口含 #EXT-X-STREAM-INF 的 multivariant master 原样返回，带 ENDLIST 的 master 不再误当媒体清单。
- **P2-14**（两端）：HttpEpisodeResolver get() 限读 4MB 截断；解析缓存 TTL（集表 30 分钟、剧表 60 分钟）+ 容量上限淘汰；解析改有界线程池 Task.submitLarge（20 线程，不用 5 线程共享池防饿死配置加载）。限读 4MB 而非 2MB：长剧集表页上万集链接可破 2MB，防误伤。第二批 API_CLOSED 冷却未回退。
- **P2-15**（两端）：ParseJob superParse Web 分支回调 countDown、latch.await 加超时、stop() 标志防孤儿 WebView。
- **P2-16**（两端 catvod）：OkDns DoH 走应用代理。**未按字面用 OkHttp.client().newBuilder() 衍生，请审确认**：衍生会继承 dns=OkDns 自身（DoH 域名解析递归）、Cookie/配置头拦截器（凭据发给 DoH 端点）、全局信任证书（DoH TLS 降级）。改为新 client 只借 proxySelector+proxyAuthenticator，其余系统默认，效果等同走代理无副作用。
- **P2-17**（两端）：PlaybackActivity.player() 在 Service 未绑定/断开时返回 null 不再 NPE，调用点守卫核过。
- **P2-18**（电视）：条漫超长图限幅，override 高度封顶 4096 等比缩小（74MB→约 3.4MB/张），正常分页漫画不受影响，横翻缩放/平移未动；超长图显示略糊换内存封顶。
- **P2-19**（手机）：分页位图缓存 7→3 张，峰值约 70MB→30MB，回收不误伤当前页。
- **P2-20**（电视）：小说 repeat 拦截只对 CENTER/ENTER/MENU，方向键放行连续滚动/翻屏；自动滚动调速只认首下防连跳档。
- **P2-21**：电视小说入口 episodePosition 钳制；手机 NovelReaderActivity.open() 入口越界守卫。
- **P2-24**（两端）：壁纸来源标记（Prefers 键 wall_source：manual:<url> / vod / 无键=旧数据退回名字判定），手动挑选永不被同名 VOD 配置覆盖。**审包发现请确认**：基线第一批拆分支后已无 isWallFromVod，冷启动时 VOD 壁纸地址在关机期间变了不会跟随新地址（同会话刷新靠残留 sync 能跟）；本次把跟随链一并恢复——手动标记保护、vod 标记跟随、旧数据按旧名字判定。地址没变不重置内置壁纸的第一批行为不变。
- **P2-26 test 脚手架：跳过。** 5 个 test_* 文件不在 app/catvod 源码树，应来自 quickjs 模块 assets；packaging excludes 管不了 assets，为 1.9KB 引入 artifact transform 构建风险不值。建议合入完整仓库时直接删 quickjs assets 下这 5 个文件（无代码引用）。

## 校验

- 改动 Java 文件 JDK 17 语法解析通过（仅语法，未做完整类型检查/云端编译）。
- CLEAN_JS 改动字面量逐行闭合检查；手机嵌套断裂保持原样。
- 两套 fix.diff 0-fuzz 打回基线逐字节复现（见组装校验）。

## 实机清单

1. wdbay 详情/播放页顶部横幅消失；奇优站、吃瓜系广告不回归；正常站脚本不误拦。
2. 浏览器播放中页面不卡（observer 降频）；推送按钮迟到选集页能亮（手机探针延长）；退出浏览器不崩。
3. 播放切集/换线路/解析正常；弱网解析不卡死；HLS 多档位正常。
4. 电视条漫超长图滚动不卡不 OOM；手机分页翻页流畅；电视小说按住方向键连续滚动、长按 OK/MENU 不误触发。
5. 壁纸：手动选壁纸（含与配置同名）冷启动不被覆盖；内置 1/2/3 冷启动不重置；配置壁纸地址真变能跟随切换。
6. 主测站推送/播放不回归（gz360、麦田、plmm、吃瓜系、xHamster、Pornhub、MissAV）。
