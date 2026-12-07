# MuseTV 电视版 1.8.23：xhamster 齿轮菜单修复（按手机版处理）

- 分支：muse-build `leanback-push`，提交 03eaf8d，构建 #205（leanback-build-205-1）
- 基于：1.8.19（3a95f6d）。1.8.20～1.8.22 加的菜单保护、防闪退处理、诊断脚本全部不要了
- Liu 2026-12-03 20:18 电视验收通过

## 问题
xhamster 暂停后点齿轮，画面变灰、设置菜单不出来。
1.8.20 日志确认：去广告的大块清理循环里，`isFixedBottomImageCardRow` 把速度子菜单和选项行当成底部广告藏掉了，`killEmptyAdShells` 又藏掉了设置面板的壳，只剩下网站自己的灰色遮罩层。
菜单守卫 `__musePlayerMenu` 只看元素自身的文字（画质 + 速度/字幕/自动），子菜单和选项行里没有「画质」两个字，所以没被认出来。

## 手机版为什么没事
手机版 CLEAN_JS 里，`__musePlayerMenu` 和 `__musePlayerMenuOpen` 被嵌进了 `__museInPlayer` 里面（少了 `return false;}`），外部调用不到。
- `sweep()` 走到 div 浮层循环第一次调用守卫就报错，后面整段不跑：浮层循环、大块元素循环、裸图片/视频、链接循环、关闭按钮位等等。
- `sspUnlock()` 也在守卫处报错，被 try 吞掉，什么都不做。
- 注意：手机版这个情况对**所有站**都成立（从 1.10.21 起），不只是 xhamster。

## 1.8.23 的改法（只动 WebPlayActivity.java 两处，见 fix.diff）
1. `sweep()` 里，图片循环之后、`var dvs=document.querySelectorAll('div')` 之前：xhamster 直接 return。
2. `sspUnlock()` 里，`if(sspModalOpen())return;` 之后：xhamster 直接 return。

效果等同于手机版在 xhamster 上的实际行为；其他站走的仍是 1.8.19 原代码，不受影响。
build.gradle 只改了 versionName（1.8.23），`DEBUG_LOG_AVAILABLE` 为 false，签名配置没动。

## 测试
- 模拟 xhamster 设置菜单：1.8.19 脚本会藏掉速度子菜单，1.8.23 不会（与手机版一致）。
- 模拟 400 张卡片的 xhamster 首页：脚本耗时 1.8.19 约 4.4 秒 → 1.8.23 约 0.7 秒。
- 51吃瓜、hsck、P站：与 1.8.19 结果一致。
- 真机：xhamster 首页不崩、齿轮菜单正常（Liu 验收）。

## 已知遗留
- xhamster 底部「防失联,请点击这里安装APP」横幅电视上仍在（1.8.19 就有），手机版没有，原因在查。
- 以后若要正规修：认出主面板后在脚本内部记录（不要打 DOM 属性，脚本里有一个监听所有属性变化的观察器），其后代都算菜单，再给 `killEmptyAdShells` 加同一道守卫；要比 1.8.21 轻，并先测 xhamster 首页性能。手机线的括号暂时维持现状。

## 文件
- `app/src/leanback/java/com/muse/android/tv/ui/activity/WebPlayActivity.java`：1.8.23 完整文件
- `app/build.gradle`：1.8.23
- `fix.diff`：相对 1.8.19 的改动
