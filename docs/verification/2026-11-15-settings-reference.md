# 设置首页参考图复刻

版本 0.18.3，versionCode 45。

按用户提供的微信读书设置页截图调整伴读设置首页。使用居中的常规字重标题、浅灰背景、白色平面圆角分组、大行间距及右侧箭头。沿用伴读现有四个功能入口，AI 配置、语音朗读 · TTS、阅读外观位于第一组，数据备份独立成组。

UiKit.settingsHeader、settingsGroup、settingsRow 承担展示，入口继续复用原生 Button 和 controlBackground。菜单入口操作、子页及面板继续使用既有导航和保存逻辑。标题在 API 28 起标记为无障碍标题，行高随内容增长。

## 验证

- 离线 assembleDebug、assembleDebugAndroidTest、testDebugUnitTest、lintDebug 构建通过。
- JVM 134 项通过，失败及跳过均为零。
- Android 15 模拟器 emulator-5556，1080×2400、420dpi、100% 字号。UiKitDeviceTest、LibraryDeviceTest、UiTest 及阅读页进入设置后回到原位置的测试共 20 项通过。
- 同一模拟器改为 840×1400（320dp 宽）、130% 字号。菜单布局与子页返回、无说明文案、阅读位置恢复三项通过。随后恢复原分辨率和字号。
- 菜单测试检查 18sp 常规字重、原生按钮、至少 48dp 触控区、分组关系、无前置图标、标题居中及工具栏操作。字号断言通过 TypedValue 适配 Android 非线性字号缩放。
- 标准屏及窄屏原生截图已检查，存放于 work/settings-reference.png 和 work/settings-reference-small.png。
- strict 静态审计零项发现，证据 work/settings-reference-audit.json。DESIGN.md lint 零错误、一个沿用的无 YAML 警告，diff 无回归。
- lint 零错误、20 个警告。
- 0.18.3 与 dist/伴读-0.18.2-debug.apk 的签名 SHA-256 相同，模拟器使用 install -r 覆盖安装成功。

## 范围

本轮验证为 Android 15 模拟器。真实手机和其他 Android 版本的界面未实测。设置首页采用现有四个功能入口，参考图中的微信账号、会员和认证等功能属于参考内容。
