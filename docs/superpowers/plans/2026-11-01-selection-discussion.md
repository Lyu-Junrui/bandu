# Selection discussion Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [x]`) syntax for tracking.

**Goal:** 选中文字后进入带出处的讨论，用户填写问题后发送。
**Architecture:** reader.js 用 DOM Range 导出逐个 reader-source 的选择交集；SelectionDiscussion 核对位置与原文并创建独立 selection 范围。ReaderView 扩展原生 ActionMode；MainActivity 和 AiEngine 复用既有讨论、引用、笔记与请求流程。
**Tech Stack:** Kotlin、Android WebView / ActionMode、JavaScript、JUnit、设备 instrumentation。
**Spec:** docs/superpowers/specs/2026-11-01-selection-discussion-design.md（用户已确认）

## Global Constraints

- 固定工作目录、暖白 / 墨绿、包名 cn.aibandu、旧片段编号及 UTF-16 位置不变。
- 用户点击发送才请求 AI；选段独立于问题输入框，每次选段另开讨论。
- 原文完整核对；选段及所在段落不得静默截断；附近前后各一段可按预算收缩。
- 保留当前 checkout 的所有既有改动；仅交付 APK，不做合并或推送。

## Review Focus

- 重复句必须按位置定位，而非字符串首次命中。
- 跨样式节点和跨段落必须保持顺序且不重复丢字。
- UTF-16 代理对不能被半截选择通过校验。
- 原生菜单关闭或快速重复点击不能使用过期选择或重复创建讨论。
- 阅读返回、键盘、小屏与生成中头部刷新不能丢失原文或位置。

### Task 1: 选段数据与预算

**Files:** Create SelectionDiscussion.kt and SelectionDiscussionTest.kt under app/src/{main,test}/java/cn/aibandu/.
**Interfaces:** create(book:JSONObject,capture:JSONObject):JSONObject; sources(book:JSONObject,scope:JSONObject):List<JSONObject>。预算使用既有 TokenBudget（审阅后去掉重复字符判断）。

- [x] 先写测试：重复句指定 offset、跨段和相邻样式片段合并、拒绝伪造/乱序/空选段/半个代理对、完整段落与附近范围、预算失败。
- [x] 运行 testDebugUnitTest，确认新增功能缺失导致失败。
- [x] 实现范围校验、合并、章节出处及上下文，运行 JVM 全量通过。

### Task 2: 选字入口与讨论请求

**Files:** Modify reader.js, ReaderView.kt, MainActivity.kt, AiEngine.kt; Create SelectionDiscussionTest.kt under androidTest.
**Interfaces:** JS captureSelection() -> {pieces:[{id,start,end,text}]}; ReaderView.onAskSelection:(JSONObject)->Unit; MainActivity.discussSelection(id:String,capture:JSONObject).

- [x] 设备测试先覆盖跨样式选区、菜单「问伴读」、进入无请求/草稿为空/来源显示/历史恢复、协议夹具检查用户问题与选段分离；运行并确认失败。
- [x] 实现 DOM Range 交集、ActionMode 原生菜单包装、清理与重复点击保护。
- [x] 实现独立新范围、可展开原文及来源入口、输入提示与草稿恢复；进入不自动请求。
- [x] AiEngine 加入 selection 明确标识、完整核心段落、可收缩邻段，预算不足先报错；提示词解释选段语义。
- [x] 设备专项通过，实际长按菜单验证与截图。

### Task 3: 验证与交付

**Files:** app/build.gradle.kts, README.md, AGENTS.md, docs/verification/2026-11-01-selection-discussion.md, dist/.

- [x] 递增至 0.12.0 / 26；同包名与默认签名。
- [x] testDebugUnitTest、connectedDebugAndroidTest、lintDebug、assembleDebug 通过，记录未验证项目。
- [x] 独立审阅本轮差异并修复重要问题。
- [x] 覆盖安装并对比原有书籍状态，复制 APK、生成 SHA256、更新文档。

## Execution notes

本次为用户已确认设计的继续开发，在当前会话直接实施，不再次请求执行方式确认。既有工作目录有大量尚未提交的历史交付，保留现状，按本轮开始快照审阅，不将其纳入本轮提交。
