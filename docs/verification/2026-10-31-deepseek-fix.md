# 0.2.1 DeepSeek 与整书讲解修复验证

日期：2026-10-31。

## 已确认根因

1. Android org.json 的 `optString` 把 JSON null 变为字面文本 `null`。设备测试实际复现 expected 正文 / actual null正文；JVM org.json 的同一测试并不失败，故不能只依赖 JVM 结果。
2. 模型可选字段 `explanationUpdate:null` 被当成非空文本，可能覆盖正确回答；空 `note.text` 也可导致无效笔记或误报。
3. 全书范围在后台分析完成前未选择任何正文片段，首次请求可能只有标题、目录及空记忆。
4. `retrieve` 与无效 `answer` 同时返回时，原校验可被绕过。
5. 已完成分析会被普通重试跳过；因此旧错误缓存需要显式重新分析入口。

## 实现

- 流式和非流式共用严格的 content 文本读取，忽略真实 JSON null 与推理字段；未收到完整 stop/有效回答仍拒绝保存成功。
- 严格校验 answer 类型/空值；递归清理可选 JSON null，空笔记不执行动作。
- 整书初次请求加入最多8处遍布书籍的真实正文节选、原片段 ID 和 analysisComplete 标记；未完成时系统提示只讨论已提供内容，不能根据目录猜全书。
- 全书后台分析继续分块覆盖全部可提取正文，已完成后使用其记忆作为背景。
- 新增 DeepSeek 预设，点击只修改表单地址和模型，不修改 API Key、不保存、不发送请求。新版 Flash/Pro 默认关闭思考；旧 reasoner 输出预算8192，其余2048，输入预算同步预留。输出额度不是完成保证，遇到 length 仍拒绝成功保存。
- 新增“重新分析全书”：重请求正文，清理分析缓存，保留原聊天/讲解/笔记/记忆；已有记忆只生成用户待确认提案，并保留开始时版本作为接受校验基准。与正在运行的全书分析互斥。

## 实际验证

- 完整构建：`gradle testDebugUnitTest assembleDebug assembleDebugAndroidTest lintDebug --console=plain` 成功。
- JVM：25测试，0失败。
- 独立 Android10 模拟器 emulator-5586：15测试，0失败；包括原有阅读/引用/笔记/记忆流程、Android空帧、整书真实正文、错误answer带retrieve拒绝保存、重分析后确认才替换记忆、DeepSeek预设不自动保存。
- 原始红灯和最终输出位于 [deepseek-fix](deepseek-fix/)；模型选择与填表截图已目视检查。
- lint：0 errors, 9 warnings（既有依赖/构造器/静态Context/国际化提示）。
- APK v2签名验证通过。
- 已在可见 AiBandu 模拟器 emulator-5584 使用 `install -r` 更新，versionCode3 / versionName0.2.1；启动 MainActivity Status ok、处于 mResumedActivity。安装初次发生在开机完成前，启动报Activity不存在；待 sys.boot_completed=1 后重试启动成功。
- 测试模拟器已关闭，可见模拟器保留。

## 独立审阅与裁定

只读独立审阅发现1 Important（retrieve绕过回答校验）、1 Minor（空笔记误报）。前者经 JVM 与设备 RED→GREEN修复；后者直接影响本轮 null 修复的用户反馈，裁定为本轮必要修复，设备断言 actionWarning 不出现从失败到通过。无待处理审阅项。

审阅完成后补充旧缓存恢复入口，因为仅修复新调用不能恢复已经标记完成的错误分析；设备先复现重分析没有提案，后验证保留记忆、生成提案并确认后更新。该增补由作者验证，没有第二次独立审阅。

## 使用与边界

[使用说明](../../README.md)。旧异常讲解通过“更多 → 重新生成本范围讲解”更新；全书记忆也异常时先用书架“更多 → 重新分析全书”，然后到书籍记忆确认提案。

原分块计划保留。换成推理模型后如预算不足，增加上下文预算（建议32000且不超过供应商真实上限）。未完成全书分析前的8处正文节选不等于读完所有正文。

未配置真实密钥，未调用真实 DeepSeek 账户：实际连通性、额度、模型可用性、长书总结质量尚未实测。所有 AI 内容测试均为确定性协议夹具，不能视为真实模型成功。

预设依据 [DeepSeek 官方首次调用文档](https://api-docs.deepseek.com/)，协议依据 [Chat Completions](https://api-docs.deepseek.com/api/create-chat-completion/)。

## 交付

`dist/AI伴读-0.2.1-debug.apk`，1,342,989 bytes。

SHA256：`BCCA773DA7926F052C37D1922D8D117F890B7C1E683ECF135B6FBB790CDAF977`。
