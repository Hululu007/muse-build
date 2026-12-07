# 壳子翻译 修复包（2026-12-06）

- 手机主线：muse-build `main` 7b7cee0（1.10.36）→ **1.10.37**
- 电视 push 线：muse-build `leanback-push` c06c890（1.8.34）→ **1.8.35**
- 未提交、未构建。build.gradle 只改 versionName，签名配置原样。
- 每个目录里是改动文件的完整版本（按仓库路径）+ `fix.diff`（在上面基线上 `patch -p1 < fix.diff` 逐字节还原，已验证）。
- 改前快照：`~/workspace/musetv/snapshots/20261206-before-translate/`。

## 翻译什么
| 项 | 手机 | 电视 |
|---|---|---|
| 分类标题 | TypeAdapter、TypeDialogAdapter（分类弹窗） | TypeAdapter、ClassPresenter |
| 影片卡片标题 | VodRect/VodList/VodOval Holder、SearchAdapter（搜索结果）、HistoryAdapter（历史列表） | VodRect/VodList/VodOval Holder、HistoryPresenter |
| 详情页片名 | VideoActivity 三处 name（详情、更新、兜底名） | 同 |
| 导演 / 演员 | VideoActivity.setText(TextView,int,String) 之后 `Translator.spans()` | 同 |
| 简介 | 同上（content） | 简介弹窗 ContentDialog.initView 里 `Translator.spans()` |
| 播放页片名 | renderPlaybackMetadata：`control.title` | renderPlaybackMetadata：`widget.title` |

不做：浏览器（WebPlayActivity 未动）、字幕、推送探针。

## 设置
设置页「无痕」下面新增两行（手机/电视各自风格，电视行可获得焦点）：
- **翻译**：总开关，默认「关」，点一下切换。
- **翻译接口**：显示当前勾选的接口；点开是多选列表（每项一个勾选框），勾选即保存；只剩一个时取消会被拦下并提示「至少保留一个翻译接口」。
- 存 Prefs：`translate_on`（布尔）、`translate_apis`（位掩码，默认四个全选）。

## 接口与轮询规则（照搬 xHamster `_to_zh`）
固定顺序：① appworlds → ② 谷歌词典 dict-chrome-ex → ③ 谷歌 gtx → ④ 必应 Edge。
- 只试勾选了的；同一条文本**按顺序逐个**请求，前一个返回含中文的结果就结束，后面的**不请求**（不并发竞速）。
- 失败/超时（每个约 4 s）/非 200 → 轮到下一个；返回 429 → 本次运行内跳过该接口；必应 token 接口 404 → 本次运行内跳过必应。
- 全部失败 → 保持原文。
- 走壳子的 `OkHttp.client(...)`，遵循应用代理设置。结果经 `Trans.s2t`（繁体环境才转）。

## 行为细节
- 中文字符 ≥30%、或字母少于 2 个（纯数字/集数等）→ 不翻。
- 先显示原文，译文回来再替换；绝不阻塞列表/详情/播放加载。
- 内存 LRU 缓存 800 条（按原文）；同一文本同时被多处请求只发一次。
- 列表标题攒 150 ms 合批：≤40 条/≤1500 字一批，用换行拼成一次请求、按行拆回；行数对不上就逐条翻。最多 2 批同时在途。滑走的条目在发请求前被丢弃（防滑动请求风暴）。
- 视图被复用：替换前校验该 TextView 仍在显示同一条原文，不是就丢弃。
- 长文本（简介，>200 字或含换行）按段分块翻，链接段与普通段分开翻，ClickableSpan 原样挂回。
- 关闭总开关：新绑定的文字直接显示原文（新进页面/列表刷新即恢复）；已在途的译文回来时 spans 会检查开关，卡片标题则可能还会被替换一次，退出重进即可。

