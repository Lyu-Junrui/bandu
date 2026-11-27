# 全应用界面统一 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [x]`) syntax for tracking.

**Goal:** 将全应用页面和弹窗统一为成熟阅读产品的界面，完成0.8.0统一构建、验证与APK交付。

**Architecture:** 在现有 UiKit 上补充 AppSheet、语义选项行和可复用目录面板，MainActivity 保持业务回调和原有导航。保留原生可访问控件与阅读引擎。

**Tech Stack:** Kotlin / Android Views / WebView / Gradle / 原生 instrumentation。

**Spec:** docs/superpowers/specs/2026-11-01-product-ui-design.md

## Global Constraints

- Kotlin 原生 Views、暖白与墨绿品牌、现有导航及数据语义。
- 页面20dp、面板22dp、圆角24dp、正文15–17sp、辅助12–13sp、触控区域至少48dp。
- 阅读中目录/更多/确认面板跟随阅读背景。
- 不覆盖或清理既存未提交改动，不改 AI 接口/提示词/存储结构。

## Review Focus

- 超长目录与搜索无结果：过滤后索引仍对应原章节、跳转正确。
- 夜间/非全屏/小屏与大字体：关闭按钮、危险确认与键盘输入可达。
- 面板取消或返回：不执行删除、恢复、AI 请求，不改变阅读位置或草稿。
- 不同范围对话：全书没有旧范围讲解历史，章节/页面仍可恢复。
- 长笔记、错误/接口全文、引用原文：面板可滚动，保存不丢文本。

### Task 1: 共享面板与目录

**Files:** Create AppSheet.kt, ChapterSheet.kt; Modify UiKit.kt, MainActivity.kt; Test ProductUiTest.kt。
**Interfaces:** AppSheet(activity,title,subtitle,colors).content / show():AlertDialog / dismiss(); SheetAction(title,detail,icon,danger,run); ChapterSheet(activity,book,position,colors,onRead,onExplain).show():AlertDialog。

- [x] 写目录搜索/当前章节/取消保持位置/夜间面板的设备测试并观察失败。
- [x] 实现共享可滚动底部面板（关闭按钮、手柄、按钮、适应键盘）、选项行、目录搜索/当前定位/复用行。
- [x] 替换阅读更多与目录，运行针对测试与 JVM 回归；记录结果。

### Task 2: 所有菜单、反馈与编辑

**Files:** Modify MainActivity.kt, AppSheet.kt; Test ProductUiTest.kt。
**Interfaces:** AppSheet.options(actions), message(text), action(title,primary,callback); MainActivity 提供统一菜单/确认/消息封装。

- [x] 写更多操作取消、笔记编辑保存、删除取消、长消息滚动和版本恢复测试并观察失败。
- [x] 逐个替换书籍/讲解/聊天/范围/版本/模型菜单、确认、错误、接口返回、引用、笔记编辑。
- [x] 跑新测试及全部已有设备测试，修复回归；记录结果。

### Task 3: 全页面完成度与交付

**Files:** Modify UiKit.kt, MainActivity.kt, ReadingSettingsDialog.kt, build.gradle.kts, README.md, AGENTS.md; Create verification docs/screenshots/APK/hash。

- [x] 完成书架次级入口、设置分组与保存区、笔记/记忆/历史行与空态，统一阅读设置标题；逐页实际渲染验证。
- [x] 全量 testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest 与设备套件通过。
- [x] 按 executing-plans 派发一次独立代码审查，修复重大问题并验证。
- [x] 审计范围清单、截图与最终测试，按用户最新“优化好就打包”授权交付下文0.8.0 APK，验证签名、包名、覆盖安装与SHA256并更新文档。

既有工作区包含用户之前的未提交功能；在当前专用分支工作，任务前快照位于 .tooling/product-ui/baseline，不整包提交混合改动。
