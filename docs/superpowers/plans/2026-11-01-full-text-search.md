# Full Text Search Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [x]`) syntax for tracking.

**Goal:** 当前书籍本地搜索，查看命中句及章节，点击定位对应原文。
**Architecture:** FullTextSearch 读取不可变正文快照，后台检索并返回带 UTF-16 位置的命中；FullTextSearchSheet 负责防抖、生命周期、分批显示及会话状态；MainActivity 仅接入口和 ReaderView.jump。
**Tech Stack:** Kotlin、Android 原生 ListView / AppSheet、JVM JUnit、现有 InstrumentationTestRunner。
**Spec:** docs/superpowers/specs/2026-11-01-full-text-search-design.md（用户已确认）

## Global Constraints

- 固定目录、现有 UiKit 与阅读主题，不引入依赖，不改 EPUB 索引，不调用 AI。
- 独立「更多 → 搜索全文」，字面连续关键词、英文大小写忽略、不跨段落。
- 每个命中位置单独一项；大量结果可继续加载，按正文顺序。
- 同书会话内恢复查询和列表位置，关闭不跳转；点击复用现有短暂段落高亮。
- 当前目录包含此前多轮交付未提交改动：留在原目录，不混合提交、不合并、不推送。

## Review Focus

- 同段重复词和重叠词：每处真实位置独立可达。
- 长句与 emoji：上下文与定位均不可切坏 UTF-16 代理对。
- 快速换词 / 关闭：取消旧任务，旧结果不可覆盖新界面。
- 大量命中：数量完整，加载不重排，滚动恢复包含已加载部分。
- 真实键盘、小屏大字体、夜间：输入框与结果保持可见可点。

### Task 1: 正文检索

**Files:** Create `app/src/main/java/cn/aibandu/FullTextSearch.kt`; Test `app/src/test/java/cn/aibandu/FullTextSearchTest.kt`.
**Interfaces:** `FullTextSearch(book:JSONObject).search(query:String,isCancelled:()->Boolean):List<SearchHit>`；SearchHit 提供 segment、offset、chapter、snippet、matchStart、matchEnd。

- [x] 先编写并运行失败测试：中文与重复位置、trim 与英文大小写、空白 / 无结果 / 纯图片、最具体章节及书名兜底、emoji 偏移 / 长句上下文、超过一批结果完整、取消。
- [x] 实现顺序字面匹配，保留原始字符串位置；命中句裁成有限上下文，不切断代理对；章节使用范围与层级选择最具体者。
- [x] `./gradlew.bat testDebugUnitTest` 全量通过。

### Task 2: 面板和阅读入口

**Files:** Create `FullTextSearchSheet.kt`, `app/src/androidTest/java/cn/aibandu/FullTextSearchDeviceTest.kt`; Modify `MainActivity.kt`, `ReaderChrome.kt`.
**Interfaces:** `SearchSession` 保存 query、hits、loaded、firstVisible、top；`FullTextSearchSheet(activity,book,session,colors,onRead:(SearchHit)->Unit).show():AlertDialog` 消费 Task 1 的结果。

- [x] 先写设备测试，验证入口及初始缺失失败；夹具使用独立书籍，finally 恢复配置和清理。
- [x] 以 AppSheet + ListView 实现输入防抖 250ms，工作线程取消检查与主线程版本号双重保护，关闭释放工作线程和回调；每次展示 100 条，底部继续加载。
- [x] MainActivity 按书保存会话，更多菜单加入「搜索全文」；结果点击收起键盘和面板，调用现有 jump。
- [x] 设备验证重复词跳转、无结果、快速换词、关闭重开及滚动、书籍隔离、加载、夜间 / 真实键盘；相关回归通过。

### Task 3: 回归、审阅及交付

**Files:** Modify `app/build.gradle.kts`, `README.md`, `AGENTS.md`; Create `docs/verification/2026-11-01-full-text-search.md`, `dist/伴读-0.13.0-debug.apk`, `dist/SHA256-0.13.0.txt`.
**Interfaces:** 版本 27 / 0.13.0、原包名原签名。

- [x] `testDebugUnitTest assembleDebug lintDebug connectedDebugAndroidTest` 验证通过，记录实际结果和限制。
- [x] 小屏 320dp / 字体 130% 专项及截图，恢复模拟器设置。
- [x] 独立审阅本次增量，处理重要问题并补回归。
- [x] 覆盖安装前后核对五本书完整 state.json SHA256；验证 APK 签名和版本、保存产物哈希；更新说明与状态。

## Execution ledger

Ruling: 用户已确认设计并授权进入开发与交付，原会话直接实施，不另加计划批准环节。沿用固定工作区与先前未提交成果，不自动提交。任务 1→2 的 SearchHit 接口已核对。

Task 1: complete — 8项新增检索JVM测试，全量99项；百万命中96MB堆红绿证据已保存。
Task 2: complete — 8项搜索设备专项，标准与320dp/130%字体均通过；真实Reader capture核对命中处，关闭/销毁均关闭工作线程。
Task 3: complete — 全量90设备、最终99 JVM/8设备/构建/lint、独立审阅与修复、覆盖安装5本书SHA256一致、原签名、APK及文档已交付。
Ruling: 根据独立审阅，结果改为IntArray位置与按需上下文；Activity销毁显式dismiss；会话保留于进程，删书移除；无结果直接空列表。
