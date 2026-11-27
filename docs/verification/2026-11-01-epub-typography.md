# 下文 0.10.1 · EPUB 文字排版修复

日期：2026-11-01（Asia/Shanghai）。用户报告 EPUB「显示都是正文」，提供本机《为何家会伤人》，要求优先参考开源实现、保持当前界面风格。本轮按这个已明确的故障范围修复现有引擎，没有替换阅读内核。

## 原因和结果

这本书用 p 内嵌 span 的相对字号和 `.bold` 表示标题，例如 `.calibre1 {font-size:1.83333em}`，而不是直接使用 h1。旧导入器将 DOM 压成纯文本，阅读页又将片段重建为普通 p，导致标题、加粗和缩进丢失。详见[先前调查](2026-11-01-epub-render-investigation.md)。

新增 `EpubContent.kt` 从本地已有的正文文件重建经过清理的阅读 DOM，保留段落、行内强调、换行、列表、表格和本地图片。样式经 WebView 自身 CSS 解析器读取，按每个正文文件隔离，允许字号、字重、对齐、缩进等文字排版。字体家族、行距、段距、配色和分页尺寸仍由应用的阅读设置控制，暖白/墨绿界面、阅读工具、书架和知识空间没有重新设计。

原有 `Epub.parse`、Store、segments、chapters、locations 及 AI 索引格式没有修改。阅读 DOM 重放旧解析器的文本切分与空白归一规则，将原片段映射到透明的 `reader-source` 元素；`data-start` 记录片段内 UTF-16 位置。reader.js 按真实文本节点计算分页，合并同页连续片段、支持跨行内节点跳转，保持当前页 AI 原文和引用定位。

旧书无需重新导入。某个正文文件缺失或无法逐字匹配旧索引时，该文件回退到旧片段文字，不将旧引用附到不同文本上，也不改写持久化数据。

## 开源参考

- [epub.js Section](https://github.com/futurepress/epub.js/blob/master/src/section.js)：保留章节文档结构，DOM 文本节点与 Range 定位。
- [epub.js replacements](https://github.com/futurepress/epub.js/blob/master/src/utils/replacements.js)：按章节基准地址解析书内资源和链接。
- [Readium CSS 样式顺序](https://github.com/readium/css/blob/develop/docs/CSS06-stylesheets_order.md)：基础样式、作者样式与阅读器用户设置分层应用。

参考的是上述实现方式，没有复制第三方代码、引入依赖或联网加载阅读资源。未采用其他项目界面。

## 验证

- **JVM 74 项，0 failures / 0 errors**。新增 EpubContentTest 7 项覆盖 Calibre 标题和行内格式、列表/表格/br 与字符位置、行内锚点拆分、主动内容清理、原文变化回退、路径越界回退、原始 html/body 身份保留；原有 67 项全绿。
- **最终完整设备回归 64 项通过**（Android 10，emulator-5586）：原有 59 项及排版专项 5 项，覆盖知识空间、讨论/引用、目录/键盘、阅读/翻页/字体及原有界面。最终日志 `epub-release-full-device.log`：166.98 秒，OK (64 tests)。
- **《为何家会伤人》实书设备专项 2 项通过**：旧格式片段对应的本地正文恢复标题大小/字重、40px 缩进和现有主题；引用跳转、当前页窗口逐字对应、改为 28px 黑体和夜间后保持首个可见原文位置，再次跳转旧引用成功。
- **主机实书全量映射**：42 个正文文件全部恢复；2624 个片段逐字一致，0 错配，原书 JSON 未修改，恢复 214 个 `.bold` 和 145 个标题字号 span。另一本本机《学会提问》116 个正文文件、1771 个片段也全部映射成功；该书没有宣称完成设备逐页验证。
- **lint 0 errors / 14 warnings**；`testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest` 成功。
- **覆盖安装**：versionCode 20 / versionName 0.10.1；安装前后比较模拟器 5 本书的 position、notes、conversations（含 draft）、memory/version、lectureDoc/version、knowledgeEntries/version、knowledgeDrafts 共 10 类字段散列，全部一致。
- **签名**：apksigner v2 验证通过；证书 SHA256 `ca964a98697c657606513eb0c699ec9d92b8c2f538aff100684491e71ccd45ae`，与 0.10.0 相同，包名仍为 cn.aibandu。

交付：`dist/下文-0.10.1-debug.apk`，11,239,098 bytes；SHA256 `20181fd4bd1b9446acb1aff4f0925810f13aac2bb44e21e39b12156ce3fb6cb8`，见 `dist/SHA256-0.10.1.txt`。

## 修复过程中的回归

设备 RED 先复现类样式标题丢失（heading/body/indent 均为 0）。独立代码审阅发现并修正三项问题：定位 span 被作者规则重复放大；作者行距/段距覆盖阅读设置；原 html/body 的 ID 丢失。对应测试先观察到 20→25px、36→22px、italic→normal，再修正为自定义透明定位元素、统一用户覆盖、保留原始根属性。补查绝对字号后，发现嵌套父字号可能将 16px 错放大到 40px；改为相对用户基础字号的独立计算，覆盖相关测试。

实书重排测试曾错误要求任意引用字符重排后仍留在同一页，已修正为保持实际首个可见原文，再独立验证旧引用跳转。一次早期全套测试被更新测试包中断，未计作通过，最终串行重跑。lint 检出的新增缩进错误也已修正。独立复审没有剩余阻塞问题。

## 证据和边界

- [实书截图](epub-typography/real-book.png)、[混合格式夹具截图](epub-typography/fixture.png)。原始 EPUB 不复制进仓库或 APK。
- 日志位于忽略目录 `.tooling/`：`epub-typography-device-red.log`、`epub-settings-red.log`、`epub-root-device-red.log`、`epub-absolute-size-red.log`、`epub-review-green.log`、`epub-final-build.log`、`epub-real-final-device.log`、`epub-release-full-device.log`。升级校验使用 `epub-typography-upgrade.py`。
- 本次针对文字排版；不宣称支持固定版式 EPUB、竖排、SVG、多媒体、嵌入书籍字体或完整出版 CSS。主动脚本、外部网络与书籍对阅读器尺寸/配色的覆盖仍被阻止。
- 没有使用用户云端密钥；实书验证离线完成，AI 相关设备回归沿用受控协议夹具，不代表真实云端回答质量。
- 沿用当前工作目录和 `codex/immersive-reader` 分支，没有重置、整体提交或混入其他已有未提交工作的版本回退。
