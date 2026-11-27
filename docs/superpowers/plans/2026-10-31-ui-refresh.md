# AI伴读 UI Refresh Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [x]`) syntax for tracking.

**Goal:** 交付精致的原生阅读界面和新版APK，在模拟器直接试用。
**Architecture:** UiKit 集中管理视觉组件，BookCoverView 绘制缺省封面；复用Activity和全部数据/阅读逻辑。
**Tech Stack:** 现有 Kotlin/Views/WebView，SDK36/min26，无新增运行依赖。
**Spec:** docs/superpowers/specs/2026-10-31-ui-refresh-design.md

## Global Constraints
- 三个讲解入口、记忆确认不变，不伪造内容、进度和模型成功。
- 控件触摸区>=48dp；长标题、大字号和窄屏可用。
- 所有工作在指定目录，独立模拟器测试，不清理用户试用数据。

## Review Focus
- 长标题、大系统字号不能挤出主要动作。
- 空书架/无封面保留可访问的导入和全书入口。
- 输入、停止、引用返回草稿与滚动恢复不回归。
- 阅读页宽与五页上下文仍为实际排版。
- 更新安装保留数据，无接口仍显示真实空状态。

### Task 1: 视觉组件和书架
Files: create UiKit.kt, BookCoverView.kt; modify MainActivity.kt, styles.xml; test UiTest.kt.
Interfaces: UiKit.button(text,kind,action): Button; UiKit.card(): LinearLayout; BookCoverView(context,book,coverFile,onClick).
- [x] 增加书架主入口、空状态、长标题的视觉/行为断言，先运行失败。
- [x] 实现主题、封面卡、原文位置进度；启动独立测试模拟器。
- [x] 设备测试和截图检查；提交。

### Task 2: 阅读、聊天和辅助页面
Files: modify MainActivity.kt, ReaderView.kt, UiKit.kt; test UiTest.kt/ReaderTest.kt.
Interfaces: 保留read/toc/chat/notes/memory/settings及scope/conversation归属。
- [x] 既有分页/来源/草稿基线，增加正文占比、输入和长内容检查。
- [x] 轻量阅读栏、章节条目、对话/引用/输入组件，统一笔记、提案、设置。
- [x] 完整单元与设备测试，视觉检查；提交。

### Task 3: 交付
Files: app/build.gradle.kts, README.md, docs/verification/2026-10-31-ui-refresh.md, dist/AI伴读-0.2.0-debug.apk.
- [x] 独立只读审阅并修复重要问题；lint、完整测试、签名校验。
- [x] 新版APK与SHA256，覆盖安装并打开用户模拟器。
- [x] 更新说明并提交，保留旧APK。

用户已明确选择直接实施，不再等待第二次设计批准；当前会话原生执行，最终独立审阅依据 executing-plans 要求派发。
