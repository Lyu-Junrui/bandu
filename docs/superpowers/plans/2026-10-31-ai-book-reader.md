# AI伴读 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [x]`) syntax for tracking.

**Goal:** 交付可安装的本地 EPUB 安卓阅读器，串通导入、阅读、三个范围的云端 AI、引用、笔记及确认记忆。

**Architecture:** Kotlin 原生 Activity/Views；WebView 复用系统 HTML 排版引擎，jsoup 解析 EPUB，按实际排版的文字 Range 获取分页；SQLite 保存每本书的结构化 JSON 快照和设置，事务保护读改写。JobScheduler 和串行执行器执行可恢复的分块 AI 分析；HTTPS SSE 实现兼容接口。

**Tech Stack:** JDK 17, Gradle 8.14.3, AGP 8.13.0, Kotlin 2.3.0, SDK 36/minSdk 26, jsoup 1.18.3, JUnit 4.13.2；Android Keystore AES/GCM。

**Spec:** docs/superpowers/specs/2026-10-31-ai-book-reader-design.md

## Global Constraints
- 原生安卓 App，采用 Kotlin；第一版只支持 EPUB。
- 数据本地保存，用户自行配置云端 AI；不启用系统云备份。
- 前后各两页来自实际布局，固定原文范围；不以字数冒充页数。
- 每本书记忆隔离；修改须展示原内容、新内容和原因，用户确认后保存。
- 不做备份、同步、防剧透；不伪造 AI 成功。

## Review Focus
- 恶意 ZIP 路径、超大解压、DRM、脚本和远程资源必须拒绝或隔离。
- 同文件多个目录锚点正确切章；图片和中英混排保持可读。
- 字号或屏幕变化、书首书尾的页面上下文必须来自真实分页。
- 空 SSE、断网、停止、进程结束不能写入成功解释；成功块不重复分析。
- 并发分析/聊天/提案不得互相覆盖或跨书写入；过期提案不得接受。

---

### Task 1: EPUB 导入和本地数据
**Files:** app/build.gradle.kts, app/src/main/AndroidManifest.xml, app/src/main/java/cn/aibandu/{Epub,Store,Rules}.kt; app/src/test/java/cn/aibandu/EpubTest.kt
**Interfaces:** `Epub.parse(file: File, target: File): JSONObject`; `Store.read(id: String): JSONObject`, `Store.update(id: String, block: (JSONObject)->Unit)`；片段 ID 全书唯一，目录保存 start/end。
- [x] 写 ZIP 穿越、DRM、多锚点目录及稳定片段测试并验证；初始依赖阻塞期间未取得干净 RED，后续解析回归取得 RED→GREEN，见台账。
- [x] 实现安全解压、元数据/封面/目录/正文解析和 SQLite 事务持久化。
- [x] `gradle testDebugUnitTest` 通过；提交源码。

### Task 2: 可恢复阅读与实际分页
**Files:** app/src/main/java/cn/aibandu/ReaderView.kt; app/src/main/assets/reader.js; app/src/androidTest/java/cn/aibandu/ReaderTest.kt
**Interfaces:** `ReaderView(activity, book, onPage: (JSONObject)->Unit)`；页面范围包含片段起止字符位置，`window.capture()` 返回当前实际页及前后各两页。
- [x] 编写真实 WebView 测试，断言当前文本存在，窗口最多五页，字号变化能恢复锚点。
- [x] 实现安全本地域资源、排版、目录跳转、高亮、翻页和字号调整。
- [x] 验证首尾截断与图片显示，记录设备测试结果。

### Task 3: 云端协议与全书任务
**Files:** app/src/main/java/cn/aibandu/{Provider,AiEngine,AnalysisJob}.kt; app/src/test/java/cn/aibandu/RulesTest.kt
**Interfaces:** `Provider.complete(system: String, user: String, onDelta: (String)->Unit): String`；`AiEngine.analyze(id: String)` 分块结果立即持久化；`AiEngine.reply(id, scope, conversation, query, onDelta)` 只写发起会话。
- [x] 写空回复、引用验证、提案版本及分块预算测试并验证；流式与后续回归取得 RED→GREEN，初始例外见台账。
- [x] 实现 HTTPS/SSE、Keystore、上下文预算、全部片段逐块分析及分层汇总、可取消和恢复任务。
- [x] 讲解/对话输出结构化动作；仅通过验证的引用、笔记、记忆提案、交流偏好允许落库；中断保留消息但不执行动作。
- [x] 单测通过；真实接口无密钥时明确标为未测。

### Task 4: 用户界面闭环
**Files:** app/src/main/java/cn/aibandu/MainActivity.kt
**Interfaces:** 书架封面→全书；左目录→阅读/章节；阅读页→当前页；聊天页维护范围与会话 ID。
- [x] 实现导入、书架、阅读器、目录、聊天缓存/新会话/历史/草稿/停止/重试。
- [x] 实现引用跳转返回、笔记查看编辑删除、记忆提案差异确认、讲解版本恢复。
- [x] 设置提供 HTTPS/Base URL/key/model/budget/prompt/偏好编辑清除与连接测试；删除书籍确认并级联清理。
- [x] 构建 APK，运行 lint 和可用设备冒烟测试，提交源码。

### Task 5: 交付验证
**Files:** README.md, docs/verification/2026-10-31-validation.md, dist/AI伴读-debug.apk
- [x] 完整单元测试、lint、APK 签名检查；独立审阅并修复重要问题。
- [x] 记录实测/未测和已知限制，给出安装与接口配置说明。
- [x] 复制可安装 APK 至 dist 并计算 SHA256。

## 技术裁定和执行方式
用户已明确要求制定计划后立即开发、不重新访谈，本次直接执行计划，用户指令优先于技能的再次等待确认。采用 executing-plans 在当前指定目录实施，建立本地 Git 开发分支；不切换工作目录。SQLite JSON 事务替代建议中的 Room：减少引入成本，所有对象仍有明确书籍和会话归属。Readium 文档可提供 Locator，但未证明能精确返回前后两屏文本，故先实现可验证的 WebView Range 分页。此处为实施者选择，非用户选定草图。

## 最终落地与验证（2026-10-31）
- 已完成 Kotlin 原生应用、EPUB 导入阅读、三个讲解范围、会话、引用、笔记、记忆确认、接口/提示词/偏好设置及 APK 构建。
- 独立审阅后，正文、固定分析计划和可变状态改为分离的私有 AtomicFile；设置保留 SQLite；使用流式 JSON，避免 CursorWindow 和整书临时副本。
- 当前构建使用本机 JDK 21.0.11；未移动固定工作目录。
- 验证结果与不能宣称已验收的项目，以 `docs/verification/2026-10-31-validation.md` 为准。真实接口无密钥，未做成功声明。
- 最初的部分测试未取得实现前的干净失败运行，已如实记入台账；随后安全、混合容器、历史/范围、视觉和分页宽度回归取得明确失败→通过证据，不宣称全程严格 TDD。
