# Selection Menu Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 阅读正文使用伴读自有浮动菜单，保留原生选字手柄。

**Architecture:** ReaderView 保留原生 ActionMode 生命周期，清空系统菜单，SelectionMenu 用不抢焦点的原生 PopupWindow 呈现操作。reader.js 提供选区变更通知；全选转发 WebView 原生操作，以保留手柄生命周期，复用 captureSelection 和现有讨论回调。

**Tech Stack:** Kotlin / Android WebView / JavaScript / InstrumentationTestRunner。

**Spec:** docs/superpowers/specs/2026-11-01-selection-menu-design.md

## Global Constraints

- 固定操作「复制」「问伴读」「全选」，保留系统手柄，不自动请求 AI。
- 复用暖白／墨绿，适配夜间和窄屏；不改变旧书数据与原文映射。
- 同包名同签名 APK；不调用真实云端接口。

## Review Focus

- 异步选区回调不得使用已改变或已离开的选段。
- 拖动手柄后菜单与选区一致，且不能同时出现系统操作栏。
- 菜单位于安全可见区域，320dp／130% 字体仍能操作。
- 返回、重排、页面退出与销毁均清理浮层。
- 全选后的多段文字可复制和提问，图片间隔不破坏映射。

### Task 1: 自有菜单与选区生命周期

**Files:** Create SelectionMenu.kt; Modify ReaderView.kt, reader.js; Test SelectionDiscussionDeviceTest.kt.

**Interfaces:** SelectionMenu.show(Rect, Boolean), hide(), dismiss(); ReaderView 继续提供 onAskSelection(JSONObject)。

- [x] 更新真实长按测试，使用无障碍查找自有菜单并点击「问伴读」，要求无系统分享入口；先运行看见红灯。
- [x] 增加复制、全选、选区调整、返回关闭、重排与退出、夜间及边缘定位测试。
- [x] 实现 SelectionMenu 和 ReaderView 生命周期，清空原生菜单保留 ActionMode；JS 通知有效选区改变，全选转发原生回调。异步操作按选区版本校验。
- [ ] 运行选段专项及 ReaderTest、FullTextSearchDeviceTest；修复实际失败。

### Task 2: 验证与交付

**Files:** app/build.gradle.kts, README.md, AGENTS.md, docs/verification/2026-11-01-selection-menu.md, dist/伴读-0.14.0-debug.apk。

**Interfaces:** 消费 Task 1 的实际菜单与原文数据行为。

- [ ] 全量 JVM、设备、lint、assembleDebug、assembleDebugAndroidTest；小屏320dp／130%字体专项。
- [ ] 独立审阅菜单、异步与生命周期改动，重要发现先复现再修复并回归。
- [ ] 同签名覆盖安装并比较原5本书完整 state.json SHA256；记录版本、测试、截图、未测范围及 APK SHA256。

## Execution ledger

用户已明确授权开始实现，直接在当前会话执行，不增加计划审批。当前 checkout 含此前交付的未提交文件，只修改本次相关内容，不提交或回滚其他工作。

Pre-flight: Task 2 消费 Task 1 行为，无接口冲突。设计已于2026-11-01获用户确认。

Task 1：真实长按红灯后实现；扩展测试复现 JS 改 Range 结束原生模式，原生全选通过整书24段验证；真实拖动手柄和复制通过。测试夹具的程序化修改选区与用户真实手柄行为不同，已用真实触摸覆盖。

Final review：独立只读审阅完成，顶部多行避让、窗口重排清理两项重要发现均有设备红灯证据并修复，最终设备回归进行中。拖动时旧浮层在 selectionchange 中立即隐藏。

Infrastructure：首次 Gradle 全量设备任务中断留下 UTP 子进程及报告文件锁；待其完整结束、测试夹具正常清理后，改用直接 adb am instrument 对最终 APK 重跑全量。JVM、lint 和构建使用正常 Gradle 命令。没有删测试输出目录或中断设备侧正在运行的测试。
