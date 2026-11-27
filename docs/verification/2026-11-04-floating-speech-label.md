# 朗读浮动标签验证（0.16.2）

## 交付物

- `dist/伴读-0.16.2-debug.apk`（12,192,906 字节），`versionCode=33 / versionName=0.16.2`，沿用同包名同 debug 签名，可覆盖安装。
- 设计：`docs/superpowers/specs/2026-11-04-floating-speech-label-design.md`。

## 改动文件

| 文件 | 内容 |
| --- | --- |
| `app/src/main/java/cn/aibandu/SpeechFloat.kt`（新增） | decorView 内浮层、拖动吸附、折叠/展开、暂停继续、语速 SeekBar、上下段、停止、完整播放器、主题适配、按状态显隐 |
| `app/src/main/java/cn/aibandu/SpeechRates.kt`（新增） | 0.5–2.0× 纯 Kotlin 刻度（clamp / progress / label） |
| `app/src/main/java/cn/aibandu/SpeechService.kt` | `SpeechState.rate`；`setRate()` 持久化 + `applyRate()` 丢弃旧音频、重播当前段；`publish()` 带出语速 |
| `app/src/main/java/cn/aibandu/SpeechUi.kt` | 设置面板进度换算改用 `SpeechRates` |
| `app/src/main/java/cn/aibandu/UiKit.kt` | `LineIcon` 新增实心 `play` 图标 |
| `app/src/main/java/cn/aibandu/MainActivity.kt` | 常驻 `SpeechService.observe` 驱动浮标；`onDestroy` 移除 observer 并 detach |
| `app/build.gradle.kts` | 版本 0.16.2 / 33 |
| `app/src/test/java/cn/aibandu/SpeechRatesTest.kt`（新增） | 7 项 JVM 单测 |
| `app/src/androidTest/java/cn/aibandu/SpeechDeviceTest.kt` | 新增 5 项设备回归 |

## 构建与测试

命令（本机 `JAVA_HOME` 指向失效的 `D:\Program Files\jdk17`，须改用 Android Studio jbr 21.0.10）：

```
JAVA_HOME="D:/Program Files/Android/Android Studio/jbr" ./gradlew test lintDebug assembleDebug compileDebugAndroidTestKotlin --offline --console=plain
```

结果：`BUILD SUCCESSFUL`

- JVM 单元测试 **132 项全通过**（0.16.1 为 125 项，新增 `SpeechRatesTest` 7 项：端点、全档位往返、每档都能通过 `SpeechSettings.validate()`、越界钳制、非有限值回退 1.0×、标签格式、设置面板/浮标同刻度）。
- lint **0 error / 21 warning**，与 0.16.1 持平（21 项均为既有提示，浮标相关 0 项）。
- 主源码与 androidTest Kotlin 编译通过；`assembleDebug` 产出 APK，`output-metadata.json` 为 `0.16.2 / 33`。
- `apksigner verify --print-certs` 对比 0.16.1 与 0.16.2，V2 签名证书 SHA-256 均为 `ca964a98…45ae`，同包名同 debug 签名，可覆盖安装（**实际覆盖安装未在本机执行**，仅证书比对）。

新增设备测试 5 项（**本轮编译通过但未执行**）：朗读时浮标出现/停止后隐藏、浮标暂停与继续、语速即时生效且不停止会话、跨 `show()` 重建保留、展开后语速滑杆可见且触控目标 ≥48dp。

## 自查与修复记录

1. `init` 块早于 `dragListener` 属性初始化导致编译失败 → 把 `setOnTouchListener` 挪到 `attach()`。
2. 夜间阅读主题下 `Action.TONAL` 按钮仍是浅色底 → `paint()` 在主题变化时同步重建按钮背景与 disabled 文字色。
3. 浮标文案里的「收起」会与既有设备测试 `findAccessibilityNodeInfosByText("收起")` 撞名 → 改用「折叠/展开朗读控制」。
4. lint 新增 `ClickableViewAccessibility`、`SetTextI18n` 两条 → 拖动把手改为 override `performClick()` 的匿名 `ImageButton` 并在 `attach()` 局部抑制、状态文本改用 `joinToString`，最终无新增 warning。

## 未执行与已知限制

- **本机 AVD 长期启动失败**（中文路径编码 / emulator SIGSEGV），`adb` 无可用设备：设备回归、窄屏 320dp/130% 字体专项、拖动实拍、覆盖安装后原书状态校验均**未执行**，不宣称通过。
- **未调用真实云端 TTS 接口**：设备测试使用本地 HTTPS 夹具；阿里云真实合成在改语速后的表现未经实测。
- 调节语速会重新合成当前段并从该段开头重播；云端路径每次调节产生一次合成请求，正在缓冲时旧请求被取消。暂停/完成/错误态调节不打断播放，点继续/重播/重试时按新语速重新合成。
- 浮标只在 Activity 存活时可见；退到后台或锁屏仍靠通知与 MediaSession 控制（与 rikkahub 的应用内浮层同理）。
- 没有秒级播放进度与「快进 +5s」：现有引擎缺少跨段 seek 能力，只展示段级进度 `n / total 段`。
- 浮标与 `SpeechUi.player()` 底部面板可同时存在，实机上两者的视觉避让待确认；浮标可拖动避让、面板是独立 Dialog 窗口。
