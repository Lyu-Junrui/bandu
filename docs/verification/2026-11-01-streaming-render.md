# 0.9.0 流式回答渲染验证

日期：2026-11-01。交付物：`dist/下文-0.9.0-debug.apk`（11.2MB，versionCode 18）。
设计：`docs/superpowers/specs/2026-11-01-streaming-render-design.md`。

## 改动范围

新增 5 个文件、删除 2 个：

| 文件 | 行数 | 作用 |
| --- | --- | --- |
| `Markdown.kt` | 158 | 纯 Kotlin，流式安全的 markdown + 引用标记解析 |
| `Citations.kt` | 100 | 纯 Kotlin，引用校验与链接定位 |
| `BookIndex.kt` | 28 | 纯 Kotlin，片段索引 + quote→segment 记忆化 |
| `AnswerText.kt` | 75 | Doc + Link → `SpannableString` |
| `LiveAnswer.kt` | 88 | 50ms 节流渲染 + 光标闪烁 |
| `CitationText.kt` | 删除 | 由 `Citations` 取代 |
| `CitationTextTest.kt` | 删除 | 4 条不变量迁移到 `CitationsTest` |

修改：`MainActivity.kt`（消息区/live 气泡分离、去掉两次整页 `rerender`、贴底跟随滚动、`answerText` 走新渲染）、`AiEngine.kt`（引用生成换 `Citations.collect`、流式落盘 700ms→1500ms）。

## 构建

```
JAVA_HOME="D:\Program Files\Android\Android Studio\jbr"
gradle :app:testDebugUnitTest :app:assembleDebug :app:lintDebug --offline
```

BUILD SUCCESSFUL。lint 0 error / 14 warning（均为既有项）。

## JVM 单元测试：60 项全绿

9 个测试类，`failures="0"`。本轮新增：

- `MarkdownTest` 6 项：加粗/标题/列表/代码块解析；`2 * 3` 不被当斜体；`snake_case` 不被当斜体；流式未闭合 marker 只显示已到达的引文片段、不露 `[[id|`；非法 id 原样输出。
- `CitationsTest` 7 项：marker 替换为引文文本；伪造引用（片段不含该句）不可点；同文不同 id 各保留自己的 id；非法 marker 不借用别的 marker 的链接；旧“书名引号”引用仍可识别；offset 优先用模型给的 hint。

## 设备测试：46 项通过

`gradle :app:connectedDebugAndroidTest --offline`，模拟器 `emulator-5586`，`AiBanduUiTest(AVD) - 10`：

```
Starting 46 tests
Finished 46 tests
BUILD SUCCESSFUL in 2m 54s
(0 skipped) (0 failed)
```

覆盖到的与本轮相关的不变量：

- `CitationInlineTest`：回答正文是 `Spanned` 且含 `ClickableSpan`；点 span 弹出原文段落；正文下方不得出现“原文 ·”列表。
- `ReaderTest.testAiActionsAndMemoryConfirmationWithProtocolFixture`：协议夹具注入两段 delta 后，回答里的 `「$quote」` 内联成链接，且不额外出现按钮；伪造的 `s999999` 引用被丢弃（`citations.length()==1`）。
- `UiTest.testChatBubblesAndHistoryPage`：聊天页仍有 `contentDescription=="发送"` 的控件（输入区未被改造破坏）。
- `ProductUiTest` 9 项：各页面渲染、菜单范围、笔记编辑器、键盘避让、夜间目录、讲解版本恢复均不受影响。

## 安装与启动

```
adb install -r dist/下文-0.9.0-debug.apk   → Success
adb shell am start -n cn.aibandu/.MainActivity → Starting
```

- 版本确认：`versionCode=18`、`versionName=0.9.0`。
- 覆盖安装后书架数据完整（4 本书保留），无崩溃、无空白页。截图：`docs/verification/streaming-render/launch.png`。

## 未在真机/真实接口上验证的部分

- **真实云端的流式手感**：现有自动化用 `AiEngine(...){delta}` 注入夹具，不经过真实网络与真实 token 节奏。50ms 节流、光标闪烁、贴底跟随的实际观感需要在配置了真实接口的设备上人工确认。
- **长回答（数千字）的滚动流畅度**：设备测试的夹具回答很短，未覆盖超长文本下 `SpannableString` 的构建开销。
- 其余沿用既有边界：不测真实第三方 EPUB 变体，不测真实模型是否遵守 `[[id|原文]]` 标记格式（模型若不遵守，回答里就没有链接，但正文仍按 markdown 正常渲染）。
