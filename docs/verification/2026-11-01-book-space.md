# 下文 0.10.0 · 单本书知识空间验证

日期：2026-11-01（Asia/Shanghai）。用户先选择「以每本书为单位长期整理知识」，随后确认主动整理按钮、保留一步预览，认可交互草图并授权开始实施，要求复用现有页面风格和代码。

## 交付与复用

- APK：`dist/下文-0.10.0-debug.apk`，versionCode 19，包名 `cn.aibandu`；校验文件 `dist/SHA256-0.10.0.txt`。
- 签名 SHA256：`ca964a98697c657606513eb0c699ec9d92b8c2f538aff100684491e71ccd45ae`，与已交付 0.9.0 相同，apksigner 验证通过。
- 基于当前含 0.9.0 流式渲染和全文直读的工作区开发，没有退回旧版或替换阅读引擎。复用 UiKit、AppSheet、BookCoverView、聊天消息/输入、LiveAnswer、AnswerText、原文弹窗、笔记编辑和阅读设置；新增 BookKnowledge 规则与 KnowledgeViews 页面构造，没有新依赖。
- 工作目录和现有 `codex/immersive-reader` 分支保持不变；目录内已有大量未提交工作，本轮未整体提交、重置、合并或推送。

## 产品行为

书架封面/本书空间进入知识首页，继续阅读回到原位置，知识/讨论/笔记作为三个区域。当前页、章节、全书的讨论共用聊天界面，顶部可切范围，历史集中；打开范围不自动调用 AI。

普通回答只保留讨论，不再写 scope explanation、lectureUpdate 或 memoryProposal。主动点「整理」才调用整理协议：发送本轮完整消息、已有知识及已核实引用的原文，不额外请求整书，不截断讨论冒充完整整理。结果先作为按讨论保存的本地草稿，预览新增/补充及旧内容，编辑后确认才提交；无新增内容不创建新版本。来源限定本轮已核实原文，显式原文标记逐字核对，界面显示正常文本；版本变化时拒绝旧预览覆盖。

知识分四类，保留原文与讨论来源，修改合并旧来源；更新记录可以恢复。个人笔记独立，可手写或将完整回答直接存为正常文字，并保留来源讨论。旧全书讲解迁为既有梳理，不同旧记忆、范围讲解、提案及历史仍在旧版资料可读，原字段保留；后台分析只更新内部阅读缓存。

## 自动验证

构建环境：`D:\Program Files\jdk-21.0.11`，`D:\Program Files\gradle-8.14.3\bin\gradle.bat --offline`，现有 Android SDK。未新增依赖。

1. **JVM 全套 67 项通过，0 failure / 0 error**。新增 BookKnowledgeTest 7 项：幂等迁移和旧资料保留、预览无副作用、提交及恢复不动笔记、过期拒绝、未知/不相关来源拒绝、重复更新与保留旧来源、重复目标/空编辑拒绝、内部标记可读化及伪造引句拒绝。
2. **完整设备回归 59 项通过**，Android 10 模拟器 emulator-5586（1080×1920，density 420，字体 100%）。包含新增知识空间 13 项、引用内联专项 1 项、产品界面 8 项、阅读 29 项、界面 8 项。
3. **小屏 13 项通过**：屏幕设为 840×1493（约 320dp 宽）、系统字体 130%，运行全部 BookSpaceTest，真实 IME 下「确认保存」仍有至少 48dp 触摸高度且位于键盘上方。结束后恢复物理分辨率 1080×1920 和字体 100%。
4. **lint 0 error，14 warnings**；`testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest` 完成。
5. **覆盖安装数据保持**：安装前后对模拟器 5 本书的 position、notes、conversations（含 draft）、memory/version、lectureDoc/version、knowledgeEntries/version、knowledgeDrafts 共 10 类字段做规范化散列比较，全部一致。Store 的既有 AtomicFile 写入方式保留。

设备新增用例覆盖普通回答不隐式写知识、章节打开无请求、预览返回草稿/编辑保存/恢复、失败与取消保留数据、重复整理不串其他讨论草稿、来源讨论返回预览、快速点当前讨论不丢未防抖输入、流式完成恢复整理按钮、笔记正常文字和讨论来源、真实键盘可用、冷启动分页后进入当前页讨论、跨范围历史。

## 发现与修复

- 独立只读审阅指出 5 项重要问题，均已修复：整理协议独立解析（不用要求 answer 的聊天解析器）；空整理结果不展示另一轮草稿；原文/来源讨论返回原预览；快速切标签保留最新草稿；回答或整理结束后刷新整理按钮状态。无未解决的重要审阅项。
- 定向 RED→GREEN：缺失知识规则、普通回答隐式写入、无整理预览、重复整理串预览、立即点当前标签丢草稿、生成完成按钮不恢复、笔记残留内部标记、首次切当前页先于分页。最后的全套验证在修复后完成。
- 旧测试中以全书讲解页、自动讲解、自动记忆更新为前提的断言，按新产品行为改为知识空间、手动整理及后台缓存；引用测试等待实际引用原文出现，恢复测试选择可点击控件，避免误点标题。

## 证据与边界

- [真实设备截图图集](book-space/index.html)，包含知识首页、预览、保存后知识、真实键盘、小屏截图。
- 本机日志（忽略目录）：`.tooling/knowledge-rules-red.log`、`knowledge-readable-red.log` / `knowledge-readable-green.log`、`knowledge-review-red.log`、`knowledge-draft-red.log`、`knowledge-state-red.log`、`knowledge-page-switch-red.log`、`knowledge-final-build.log`、`knowledge-final-regression.log`、`knowledge-small-device.log`；签名 `knowledge-final-signature.txt`，覆盖安装脚本 `book-space-upgrade.py`。
- 云端响应为受控协议夹具，本轮没有真实供应商调用，也不宣称真实整理质量或真实模型兼容性已经验证。保留原 Provider 请求通道及 HTTPS/密钥存储策略；用户自行配置接口。
- APK 是同签名 debug 开发验证版。知识最多 6 万字，每次最多 12 处更新，保留最近 30 个知识快照；超过上下文预算时明确提示调整，不产生部分整理。
