# 下文 0.10.2 · DeepSeek 默认配置

日期：2026-11-01（Asia/Shanghai）。用户要求「deepseek配置改为只有flash和pro两个模型，默认就是deepseek」。

## 行为

- 地址和模型均未配置时，设置表单默认填入 `https://api.deepseek.com`、`deepseek-flash`、1000000 tokens 上下文预算。用户填写 API Key 并保存后生效。
- DeepSeek 模型面板仅保留 Flash（日常伴读，推荐）和 Pro（深度解读），分别使用 `deepseek-flash` 和 `deepseek-v4-pro`。模型 ID 对照 [DeepSeek 官方文档](https://api-docs.deepseek.com/) 核对。
- 沿用既有表单、底部面板和保存逻辑；默认值、模型切换不自动落盘、不发请求。已有接口、模型、密钥、预算和偏好继续保留，旧模型的协议兼容逻辑不删除，仍可手动配置其他服务。
- 改动集中于 MainActivity.settings()；版本号为 21 / 0.10.2。未修改 Store、Provider 请求或书籍存储逻辑。

## 验证

- 设备 RED：新增首次配置检查失败，地址实际为空；模型检查失败，面板仍存在旧型号。日志 `.tooling/deepseek-default-device-red.log`。
- 设备定向 GREEN：2 项通过，验证默认地址、Flash、上下文预算、保留偏好、不创建凭据、不隐式保存；面板无 chat / reasoner，Flash 和 Pro 均可点击、切换后模型及预算正确、配置不变。日志 `.tooling/deepseek-default-device-green.log`。
- 首次 GREEN 曾因测试将 Pro 行与其文字节点一起计数而失败（期望 1，得到 2）；依据 AppSheet 的行和子文字结构，将计数及点击限定到可点击节点后通过，没有修改产品代码来迎合测试。
- JVM 74 项，0 failures / 0 errors；`testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest` 构建成功。lint 0 errors / 16 warnings，其中 2 项为依赖新版本提醒，其余为既有源码警告。构建日志 `.tooling/deepseek-default-green-build.log`。
- 完整设备回归 65 项全部通过（Android 10，emulator-5586，153.177 秒），覆盖书籍空间、引用、EPUB 排版、产品界面、阅读及配置。日志 `.tooling/deepseek-default-device-full.log`。
- 独立只读审查未发现需修正问题，确认已保存配置兼容、默认值不落盘、测试恢复配置。
- 覆盖安装前后，5 本书的 position、notes、conversations（含 draft）、memory/version、lectureDoc/version、knowledgeEntries/version、knowledgeDrafts 共 10 类字段散列一致。校验脚本 `.tooling/deepseek-default-upgrade.py`。
- 设备安装版本核对为 21 / 0.10.2。apksigner 验签通过，证书 SHA256 `ca964a98697c657606513eb0c699ec9d92b8c2f538aff100684491e71ccd45ae`，与 0.10.1 相同，包名仍为 cn.aibandu。
- [模型面板实拍](deepseek-default/model-picker.png)已目视确认，仅 Flash、Pro 两项；背景为测试接口夹具。

交付：`dist/下文-0.10.2-debug.apk`，11,238,950 bytes；SHA256 `da00d16a989a189300aac68c50c89c1299125feac19e2e0c9b7b0534aae586f8`，见 `dist/SHA256-0.10.2.txt`。

本轮没有使用用户云端密钥或发起真实 DeepSeek 请求，设备 AI 流程沿用受控协议夹具，不代表云端连通性或回答质量验证。保留工作目录中此前已有的未提交工作，未整体提交或回退。
