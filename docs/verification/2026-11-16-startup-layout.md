# 启动页布局与艺术字体

版本0.18.4，versionCode46。

按用户要求将启动页图标、标题与标语整体上移并水平居中，收紧纵向间距。用户补充要求字体更有艺术感后，标题与标语采用应用已内置的 Noto Serif SC Regular 宋体。标题36sp、0.12em字距，标语14sp、0.04em字距。图标92dp，图标至标题22dp，标题至标语12dp。

MainActivity.showStartup 以权重分配剩余留白，上40%、下60%。短屏内容可由 ScrollView 滚动，文字可自然换行。运行时布局与配色来源记录于 DESIGN.md。

## 验证

- 离线 assembleDebug、assembleDebugAndroidTest、testDebugUnitTest、lintDebug 全部通过，构建日志 work/startup-layout/build.log。
- JVM134项通过，零失败。
- Android15模拟器，1080×2400、420dpi、100%字体。StartupLayoutDeviceTest、UiTest、UiKitDeviceTest 共20项通过。
- 840×1400、420dpi（320dp宽）、130%字体，启动页2项通过。
- 1400×840、420dpi、130%字体，短横屏启动页2项通过。
- 启动页设备用例验证图文水平居中、剩余高度分配、实际加载内置中文字体、文字完整，以及自动进入书架和返回后的延迟回调。
- 原生截图 standard.png、small.png、short.png 均已查看，位于 work/startup-layout/。
- 设备分辨率恢复1080×2400，字体恢复100%。
- strict静态审计零发现，work/startup-layout/premium-audit.json。
- DESIGN.md lint零错误，沿用一个无YAML警告。Android lint零错误、20个沿用警告。
- 覆盖安装成功，与0.18.3的签名SHA-256一致。

## 实测范围

实测为Android15模拟器，真实手机和其他Android版本尚未实测。
