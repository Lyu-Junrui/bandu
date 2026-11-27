# 回答只保留正文内的原文链接（0.8.2）

日期：2026-11-01。用户需求：“AI解读的时候现在下面会展示很多原文，我只需要保留回答中的原文可以超链接过去的，下面不需要单独展示”。

## 问题定位

回答里的原文引用原本有**两处**入口，功能重复：

1. **正文内联链接**：`MainActivity.answerText()` 用 `CitationText.render()` 解析正文，把 `[[片段ID|逐字原文]]` 标记与可核对的引号引用渲染成墨绿下划线的 `ClickableSpan`，点击走 `openQuote()` 弹出原文窗。
2. **回答下方独立引用条列表**：`MainActivity.citations()` 单独把每条引用画成一张带绿色竖条的"原文 · …"卡片，整排堆在回答下面。

两处指向同一份 `citations` 数据，用户看到的是同一批原文出现两遍，且下方那排卡片挤占篇幅、把回答和后续操作推开。

## 实现

- 删除 `MainActivity.citations()` 整个函数（连同带竖条的引用卡片样式）。
- 删除聊天页两处调用：范围/页面讨论的"已保存讲解"块（`MainActivity.kt` 原 375 行）与每条 AI 回答块（原 383 行）。
- **未改动**的部分：
  - `answerText()` 与 `CitationText.render()` 原样保留 —— 正文内联链接的生成、逐字原文核对（未知 ID、伪造引文不生成链接）逻辑不变。
  - `openQuote()` 原文窗原样保留 —— 点击正文链接仍弹出章节与段号、被引句高亮的原文窗，窗内"去原文阅读"才进书页。
  - `AiEngine` 收集与存储 `citations` 的逻辑不变 —— 引用仍按原文核对后存在消息里，只是不再单独渲染成列表。
  - 全书讲解页原本就只渲染正文内联链接（`answerText(b, doc, null, ...)`），本版行为一致。

净改动：`MainActivity.kt` 删 1 个函数 + 2 处调用，其余文件不动。

## 已执行验证

- **JVM 单元测试通过**：`testDebugUnitTest` 全绿（`CitationTextTest` 等未改动，验证内联链接生成逻辑未回归）。
- **设备 46 项通过**（`connectedDebugAndroidTest`，Android 10 / API 29 模拟器）：
  - 原有 45 项无回归，其中 `ReaderTest.testAiActionsAndMemoryConfirmationWithProtocolFixture` 改为断言"正文内有可点链接、回答下方没有'原文 · …'按钮"，并继续验证点击内联链接 → 原文窗 → "去原文阅读" → 定位到 `s0` 段落 → 返回后草稿保留。
  - 新增 `CitationInlineTest.testAnswerKeepsInlineSourceLinkAndDropsTheQuoteList`（1 项）专项用例：断言回答下方不存在任何以"原文 ·"开头的按钮或文本；正文被引句本身是完整的 `ClickableSpan` 链接；点击后弹出原文窗并显示被引段落与"去原文阅读"。
- **真机截图验证**（模拟器实拍，见 `citation-inline/chat-inline.png`）：回答正文中「这一句会作为原文被引用」显示为墨绿下划线链接；回答结束直接接"复制"，**下方没有任何"原文 · …"引用条列表**。

## 交付

- APK：`dist/下文-0.8.2-debug.apk`（约 11.2MB），包名 `cn.aibandu` 不变，`versionCode 17` / `versionName 0.8.2`。
- 签名：沿用 `~/.android/debug.keystore`，证书 SHA-256 `ca964a98697c657606513eb0c699ec9d92b8c2f538aff100684491e71ccd45ae`，与 0.8.1 / 0.8.0 完全一致，可覆盖安装保留书籍、笔记、记忆与位置。
- SHA256：见 `dist/SHA256-0.8.2.txt`。
- 覆盖安装验证：`adb install -r` 返回 Success。

改动文件：`app/src/main/java/cn/aibandu/MainActivity.kt`（删引用条列表）、`app/src/androidTest/java/cn/aibandu/ReaderTest.kt`（用例改为断言内联链接）、`app/src/androidTest/java/cn/aibandu/CitationInlineTest.kt`（新增专项用例）、`app/build.gradle.kts`（版本号）、`README.md`。
