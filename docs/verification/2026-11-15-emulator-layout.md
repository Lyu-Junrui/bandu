# 0.17.3 模拟器布局校准

## 交付

安装包为 `dist/伴读-0.17.3-debug.apk`，包名 `cn.aibandu`，versionCode 38，大小 12,270,763 字节。

SHA-256 为 `d7ad80aae172fecc95b4da6c50b6633c510925fbf23b28ac0c2585578911d69f`。交付文件与构建输出哈希相同，apksigner 验证通过。证书 SHA-256 为 `647fdc87b2401c0f2825433006ada6e244d05931e665747a2d454eef9df3a9ab`，与 0.17.2 相同。

## 实际运行环境

补装官方 Android Emulator 与 Android 15 Google APIs x86_64 镜像，复用项目已有 Android 10 x86_64 镜像。两台独立 AVD 位于 `D:/Android/layout-runtime/avd`，使用 WHPX 硬件加速与 SwiftShader，后台运行。测试数据位于独立模拟器。

- Android 15，API 35，1080×2400，420dpi，约411dp宽，100%字体。
- Android 10，API 29，840×1680，420dpi，320dp宽，130%字体。测试结束后恢复1080×2400与100%字体。

图集为 [布局截图对照](layout-emulator/index.html)。`before35` 为 0.17.2，`final35` 为最终 0.17.3，`final-small29` 为最终小屏大字画面。最终保留14张标准屏与16张小屏原生PNG，另附实际布局坐标JSON。

截图使用5本本地排版样书，经过现有 EPUB 解析及阅读入口。书封展示应用缺省封面。听书暂停画面使用测试内注入的 SpeechState，截图结束恢复状态，没有启动真实 TTS 请求。播放器空闲态、前后段控件禁用及观察者清理另有设备回归。

## 根据截图调整

- 底栏采用图标、5dp间隔、单行标签组成的整体，垂直居中，修正图标贴顶而标签被再次居中的问题。
- 宽按钮的图标、7dp间隔、文字整体居中，窄按钮保留14dp水平留白并自然换行。固定尺寸按钮变更文字后重新计算。使用原生 onTextChanged 回调，保留原生文本比较行为。
- 个人页卡片之间统一12dp，双列统计卡最小高度由116dp调整为96dp，数值改18sp，缩小头像下方及数值上方留白。
- 设置入口最小72dp高，卡片上下6dp，分隔线对齐文字起点，移除分隔线叠加的上下16dp间隔。
- AppSheet 空操作栏隐藏。阅读工具、AppSheet、朗读浮标使用不透明雾面渐变，消除下层文字透入操作区域。
- 阅读工具显示时隐藏章节标签并保留占位，去除标签贴住工具栏边线的问题。夜间切换及工具显示继续保持正文分页与位置。
- 听书页语速、暂停状态、停止标签按同一行对齐，图文入口复用公共居中逻辑。

## 验证结果

使用 `D:/Android/jdk-21.0.13.0.2+1`，离线执行 `assembleDebug assembleDebugAndroidTest testDebugUnitTest lintDebug`，构建成功。

- JVM132项通过，0失败、0错误。
- Android lint 0 error、21 warning。
- API35设备回归32项通过，覆盖公共按钮、动态文字、禁用和焦点状态、书架、播放器、阅读工具及夜间主题、设置、聊天、历史和引用。
- API29小屏大字定向回归13项通过。
- 两组最终截图流程分别通过，逐项验证可见控件、滚动后操作、阅读日夜切换的分页与位置。
- 独立模拟器从0.17.2覆盖安装0.17.3，样书的 `state.json`、`parsed.json`、`original.epub` 三份文件SHA-256一致。
- Premium严格静态审计0项发现，证据为 `2026-11-15-layout-audit.json`。DESIGN.md已同步实际尺寸与表层策略，颜色继续由UiKit及系统主题维护。当前环境未安装designmd CLI，已核对运行时颜色与DESIGN.md记录。

对应日志位于项目根目录的 `layout-final-build.log`、`layout-final-regression35.log`、`layout-final-small-regression29.log`、`layout-capture-final35.log`、`layout-capture-final-small29.log`、`layout-upgrade-before.txt` 与 `layout-upgrade-after.txt`。

回归中修复了此前未执行设备测试的主线程启动Activity、读取未完成布局和将隐藏控件计入触控尺寸等问题。新增动态按钮方案曾因TextWatcher改变文本对象类型而影响旧测试入口匹配，已改用原生回调并通过文本兼容性回归。截图可见区域按实际窗口屏幕坐标校验。

## 验证范围

本轮已执行模拟器原生截图与设备测试。真实手机、其他ROM的模糊渲染、真实AI和云端TTS接口未测。数据一致性验证使用本轮独立模拟器的样书。
