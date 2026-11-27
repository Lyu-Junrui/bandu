# 0.16.1 设置页功能入口拆分 · 验证记录

## 需求

设置页面区分几个功能的入口，先从菜单进去；按「AI 配置」「TTS 配置」这样的类别分开，不再是一整页长表单。

## 交付总览

- 设置首页改成四个入口的菜单，点进去才是各自的配置；原表单功能一项不少。
- 版本 0.16.0 → 0.16.1（versionCode 31 → 32），产出 `dist/伴读-0.16.1-debug.apk`。
- JVM 125 项、lint 0 error、主源码与 androidTest 编译通过；设备回归因无可用设备未执行。

## 代码改动

**MainActivity.kt**

- `settings()` 改为设置首页菜单（`screen="settings"`，标题「设置」），四个入口行：
  | 入口 | 内容 | 落地 |
  |---|---|---|
  | AI 配置 | 接口地址、模型、上下文预算、讲解与交流偏好 | 整页 `aiSettings()` |
  | 语音朗读 · TTS | 引擎、音色、语速与独立密钥 | 既有 `SpeechUi.settings()` 面板 |
  | 阅读外观 | 字体、字号、行距、留白与夜间主题 | 既有 `ReadingSettingsDialog` 面板 |
  | 数据备份 | 导出整间书架，或从 ZIP 合并恢复 | 整页 `backupSettings()` |
- 新增 `settingsEntry()`：最终只保留图标 + 标题 + 箭头（说明文字已按用户要求去掉，见文末修订），复用 `UiKit.tap/card/divider/icon`；`isClickable/isFocusable`、`contentDescription`、68dp 最小高度（≥48dp 触控目标）。
- 原表单整体改名为 `aiSettings()`（`screen="aiSettings"`），完整保留云端接口、上下文与用量、讲解风格、交流偏好、清除 API Key / 自动偏好、底部「保存设置 / 保存并测试连接」。
- 新增 `backupSettings()`（`screen="backupSettings"`）：最终只保留分组标题与导出/恢复按钮（说明文字已按用户要求去掉，见文末修订二）。
- 初版曾显示状态摘要并为此加过面板关闭回调；用户要求去掉说明文字后已回退：菜单调用不再传刷新回调，`ReadingSettingsDialog.show()` 恢复无参签名（`SpeechUi.settings(onSaved)` 参数属原有逻辑，保留，详见文末修订）。
- 直达入口不强迫多点一次菜单：欢迎页「前往接口设置」、讲解页/讨论页「提示词与接口」、总览未配置时的跳转，均直达 `aiSettings()`；返回仍回各自来源页。从菜单进入的子页用 `navigate` 返回菜单首页。
- 书架顶栏图标 `contentDescription` 由「接口与偏好」改为「设置」；空书架按钮改为「打开设置」。
- 恢复完成提示与备份 ZIP 内 README 的路径文案同步更新为「设置 → AI 配置」「设置 → 语音朗读 · TTS」。

**测试**

- `UiTest`：3 处表单断言改反射 `aiSettings()`；新增 `testSettingsMenuSeparatesFeatureEntriesAndReturnsToMenu`（四个入口文案存在、首页不内联表单、触控目标 ≥48dp、点击进 AI 配置、返回回菜单）；空书架无障碍断言同步改为「设置」。
- `DataBackupDeviceTest`：`testSettingsPageOffersExportAndRestore` 改为从菜单点击「数据备份」进入子页后再断言按钮与说明，覆盖「先从菜单进去」这条路径。
- `ProductUiTest`：全页面串联回归的 `invoke("settings")` 改为 `invoke("aiSettings")`。

## 验证结果

`./gradlew test lintDebug assembleDebug compileDebugAndroidTestKotlin --offline --console=plain` → **BUILD SUCCESSFUL**（1m 2s，85 tasks）。

- JVM 125 项通过，0 失败 / 0 错误 / 0 跳过（debug 与 release 各跑同一套 125 项）。
- lint 0 error / 21 warning，与 0.16.0 完全相同，均为既有 deprecated API 提示。
- 主源码、androidTest 编译通过；新增与改动的 3 项设备测试编译通过。
- APK：`dist/伴读-0.16.1-debug.apk`（12 MB），包名 `cn.aibandu`、同 debug 签名，可覆盖安装。
- 环境备注：本机 `JAVA_HOME=D:\Program Files\jdk17` 已失效（只剩 lib 目录），构建时临时指向 `D:/Program Files/Android/Android Studio/jbr`（OpenJDK 21.0.10）；未改动用户环境变量。

## 未覆盖 / 后续

