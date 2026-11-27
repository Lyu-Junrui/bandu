# 下文 0.11.0 · 固定本书总览

日期：2026-11-01（Asia/Shanghai）。用户确认将复杂知识模块简化为首次生成后不可变更的本书总览，同意已有书籍补生成一次，授权开始修改、验证和打包。

## 行为与兼容

- 本书空间为「总览 / 讨论 / 笔记」，保留封面、进度和继续阅读；总览正文直接展示。移除知识分类、整理、预览、更新记录、版本恢复、来源管理及旧版资料入口。书籍管理对成功总览不再提供生成或重建操作。
- 导入、应用启动与接口保存沿用 AnalysisJob；已有 analysisComplete 不再阻止补生成，暂停状态仍尊重用户原选择。完整正文经既有预算检查后生成，不截断正文冒充全书理解。
- BookOverview 独立保存首次有效正文与生成时间；在 Store.update 锁内检查取消、暂停及已有总览，重复任务或迟到结果不能覆盖。失败、空结果、中断不创建总览，可重试；未配置接口等待配置。后台完成后总览页自动刷新。
- 聊天传入 bookOverview 替代 bookKnowledge，不再提示整理，不执行 AI 返回的讲解/记忆更新。旧知识、记忆、讲解、历史和整理草稿字段保留在本地；阅读位置、笔记、讨论、草稿不迁移、不删除。
- 沿用 Kotlin 原生 Views、UiKit、Markdown、内联引用核验及原文弹窗。未更换阅读引擎、包名或签名。

## 验证过程

- JVM RED：BookOverview 尚不存在，新增规则测试不能编译，见 `.tooling/overview-red.log`。随后 first-write lock、空结果与旧分析完成状态用例通过。
- 设备 RED：现有版本仍展示知识模块，已分析书籍不生成总览，失败重试也无法得到总览，3 项定向测试失败，见 `.tooling/overview-device-red.log`；实现后 3 项全通过，见 `.tooling/overview-device-green.log`。
- 独立只读审查发现锁外取消检查竞态：等待 Store 锁时取消仍可保存。新增设备用例持有真实 Store 锁，在生成线程进入 BLOCKED 后取消，RED 复现；最终临界区再次检查 token 和 analysisPaused 后 GREEN。日志 `.tooling/overview-cancel-red.log`、`overview-cancel-green.log`。
- 补充状态测试先复现旧「全书理解完成」误显示为总览状态，再过滤旧状态，显示等待生成或接口配置；见 `.tooling/overview-status-red.log`。
- 首轮完整设备回归中，旧界面测试仍反射调用已删除的 legacyMaterials，导致测试进程退出；logcat 明确 NoSuchMethodException，见 `.tooling/overview-first-crash.log`。删除该过时界面步骤，以总览不可重建及固定文稿测试替代；保留旧知识存储规则测试。
- 最终构建：`testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest` 成功，见 `.tooling/overview-final-build.log`。JVM **78 项，0 failures / 0 errors**；lint **0 errors / 16 warnings**（既有警告）。
- 完整设备回归 **66 项全部通过**（Android 10，emulator-5586，155.892 秒），日志 `.tooling/overview-device-final.log`。另在 320dp 宽、130% 字体下，固定总览与未配置/取消重试流程专项 **2 项通过**，见 `.tooling/overview-small-device.log` 和 [小屏实拍](book-overview/overview-small.png)；完成后恢复设备尺寸、密度和字体。
- 覆盖安装前后，原有 5 本书 position、notes、conversations（含 draft）、memory/version、lectureDoc/version、knowledgeEntries/version、knowledgeDrafts 共 10 类字段散列一致；脚本 `.tooling/overview-upgrade.py`。
- 安装版本 **22 / 0.11.0**；apksigner 验签通过，证书 SHA256 `ca964a98697c657606513eb0c699ec9d92b8c2f538aff100684491e71ccd45ae`，与 0.10.2 相同；包名 `cn.aibandu`。
- [总览页实拍](book-overview/overview.png)已目视检查：直接呈现固定文稿，原有配色及布局一致，无知识分类或整理操作。图中内容为设备测试夹具。

## 交付与限制

`dist/下文-0.11.0-debug.apk`，11,224,934 bytes；SHA256 `ed3bd3de8a905bb893635acf9ef2eeca4766806b14e393757b98b95d1e7ffeed`，另见 `dist/SHA256-0.11.0.txt`。

未使用用户云端密钥或发起真实 DeepSeek 调用，生成与聊天测试使用受控协议夹具，不代表云端连通性或讲解质量验证。既有未提交工作保留，未整体提交、回退或移动固定工作目录。
