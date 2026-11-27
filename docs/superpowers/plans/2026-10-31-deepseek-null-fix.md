# DeepSeek 配置与空值修复实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** 增加 DeepSeek 官方接口预设，修复空值进入讲解，并保证整书入口携带真实正文。
**Architecture:** 沿用 Kotlin、本地 Store 和 HTTPS OpenAI 协议。空值在协议边界处理；整书上下文按预算采样真实片段，记忆未完成时明确范围限制。
**Tech Stack:** Kotlin / Android Views / org.json / JUnit / Instrumentation。
**Spec:** docs/superpowers/specs/2026-10-31-ai-book-reader-design.md；用户本轮追加要求。

## Global Constraints
- 不伪造真实 AI 成功；不读取或输出密钥；保留已有书籍、笔记和记忆。
- 用户已授权直接开发，延续当前 develop 工作目录和本会话执行。

## Review Focus
- 推理阶段 content:null 不得拼入正文。
- answer:null 和类型错误不得保存为成功。
- 可选动作的空值不得覆盖已有讲解或创建笔记。
- 全书记忆尚未完成时，模型必须收到真实正文及未完成标记。
- 预设不自动覆盖密钥，也不自动发起付费连接测试。

### Task 1: 协议空值与整书正文
**Files:** StreamDecoder.kt, Provider.kt, Rules.kt, AiEngine.kt；StreamTest.kt, RulesTest.kt, ReaderTest.kt。
**Interfaces:** Rules.parse(String):JSONObject；StreamDecoder.decode；AiEngine.reply。
- [x] 写流式 null/推理帧、空 answer、可选 null 回归测试并运行，预期失败。
- [x] 在协议入口严格提取字符串、清理 JSON null；整书加入跨书正文采样并显式说明记忆完成情况。
- [x] 运行完整 JVM 与设备测试，预期全部通过。

### Task 2: DeepSeek 配置与交付
**Files:** MainActivity.kt, Provider.kt, ProviderSettings.kt, ProviderSettingsTest.kt, README.md, app/build.gradle.kts。
**Interfaces:** ProviderSettings.applyPreset(JSONObject,String):JSONObject，供设置页填入预设但保存前不生效。
- [x] 测试预设 URL/模型带入真实请求配置、保留密钥与偏好；运行预期失败。
- [x] 增加官方 Flash / Pro 与兼容旧模型选择，保留自定义模型；官方新版默认关闭思考以适配短结构化输出。
- [x] 构建0.2.1、lint、独立审阅、设备更新验证，交付 APK 与使用说明。

### Task 3: 旧版缓存恢复（调查后补充）
- [x] 对已完成却包含错误缓存的书籍，增加显式重分析操作，重新请求正文分块；保留历史及原记忆。
- [x] 重分析完成只提出待确认记忆改动，使用重分析开始时的记忆版本；设备夹具验证先失败再通过。
- [x] 重分析开始与分析任务互斥，已有原文分块计划保持不变；预算不足时提示调整，避免无声截断。