- `adb devices` 为空，本机 AVD 沿用 0.16.0 的结论（中文路径编码 / emulator SIGSEGV 反复启动失败），本轮**未执行**设备回归、320dp / 130% 字体专项、真实 SAF 导出恢复与覆盖安装实测。
- 未调用真实云端接口。
- TTS 与阅读设置仍是底部面板，而 AI 配置与数据备份是整页；交互形态不完全一致，需实机确认观感。若要求四项统一为整页，下一轮可把两个面板搬进页面。
## 修订（同轮，用户追加「去掉说明文字」）

- 设置首页去掉：页标题副标题「按功能分开，点开各自配置」、顶部引导句「所有配置只保存在本机。选择一项进入对应设置。」、页脚版本与密钥说明。
- `settingsEntry()` 去掉 `detail` 与 `summary` 两行及对应参数，只保留图标、标题、箭头；行高 76dp → 68dp（仍 ≥48dp 触控目标），`contentDescription` 简化为标题本身、标题 TextView 不再重复进入无障碍树。
- 状态摘要不再展示，因此回退专为刷新摘要新增的面板关闭回调：菜单调用改回 `speechUi.settings()`，`ReadingSettingsDialog.show()` 恢复无参签名、去掉 `@JvmOverloads` 与 `onClosed`，同时省掉一次保存后的整页重建。（`SpeechUi.settings(onSaved)` 参数本身是原有「未配置时保存后继续朗读」逻辑，由 `start()` 使用，保留；只有菜单不再传刷新回调。）
- 第一轮只清了菜单首页，子页说明文字未动；用户随后指出「设置里面的没删」，见文末修订二。
- `UiTest.testSettingsMenuSeparatesFeatureEntriesAndReturnsToMenu` 增加断言：菜单首页不出现任何说明性文案。
- 重新构建：BUILD SUCCESSFUL，JVM 125 项、lint 0 error / 21 warning、主源码与 androidTest 编译通过；APK 覆盖同名 `dist/伴读-0.16.1-debug.apk`，版本号不变。

## 修订二（同轮，用户追加「设置里面的没删」）

用户指的是点进设置后的子页面仍满是说明文字，因此把整个设置模块的说明文案清干净，不只菜单首页。

**MainActivity.kt**

- `settings()`：去掉最后一个分组标签「功能设置」，首页只剩四个功能名称。
- `aiSettings()`：去掉标题副标题「接口、模型与交流偏好」、顶部引导卡（「连接你信任的模型」+ 两行描述）、「云端接口 / 讲解风格 / 交流偏好」三个分组的描述、`stream_options` 与上下文预算、预设填表、页脚密钥与遥测共 5 段灰色说明；「选择 DeepSeek 模型」面板去掉副标题。
- `backupSettings()`：去掉标题副标题、分组描述、ZIP 内容说明、密钥与隐私说明、「恢复规则」整块（标题 + 卡片 + 合并说明）、版本页脚；只留分组标题「导出与恢复」与「导出数据 / 从备份恢复」两个按钮。
- 保留：字段标签、输入框 hint 占位提示、按钮/选项文字、分组标题；导出完成提示、恢复确认框与备份 ZIP 内 README 属于操作结果/文件内容，不属于页面说明文案，未动。

**SpeechUi.kt / ReadingSettingsDialog.kt**

- 语音设置面板去掉副标题「默认阿里云百炼 CosyVoice，独立于聊天接口」，以及计费说明与 CosyVoice 地域/模型两段说明。
- 阅读设置面板标题「屏幕亮度 · 仅阅读时生效」简化为「屏幕亮度」；字号预览样例句是控件预览内容，保留。
- 朗读播放面板不是设置页，其副标题与底部提示本轮未动。

**测试**

- `UiTest.testSettingsMenuSeparatesFeatureEntriesAndReturnsToMenu`：入口列表去掉「功能设置」，防说明文案断言加入该标签，返回菜单判定改为四个入口标题同时存在。
- 新增 `UiTest.testSettingsSubPagesHaveNoDescriptiveCopy`：反射进入 `aiSettings()` 与 `backupSettings()`，逐条断言 16 个已删除的说明短语不再出现。
- `DataBackupDeviceTest.testSettingsPageOffersExportAndRestore`：去掉对「不含 API Key 与 TTS Key」说明文字的依赖，改为断言该页不存在任何说明性文案（仍断言两个按钮与分组标题）。

**验证**：重新构建 BUILD SUCCESSFUL（55s，85 tasks），JVM 125 项通过、lint 0 error / 21 warning（既有 deprecated 提示）、主源码与 androidTest 编译通过；`adb devices` 仍为空，设备回归未执行。APK 再次覆盖同名 `dist/伴读-0.16.1-debug.apk`（12 MB，版本号不变）。
