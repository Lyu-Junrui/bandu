# 下文品牌更名与启动文案（源码验证）

日期：2026-11-01。

用户选定名称「下文」，要求启动时显示「一本书读完，还有值得继续聊的“下文”」；随后明确要求先不打包，等待其他修改一起完成。

## 本次修改

- 通过 strings.xml 集中定义产品名和完整品牌文案；桌面名称、书架标题、默认书籍封面品牌字样同步更新。
- 初次创建 Activity 时显示暖白底、墨绿名称与居中的两行文案；布局后等待约 1000ms 进入书架。支持内容滚动以适应小屏和大字体。
- Activity 带保存状态重建时直接进书架；普通后台恢复不会重新触发启动页。延时回调检查 Activity 是否已销毁、是否仍处于启动页，避免跳走后又强制返回书架；销毁时沿用已有 Handler 回调清理。
- 包名 cn.aibandu、数据库及固定工作目录继续沿用。未采用本轮尚未确认的 Logo 图片。

## 已执行

命令：`gradlew.bat :app:testDebugUnitTest :app:lintDebug --console=plain`。

结果：退出码 0，BUILD SUCCESSFUL。JVM 43 项测试通过，0 失败、0 错误、0 跳过。Android lint 0 错误、17 条警告，未在本轮扩展处理；详情见 app/build/reports/lint-results-debug.html。执行日志：.tooling/xiawen-source-check.log。

系统 JAVA_HOME 指向缺少 bin 的旧 jdk17 目录，首次命令未执行到 Gradle；之后仅在验证进程内将 JAVA_HOME 指向已有 JDK 21 后完成检查，未更改系统设置。

## 留待统一构建

本轮未执行 assemble、package APK、安装或发布，也没有交付新 APK。设备端尚未验证：启动页字体与留白、小屏/大字体、约一秒的观感、旋转/后台恢复/返回键及旧版覆盖安装保留数据。上述生命周期保护已做源码检查，但不等同于设备测试通过。
