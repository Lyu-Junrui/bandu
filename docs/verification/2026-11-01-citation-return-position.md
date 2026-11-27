# 0.11.3 原文返回恢复解读位置

用户反馈：AI 解读点击原文链接，去原文阅读后返回，回到了最上面而不是先前阅读的位置。

## 原因与修复

`openQuote()` 的「去原文阅读」通过 `navigate()` 保存重建来源页的回调。总览和笔记返回时重新创建 ScrollView，没有保存、恢复滚动位置，默认回到 0。讨论已有 `chatPositions`，专项验证中未出现该问题。

本次仅在引用窗的阅读跳转处记录来源 ScrollView 的 scrollY，并在返回回调重建来源页后，等待首次全局布局完成再恢复。监听器执行一次即移除，避免恢复过早被空布局限制为 0，也不会持续干预用户滚动。总览、讨论、笔记共用这条链路。直接关闭引用窗不重建页面。

未更改书籍、讨论、笔记的数据结构或 AI 接口。恢复的是当前导航过程中的像素位置；不新增进程被系统终止后的页面恢复能力。

## 验证

- 回归测试先红后绿：新增 `BookSpaceTest` 三项真实页面导航测试，把长解读滚动到 700px，点 ClickableSpan 打开引用窗；先关闭验证位置不变，再连续两次去原文阅读并返回，要求精确回到 700px。
- 修复前：总览、笔记均实际返回 0，2 项失败；讨论 1 项通过。日志 `.tooling/citation-return-red.log`。
- 修复后：三项专项全部通过，日志 `.tooling/citation-return-green.log`。
- 全量设备回归：`connectedDebugAndroidTest` 在 Android 10 / API 29 模拟器上 71 项全部通过，0 skipped、0 failed；包含上述新增三项。日志 `.tooling/citation-return-full-device.log`。
- JVM：`testDebugUnitTest` 85 项，0 failure。
- 构建：`assembleDebug`、`assembleDebugAndroidTest` 通过。
- lint：`lintDebug` 0 error，17 warning（与 0.11.2 一致）。日志 `.tooling/citation-return-final-build.log`。
- 独立只读审阅：未发现 Critical / Important / Minor 问题，检查了页面布局、导航回调、监听器移除和讨论既有位置恢复。
- 覆盖安装：`adb install -r` Success，包版本 25 / 0.11.3。安装前后 5 本书的完整 `state.json` SHA256 一致，校验脚本 `.tooling/citation-return-upgrade.py`。
- 本轮未调用真实云端接口；专项通过直接触发实际链接 Span 验证导航，没有验证真实触屏的链接命中范围。

## 交付

- APK：`dist/伴读-0.11.3-debug.apk`，11,715,560 bytes，包名 `cn.aibandu`。
- 签名证书 SHA256：`ca964a98697c657606513eb0c699ec9d92b8c2f538aff100684491e71ccd45ae`，沿用旧版签名，可保留数据覆盖安装。
- APK SHA256：`dist/SHA256-0.11.3.txt`。

改动：`MainActivity.kt` 的引用阅读跳转、`BookSpaceTest.kt` 的三项回归测试、`app/build.gradle.kts` 版本号，以及 README / AGENTS / 本验证记录。
