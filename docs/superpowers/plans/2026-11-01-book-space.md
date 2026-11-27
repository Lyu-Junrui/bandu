# 单本书知识空间 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [x]`) syntax for tracking.

**Goal:** 复用现有界面代码，交付知识/讨论/笔记空间与主动整理预览保存。

**Architecture:** BookKnowledge 管理迁移、预览校验、提交和恢复；AiEngine 复用网络请求生成预览，普通聊天不再隐式写知识。KnowledgeViews 复用 UiKit 构造页面，MainActivity 接入导航及异步任务。

**Tech Stack:** Kotlin、Android 原生 Views、org.json、现有 Provider 与 AtomicFile Store。

**Spec:** docs/superpowers/specs/2026-11-01-book-space-design.md

## Global Constraints

- 固定工作目录 C:\Users\xingchen\Desktop\AI伴读；保留当前未提交的已有工作，继续现有 codex/immersive-reader 分支。
- 保留包名 cn.aibandu、原签名、现有阅读和流式渲染；新增版本 0.10.0。
- 不自动请求或写入知识；显式整理、预览、确认保存。
- 用户已明确「开始做」，执行计划后持续开发验证，不另加确认。

## Review Focus

- 旧书的讲解与记忆不同，必须保留两份并提供访问。
- 在预览期间知识更新，必须拒绝旧预览覆盖。
- 整理失败、停止、后台返回，必须保留知识和聊天草稿。
- 多个知识条目引用同一原文、修改已有主题，必须保留旧讨论来源。
- 小屏大字体及真实键盘下，预览保存与聊天输入仍可操作。

### Task 1: 知识规则与原子更新

**Files:** Create BookKnowledge.kt and BookKnowledgeTest.kt.
**Interfaces:** ensure(book), entries(book), preview(book,conversation,result), save(book,draft), restore(book,revision)；JSON 存储 knowledgeEntries/knowledgeVersion/knowledgeDraft/knowledgeRevisions。

- [x] 先写迁移不删旧资料、预览无副作用、提交合并并保留来源、重复/过期保护、恢复保留笔记、非法原文来源的测试。
- [x] 运行 `gradlew.bat testDebugUnitTest --tests cn.aibandu.BookKnowledgeTest`，确认缺少规则导致失败。
- [x] 实现纯 JSON 规则；验证同命令通过。

### Task 2: 复用聊天和页面接入知识空间

**Files:** Modify AiEngine.kt/MainActivity.kt; create KnowledgeViews.kt, BookSpaceTest.kt.
**Interfaces:** AiEngine.organize(id,convId) 返回并持久化预览，save 只由确认按钮调用；MainActivity.lecture 保留旧调用兼容、渲染新知识首页。

- [x] 先写设备用例，验证普通 reply 不隐式写记忆、打开章节无调用、预览返回保留草稿、编辑保存/撤回、旧资料访问及历史跨范围。
- [x] 编译运行观察失败；实现 organize 和页面导航，复用 UI 令牌及已有原文、笔记组件。
- [x] 运行 JVM 全套与 BookSpaceTest 专项，修复后回归既有设备用例（更新被本轮设计取代的旧交互断言）。

### Task 3: 审阅、交付与证据

**Files:** Update app/build.gradle.kts, README.md, AGENTS.md; create verification record and dist APK/SHA256.

- [x] 执行独立代码审阅，修复重要问题并运行对应测试。
- [x] 运行 `gradlew.bat testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest`；设备全套及小屏/大字体、截图核实。
- [x] 校验签名、包名与覆盖安装数据保留，复制 APK 和 SHA256，写验证记录。

## 执行记录

本目录已有大量未提交成果，不整体提交或重置它们；只记录本轮文件与验证证据。用户已明确在现有目录复用代码实施，持续执行。Task 1→2 共享 BookKnowledge JSON 接口；Task 2→3 共享 UI/设备测试与 APK，无冲突。

已完成：JVM 67 项、设备 59 项、320dp/130% 字体专项 13 项。独立审阅 5 个重要问题均已修复；定向 RED→GREEN 及整套回归记录见验证文档。
