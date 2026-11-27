# 直接朗读与悬浮控制

日期 2026-11-11

## 改动

- SpeechUi 的正文、总览、回答及试听发起播放后直接返回当前内容。移除独立 player 面板。
- 配置不足时打开已有设置，保存后重新校验并执行原请求。同一回答暂停、完成或错误后点击朗读执行继续、重播或重试，播放与加载期间避免重复请求。
- MainActivity 的通知与工具栏控制入口改为展开 SpeechFloat。
- SpeechFloat 的完整播放器入口替换为语音设置，并承接当前原文跳转和错误信息。新错误自动展开控制区。
- 更新设备测试的播放器断言，新增回答直接播放与再次点击继续回归。

## 验证

2026-11-11 已在 D:\Android 安装 Microsoft OpenJDK 21.0.13.0.2、Android SDK（API 36、Build Tools 35.0.0、platform-tools）与 Gradle 8.14.3。Java 和 SDK 来自官方分发，Gradle 官方分发重定向连接超时后改用华为镜像，SHA-256 与 Gradle 官方公布值一致。Gradle 缓存位于 D:\Android\gradle-cache。用户环境变量 JAVA_HOME、ANDROID_HOME、GRADLE_USER_HOME 与 PATH 已配置，local.properties 已更新为 D 盘 SDK。

执行 gradlew.bat testDebugUnitTest compileDebugAndroidTestKotlin assembleDebug lintDebug 成功。132 项 JVM 测试通过，设备测试源码编译通过，lint 0 error / 21 warning。

交付 dist/伴读-0.16.3-debug.apk，versionCode 34。adb devices 无连接设备，未执行设备测试、覆盖安装或真实云端 TTS 验证。

本机自动生成的 debug 签名 SHA-256 为 647fdc87b2401c0f2825433006ada6e244d05931e665747a2d454eef9df3a9ab，与旧版 0.16.2 的 ca964a98697c657606513eb0c699ec9d92b8c2f538aff100684491e71ccd45ae 不同。该 APK 无法直接覆盖旧签名安装，需要原调试 keystore 重新签名。未卸载应用或操作书库数据。

源码工作目录 C:\Users\12815\Desktop\伴读。日志 D:\Android\bandu-build-final.log。