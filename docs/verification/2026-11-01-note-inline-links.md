# 笔记保留讨论里的原文超链接（0.11.1）

日期：2026-11-01。用户报告：“本书空间，讨论，点击存为笔记，成为笔记以后超链接消失了，变成了底下很多行引用原文”。

## 问题定位

「存为笔记」写进笔记的是**已经渲染过一遍的纯文本**：

- `MainActivity.saveMessageNote()` 存 `"text" to Markdown.parse(message.optString("text")).text`。`Markdown.parse()` 的作用是把 `[[片段ID|逐字原文]]` 变成纯文字，所以标记在写入时就被抹掉了，笔记里没有任何可以变成链接的位置信息。
- 笔记页 `MainActivity.notes()` 用普通 `ui.text(n.getString("text"))` 显示这段文字，本来也没有 span。
- 唯一保留的来源入口是 `sources` 里的片段 ID 列表，笔记页把它们逐条画成“原文 ↗ 关联段落”按钮——于是每条引用都重复一行，正是用户看到的“底下很多行引用原文”。

## 实现

新增 `app/src/main/java/cn/aibandu/NoteContent.kt`（纯 Kotlin，可在 JVM 测试）：

- `record()`：存笔记时同时写入 `raw`（带 `[[片段ID|逐字原文]]` 标记的原文）与 `citations`（已核对过的引用，含 quote/offset），`text` 仍是纯文本，`sources` 仍是片段 ID 列表。旧字段一个不少，纯文本仍用于编辑框、删除确认和搜索。
- `of()`：判断这则笔记还能不能用回答里的链接来画。条件是「`raw` 渲染后的纯文本 == 笔记当前 `text`」——两者一致说明笔记正文仍是那条回答，标记仍对得上；被编辑过就返回 null，避免标记指向已不存在的文字。
  - 0.11.1 之前保存的笔记没有 `raw`，`of()` 顺着 `conversation` + `message` 找到原始回答，文本一致就沿用它的标记与引用，老笔记不用重新保存也能恢复链接。

笔记页 `MainActivity.notes()`：

- 用 `AnswerText.render()`（与讨论页同一个渲染器、同一套原文核对规则）画笔记正文，被引句照旧是墨绿下划线 `ClickableSpan`，点击走同一个 `openQuote()` 原文窗；窗内「去原文阅读」照旧进书页，返回回到笔记页（`returnTo = { notes(id) }`）。
- **只有**在正文里排不出链接时（老笔记找不到回答、笔记被编辑过、引文已不在书里），才退回原来的“原文 ↗ 关联段落”入口，保证任何情况下都还有路回原文。

净改动：新增 `NoteContent.kt`；`MainActivity.saveMessageNote()` 改为调用 `NoteContent.record()`（一行）；`notes()` 的正文渲染与来源列表加了三段判断。

## 已知边界

- 编辑过笔记正文后，链接会退回成“原文 ↗ 关联段落”列表。原因是被引句或位置可能已被改写，硬保留会指向错误文字。若之后需要，可再做“编辑时保留未改动片段的链接”。
- 本轮只用协议夹具验证，没有调用真实云端接口；真实模型输出的标记形态与夹具一致（`[[s0|逐字原文]]`），但未做真机真实回答的抽样。

## 已执行验证

- **JVM 单元测试 85 项通过**（`testDebugUnitTest`，原 78 项 + 新增 `NoteContentTest` 7 项）：记录保留标记与引用、笔记能排出一致的内联链接、删掉讨论后笔记仍有链接、老笔记能找回回答、编辑过的笔记返回 null、手写笔记无来源、无标记的回答不产生链接。
- **设备 68 项通过**（`connectedDebugAndroidTest`，Android 10 / API 29 模拟器，原 66 项 + 2 项）：
  - `BookSpaceTest.testSavedAnswerBecomesReadableNoteAndKeepsItsDiscussion` 增加断言：笔记正文就是那段回答、含恰好 1 个 `ClickableSpan`、`movementMethod` 为 `LinkMovementMethod`、页面里不存在“关联段落”按钮。
  - 新增 `testEditedNoteKeepsItsParagraphsAsTheWayBack`：改动笔记正文后回到纯文本并重新出现“关联段落”入口。
  - 新增 `testNoteSavedBeforeMarkersStillLinksItsAnswer`：0.11.1 之前保存、没有 `raw` 的笔记同样能显示内联链接。
- **lint 0 error**（16 条 warning，与 0.10.x 同量级）。
- **实拍**：`docs/verification/note-inline/note-link.png` —— 笔记页「理解与责任并不冲突。」为墨绿下划线可点链接，正文下方没有任何“原文 ↗ 关联段落”行，只剩「来源讨论」「更新于」「编辑 / 删除」。

## 交付

- APK：`dist/下文-0.11.1-debug.apk`（约 11.2MB），包名 `cn.aibandu`，`versionCode 23` / `versionName 0.11.1`。
- 签名：沿用 `~/.android/debug.keystore`，证书 SHA-256 `ca964a98697c657606513eb0c699ec9d92b8c2f538aff100684491e71ccd45ae`，与 0.11.0 及更早版本一致。
- SHA256：见 `dist/SHA256-0.11.1.txt`。
- 覆盖安装验证：`adb install -r` 返回 Success，安装后 `versionCode 23 / versionName 0.11.1`；覆盖前后 5 本书的 `state.json` md5 完全一致，笔记、讨论、消息数、阅读位置未变。

改动文件：`app/src/main/java/cn/aibandu/NoteContent.kt`（新增）、`app/src/main/java/cn/aibandu/MainActivity.kt`、`app/src/test/java/cn/aibandu/NoteContentTest.kt`（新增）、`app/src/androidTest/java/cn/aibandu/BookSpaceTest.kt`、`app/build.gradle.kts`（版本号）、`README.md`、`AGENTS.md`。
