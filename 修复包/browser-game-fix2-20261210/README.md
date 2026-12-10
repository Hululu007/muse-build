# 十九+二十+二十一+二十二修合并：浏览器动作卡 + 电视手柄 + 全屏 + 方向/菜单修正（手机 1.10.79 / 电视 1.8.85）

基线：十八修 1.10.75 / 1.8.81，直接合并一次成型。先审，未提交、未构建。签名不动（build.gradle 只改 versionName），无站名硬编码，不动 py、不动播放器。

## 背景（Liu 实机视频 2026-12-10 20:36）
二十一修点游戏卡：布局倒置（控件在上、文字上下颠倒）、四格菜单点不开；后半截浏览器模式竖屏进同一游戏：布局正常、四格菜单能开（全屏/暂停/存档/静音/快进/重载/金手指/按键/退出）。

## 根因
1. **方向叠加**：该类游戏页在竖屏下自己把画布旋转 90° 做布局（浏览器模式帧里游戏文字是侧的、虚拟手柄竖屏排布，这就是站方设计）。二十一修手机端强制 `SENSOR_LANDSCAPE`，与站方自旋转叠加，竖握时选到反向横屏，整页倒置。浏览器模式不锁方向，所以正常。
2. **菜单弹层被清扫/错位**：动作卡会话仍跑 CLEAN_JS 广告清扫，覆盖层规则会把游戏菜单弹层当广告层藏掉；横屏下弹层几何也与站方竖屏设计不符。浏览器竖屏下弹层几何正常、能开。

## 修法（二十二修部分，十九/二十/二十一修内容原样合并）
1. **默认不锁方向**：手机动作卡全屏沉浸、无工具栏全覆盖保留，但方向默认 `UNSPECIFIED`（跟随设备/系统，与浏览器模式一致，站方自旋转正常工作）。卡 JSON 声明 `"orientation":"landscape"` / `"portrait"`（也认 screenOrientation、sensor_ 前缀）才锁对应 sensor 方向。网页内全屏（custom view）动作卡同样按此，不再一律横屏；非动作卡网页全屏横屏不变。电视本横屏，不受影响。
2. **动作卡默认不跑清扫**：双端动作卡会话跳过 CLEAN_JS（含首扫藏页/吞触摸），py 明确声明的浏览器页按站方原样显示，菜单弹层不被藏。确需清扫的卡声明 `"clean":true`（也认 1/"true"）。普通浏览器/网页源清扫、推送、探针不变；动作卡无推送不变。

## 改动文件（11 个）
- 双端 `app/build.gradle`（仅 versionName 1.10.75→1.10.79 / 1.8.81→1.8.85）
- 双端 `app/src/main/java/com/muse/android/tv/bean/Vod.java`（同文，新增 getBrowserOrientation/getBrowserClean）
- 手机 `WebPlayActivity.java`、`TypeFragment.java`、`CollectFragment.java`
- 电视 `WebPlayActivity.java`、`TypeFragment.java`、`HomePageFragment.java`、`CollectFragment.java`

## 验证
- fix.diff 对十八修基线（1.10.75/1.8.81，由二十一修包反向 patch 还原、版本号核对）生成，61 hunk、11 文件；`patch --fuzz=0` 在基线树逐字复现合并树。
- 合成断言 7/7 PASS：orientation 默认空/landscape/sensor_portrait/auto、clean 默认关/true/"true"/0。
- 双端整文件 javac（JDK17 UTF-8 无 Android 依赖）：错误均为缺依赖包/符号，语法错误 0；未云构建。Vod 双端同文。

## 实机重点
游戏卡点开：竖握布局与浏览器模式一致（不倒置）、四格菜单能开能关、全屏无工具栏无推送、返回回列表；横握跟随旋转不倒置。电视手柄/菜单/触屏不回归。回归：普通视频源、普通浏览器工具栏与推送（麦田/奇优/gz360）、吃瓜菜单键不死机、搜索输入框。
可选：确需锁横屏的卡 py 加 `"orientation":"landscape"`；确需清扫的卡加 `"clean":true`。
