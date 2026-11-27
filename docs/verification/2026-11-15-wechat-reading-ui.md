# 微信读书参考风格改版

交付版本 0.17.0，versionCode 35。交付 APK 为 dist/伴读-0.17.0-debug.apk。

根据用户五张截图调整原生 Android 界面。UiKit 公共配色改为浅灰背景、白色面板、深灰正文与蓝色操作。styles.xml 同步系统控件颜色。书架改为封面网格，360dp 以下双列，其余三列。保留封面进入书籍空间、直接继续阅读与书籍管理入口。移除书架装饰性标语。设置、讨论、总览及朗读浮层复用公共配色。

ReadingPreferences 白色主题与 reader.js 同步为浅灰白底、深色正文，阅读工具栏降低阴影，白色主题工具面板为白色，页脚简化为页码。新默认阅读外观为白色主题和系统黑体，已保存主题与字体仍按保存值加载。更新对应默认值单元测试。品牌图标沿用现有伴读图标。

验证命令为 Gradle assembleDebug、testDebugUnitTest、lintDebug、compileDebugAndroidTestKotlin，全部通过。JVM 132 项通过，lint 0 error / 21 warning。技能 strict 静态审计无发现，结果见同目录 2026-11-15-ui-audit.json。

当前 adb 无设备，SDK 无 emulator，未执行设备回归、窄屏实拍与覆盖安装验证。未调用真实云端接口。界面视觉与手势效果仍需设备验收。
