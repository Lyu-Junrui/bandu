# 全书子agent与引用链接 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** 按30%边界全书直读或子agent覆盖，回答原文内联链接，上下文设置无固定上限。
**Architecture:** TokenBudget负责任意精度配置/估算；WholeBookReader负责完整正文分配、子任务缓存和有界逐级汇总；CitationText负责纯文本与真实定位，Activity只生成ClickableSpan。
**Tech Stack:** Kotlin / org.json / Android Views / BigInteger / HTTPS。
**Spec:** docs/superpowers/specs/2026-10-31-whole-book-agents-design.md。

## Global Constraints
- 固定工作目录，保留数据、已有功能、用户确认记忆规则，不调用真实密钥伪造验证。
- 在现有develop上实施；用户此前已选择本会话自主执行。

## Review Focus
- 正好30%走整书、超过走子agent，尾部正文不能遗漏。
- 极大预算无整数回绕，旧数字配置兼容。
- 任一子任务失败/取消无完整回答，重试只复用成功任务。
- 汇总超预算必须递归而不是截去后半报告。
- 原文链接能跳转；未知或伪造引文不点击。

### Task 1: 全书内容与预算
**Files:** 新建TokenBudget.kt、WholeBookReader.kt与对应JUnit测试；修改Provider.kt、AiEngine.kt、MainActivity.kt预算输入。
**Interfaces:** TokenBudget.value(JSONObject):BigInteger；WholeBookReader.prepare(system,common):JSONObject返回完整sources或agentReports+证据sources。
- [x] 写大预算、30%边界、全文含书尾、分块全覆盖、失败/缓存/递归汇总测试并观察RED。
- [x] 实现完整发送和独立子agent调用；将主请求内容及证据接入AiEngine，移除8处节选；配置不再toInt或256000夹断。
- [x] 全量JVM与设备测试通过后提交。

### Task 2: 内联引用与交付
**Files:** 新建CitationText.kt、CitationTextTest.kt；修改MainActivity.kt、AiEngine.kt；新增设备点击回归。
**Interfaces:** CitationText.render(book,text,refs):Rendered；references(book,text,refs):JSONArray。
- [x] 引用协议、旧引用、引号引用、伪造引用、字符偏移测试RED。
- [x] 生成带下划线ClickableSpan，点击定位；主/子agent协议要求可验证引用。
- [x] 全量构建/JVM/设备/lint，独立审阅修复，安装0.3.0并交付使用说明。