## 保持原文的（只改显示文字）
- 分类 type_id、筛选键：没动（只换了 setText）。
- 搜索/快搜关键词：详情页点片名搜索 `onName()` 和 `getVodName()` 改为 `Translator.raw(name)` 取原文。
- 推送、历史、收藏、下载：都从 Vod/History 对象或 `getVodName()` 取名 → 原文。
- 导演/演员链接点击：点击用的是 buildClickable 里的 Result 对象，不读显示文字 → 仍搜原名。
- 播放器内部：`player().setMetadata(metadata)` 原样，只翻标题 TextView 的显示；MediaSession/通知栏/投屏用的 metadata 仍是原文。
- 封面图加载 `ImgUtil.load(item.getName(), ...)` 不变。

## 隐私提示
开启翻译后，**列表里的分类名、影片标题、详情页导演/演员/简介、播放页片名会发送给所勾选的第三方翻译服务**（appworlds、Google、Microsoft）。默认关闭。

## 沙箱实测（美国 IP，2026-12-06）
- appworlds：**通**。「Stepmom Teaches Me How to Kiss」→「继母教我如何接吻」；6 行合批（Action/Comedy/…）返回 6 行，换行保留 → 合批拆回可行。但连续请求时有几次直接断开连接（RemoteDisconnected），单次耗时 3.9–4.2 s，接近 4 s 超时——国内直连应更快，需实机看。
- 谷歌 dict / gtx：沙箱出口 IP 被谷歌 429 限流（共享 IP），**沙箱测不了**，不代表国内/代理下不通。
- 必应 Edge：`edge.microsoft.com/translate/auth` **返回 404**。公开资料显示微软已下线该免费 token 接口（2026 年中起）。代码保留该选项（按要求照搬），遇 404 本次运行内自动跳过，不影响前面接口。建议实机确认后考虑默认不勾或删掉。
- Java 代码本身：沙箱禁止 Java 进程直连网络，所以 Translator 的逻辑用离线桩（按四个接口真实返回格式伪造响应）跑：解析、顺序轮询、前一个成功后面不请求、429 后跳过、全失败返回原文、合批与行数不一致退回逐条、视图复用丢弃旧结果、导演/演员链接 span 原样保留、播放页只替换片名部分、关开关显示原文——全部通过。

## 验证
- 32 个改动/相关 Java 文件 javac 语法解析 0 错误；无跨行字符串字面量。
- Translator.java 用 JDK 17 + okhttp 4.12/json 实包 + Android 桩编译通过并运行。
- xml 全部合法；新 id：translate/translateText、translateApi/translateApiText；新字符串在 `values/strings_translate.xml`。
- **未整体编译**（没跑 Gradle），各钩子只是 setText→Translator.bind/spans/bindPart 的一行替换。

## 风险
- 第三方接口不稳定/限流；免费接口随时可能失效（必应已失效）。
- 首屏标题会先英文后中文“闪一下”。
- 历史列表、搜索结果卡片也会翻译（只是显示）。
- 手机详情页「复制简介」复制的是当前显示的文字（开启翻译时是译文）。
- 译文质量依赖接口，人名可能被音译。

## 实机验证清单
1. 设置 → 翻译默认「关」，所有页面与 1.10.36/1.8.34 一致。
2. 打开翻译，接口全选：进英文/日文源（如 xHamster），分类 tab、卡片标题先原文后中文；快速滑动不卡、不错位（复用的卡片不出现别的片名）。
3. 详情页：片名、导演、演员、简介为中文；点导演/演员链接，搜索关键词是原名；点片名搜索用原名。
4. 播放：播放页标题片名中文、集名不变；通知栏/投屏标题为原文。
5. 收藏、历史、推送后看记录里存的仍是原名。
6. 接口弹窗：只勾一个、取消最后一个被拦下；只勾 appworlds / 只勾谷歌 分别试，看哪个能出中文。
7. 关闭翻译后重进页面恢复原文。
8. 中文源（海贼王等）不发请求、无变化。
9. 电视：设置两行能用遥控器选中，接口弹窗可用遥控勾选；简介弹窗是中文且链接可点。
