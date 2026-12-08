# wdbay 横幅广告修复包（2026-12-08，先审：未提交/未构建）

基线：手机主线 1.10.48 → **1.10.49**；电视 push 线 1.8.54 → **1.8.55**（基线文件取自
`audit2/pkg/` 对应套，与仓库现头逐字节一致）。`build.gradle` 只改 `versionName`，签名不动。
两套完整文件在 `手机主线-1.10.49/`、`电视push线-1.8.55/`（仓库相对路径），各自含 `fix.diff`
（相对基线，0-fuzz 打回基线逐字节复现包内文件，已校验）。

## 根因

- wdbay.com 详情/播放页导航下方横幅由 `/static/gdw.js?20230203` 注入：脚本槽位在 header 后、
  面包屑「当前位置」前，静态 HTML 无广告本体（抓取证据 `~/workspace/musetv/wdbay-ad/`；
  页脚另有 `/static/jquery.js?20220228` 与 `/static/js/xs2.js?20190906`）。
- 现代码两端 `shouldInterceptRequest` 本来就拦 gdw.js/xs.js/xs2.js，但 gate 在
  `isQiyouSite()`（站 key 含 qiyou / title 含奇优 / host 含 qiyou），wdbay 三者皆无 → 整条漏过。
  同文件 `/static/jquery.js` 早已因同一原因去 gate 按完整 path 拦，gdw/xs 当时没跟上。
- 手机 CLEAN_JS 的 `hideNoidDiv` 兜底又因已知嵌套断裂不跑，双保险失效（本包不动 CLEAN_JS 嵌套）。
- 电视此前只拦 gdw.js/xs2.js，缺兄弟插卡器 xs.js（手机 v116 已补），本包一并补齐对齐。

## 修法（两端同一判定，helper 文本逐字相同）

去 `isQiyouSite()` gate（两端该方法各只有一个调用点，去 gate 后整删，防以后再加回）；
改为结构化 path 判定 `isQiyouAdScript(Uri)`：

- path 小写后须含 `/static/` 段（不限定在开头，子路径部署的 `/x/static/…` 也算）；
- 且 basename 恰为 `gdw.js` / `xs.js` / `xs2.js` / `js_xs.js` / `js_xs2.js` 之一
  （后两者兼容 `js_` 前缀写法）；
- query 不参与判定（`/static/gdw.js?20230203` 照拦）；命中返回空响应，日志沿用原
  `blocked qiyou ad-loader/ad script url=`。

与旧规则的口径变化（请审）：旧规则在认得出的奇优站内按整串子串拦，`/js/gdw.js`、
`xgdw.js`、query 里带 `gdw.js` 也拦；新规则一律要求 `/static/` 段 + basename 精确相等，
换取去 gate 后不误伤别站同名合法脚本。若奇优变体把加载器挪出 `/static/`，本规则拦不到，
需再按新结构扩（与 `/static/jquery.js` 精确 path 的既有取舍同理）。

判定样例（已用与 Java 同逻辑的脚本逐条校验）：

| URL path | 结果 |
|---|---|
| `/static/gdw.js?20230203` | 拦 |
| `/static/js/xs2.js?20190906` | 拦 |
| `/static/js_xs.js`、`/static/js/js_xs2.js` | 拦 |
| `/STATIC/GDW.JS`（大小写） | 拦 |
| 别站 `/js/xs.js` | 不拦 |
| `/static/jquery.min.js`、`/static/jquery.js`（后者走原有专门规则） | 本规则不拦 |
| `/static/xgdw.js`、`/static/gdw.js.bak`、`/staticx/gdw.js` | 不拦 |

## 多站回归说明（为何不受影响）

改动只在 `shouldInterceptRequest` 里对「`/static/` 段 + 上表五个 basename」的子请求返回空响应，
不碰 CLEAN_JS/PROBE_JS、推送、UA、播放器与任何站点名单。下列站的已知关键脚本/请求均不是
这一形状；万一某页真加载该形状路径，按既有定性它就是奇优系广告加载器/插卡器，拦掉正是目的：

- 吃瓜系：广告为 hsck DGA 加载器与 `/a?akey&wkey&aid&wid` 点击链，走 `isAdLoaderUrl`，与本规则无关；
- gz360：分段选集/推送走页面 DOM 与直链，不依赖 `/static/{gdw,xs,xs2}.js`；
- 麦田（mtyy）：多线路集表与播放直链同上；其混淆广告加载器走 `isAdLoaderUrl` 子串规则，未动；
- plmm：DPlayer 与 ts 分片（tsbfask/tsbfnxx）不命中本规则，HlsAdsParser 未动；
- xHamster：播放器/设置面板脚本与 ssp 逻辑未动，CLEAN_JS 嵌套保持原样；
- Pornhub：贴片走 `/_xa/ads?preroll_type=` 与 phncdn，走 `isPrerollAdRequest`，未动；UA/viewport 未动。

## 校验（打包时已跑）

- Java 字符串字面量逐行闭合检查：两端 WebPlayActivity 全文件通过（无未闭合字面量行）；
- 两套 `fix.diff` 以 0-fuzz（`patch --fuzz=0`）打回基线副本，与包内文件逐字节一致；
- `build.gradle` diff 仅 `versionName` 一行；两端 helper 文本逐字相同；
- 上表判定样例全部符合预期。

## 实机清单（构建后）

1. 两端 wdbay 详情页 + 播放页：导航下横幅消失，面包屑/选集/线路/播放/推送照常；首页无变化。
2. 两端任一认得出的奇优站（key/title 带 qiyou/奇优）：横幅与列表「小说」插卡仍被拦，页面功能照常。
3. 回归抽查：吃瓜系、gz360（多集推送）、麦田（长剧推送）、plmm、xHamster（设置面板）、
   Pornhub（起播）各打开一页，行为与上一版一致。
4. 如看日志：wdbay 页应出现 `blocked qiyou ad-loader/ad script url=…/static/gdw.js?20230203`。
