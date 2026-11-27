# AI伴读 0.1.0 验证报告

日期：2026-10-31（Asia/Shanghai）。交付为可侧载的首个开发验证 APK；真实云端与实机最终验收尚未完成。

## 交付物

- APK：`dist/AI伴读-0.1.0-debug.apk`；包名 `cn.aibandu`，版本 0.1.0 / versionCode 1，minSdk 26，targetSdk 36。
- Android Debug RSA 签名，APK Signature Scheme v2 校验通过；`apksigner` 原始结果见 `apk-signature.txt`。
- 最终 SHA256 见 `dist/SHA256.txt`。已直接从交付路径安装到 Android 10 模拟器，安装结果 Success。
- 使用说明与已知限制：项目根目录 `README.md`。

## 已运行并通过

| 验证 | 结果和范围 |
| --- | --- |
| `gradle testDebugUnitTest` | 15 项通过：EPUB 安全解压/DRM、目录锚点、资源路径逃逸、混合容器及独立图片、引用校验、版本控制、分块覆盖、历史裁剪、页面区间重叠、流式空回复/截断 |
| `gradle assembleDebug assembleDebugAndroidTest` | 构建成功，主 APK 与设备测试 APK 均可安装 |
| `gradle lintDebug` | 0 Error，8 Warning；HTML 报告见 `lint-results-debug.html` |
| Android 10 / API 29，1080×1920，420dpi | 8 项 instrumentation 测试；原始输出 `instrumentation-result.txt` |
| 实际分页/定位 | 一页宽度等于实际可见视口；书首/尾窗口最多三页，中间五页；字体变化后恢复原文位置；截图像素检测防空白 |
| 导入和三个入口 | 实际调用文档选择结果处理、复制与解析 EPUB，点击书架全书入口、阅读页当前页入口、目录中的章节讲解；无密钥时均不生成虚假结果 |
| 本地图片 | 通过本地 HTTPS origin 拦截读取 EPUB 位图资源，检查图片完成加载且 naturalWidth>0 |
| 引用/返回 | 确定性协议响应产生有效引用，触发实际引用按钮跳原文，返回后恢复未发送草稿 |
| 大书和删除竞态 | 280 万字符原文可保存读取；删除后延迟用量/进度回调不得复活书籍；使用流式 JSON 降低峰值内存 |
| 书籍隔离 | 一本书记忆变更不会改变另一书；删除一个书不影响另一个 |
| 独立进程重启 | 单独运行 seed 测试 → force-stop → 新进程运行 read 测试；记忆、版本、笔记、位置、会话草稿均恢复；输出见 `process-restart-result.txt` |

## 协议夹具验证的准确边界

注入确定性传输函数响应，在设备上执行生产 AiEngine 的上下文、持久化与动作校验路径。夹具仅存在于 androidTest 源码，不在主 APK 中，无真实服务成功声明。

已验证：正常回答保存讲解；无效引用被过滤；笔记整理结果关联有效来源；记忆提案在接受前不生效、拒绝不改内容、接受后版本递增；新会话不继承消息；停止不执行笔记/记忆动作；分块分析在第二次请求模拟断网后，保留第一块并续做，完整完成条件要求所有块成功。

这些结果证明本地状态和协议处理，并不证明真实模型会生成正确内容、正确工具意图或正确交流偏好。

## 未完成的实测项目

1. 未提供真实接口密钥，因此真实模型连接、流式讲解、整书语义质量、自然语言“记录一下”、提案语义质量、偏好归纳、真实 token 用量/费用及各供应商兼容性均未实测。
2. Android 8/其他 Android 版本、各厂商后台限制、真实手机、长时间后台/系统回收、真实断网切换和所有屏幕方向组合尚需实测。本轮实际设备证据来自 Android 10 模拟器；进程重启与故障协议有独立测试。
3. 大量真实出版社 EPUB、异常编码、复杂表格/数学/固定版式、超大图片与字体仍需更广样书验收。当前实现保留文字和常见位图，简化原书样式；不支持 SVG、DRM、加密和图像理解。
4. 系统文件选择器从不同文件提供方返回 URI 的兼容性尚需实机验证；设备测试实际覆盖文档选择结果后的导入处理路径。

## 审阅与排错记录

独立审阅及处理见 `independent-review.md`，实施决定和流程偏差见 `implementation-ledger.md`。本次没有将未完成调用伪装成成功；没有伪造全书分析进度。确认设计状态已经更新。

视觉验证曾真实失败：旧 WebView 74 与模拟器 GPU 导致字体无显示，且 innerWidth=1648 与可见宽度412不符；已通过软件渲染回退与使用 documentElement.clientWidth 修复，并分别用失败→通过的回归验证。

lint 剩余 Warning：依赖/Gradle 新版本提示 3 项，应用级单例上下文静态字段 1 项，自定义阅读 View 工具构造器 1 项，中文插值文本国际化 3 项。没有启用非中文多语言；单例仅持有 applicationContext，不持有 Activity。警告未隐藏，非独立审阅遗漏。

## 构建和复验

```powershell
gradle testDebugUnitTest assembleDebug assembleDebugAndroidTest lintDebug --console=plain
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w cn.aibandu.test/android.test.InstrumentationTestRunner
```

进程重启专项：分别使用 `-e class cn.aibandu.ReaderTest#testProcess1SeedPersistence` 和 `#testProcess2ReadPersistence`，两次调用之间执行 `adb shell am force-stop cn.aibandu`。测试会产生并清理以 `*-test` 命名的夹具书籍，应在专用测试设备运行。

模拟器系统镜像、运行数据及下载缓存均保留在项目 `.tooling` 内（已 Git 忽略），未使用此前 BookWith 源码。

