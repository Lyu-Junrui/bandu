# EPUB 渲染问题调查

日期：2026-11-01（Asia/Shanghai）。用户要求修复 EPUB 渲染，优先参考开源项目，并保持当前界面风格。

## 已复现的结构丢失

在不修改产品代码的情况下，使用当前编译的 `Epub.parse` 解析独立合成 EPUB。测试文档包含 strong、em、br、书内链接、编号列表、两列表格、居中样式与内联 SVG。

解析结果仅有 8 个普通 p 片段：粗体、斜体、换行、链接、列表、表格和居中样式全部丢失；SVG 未产生任何渲染内容。复现脚本和结果位于忽略目录 `.tooling/epub-render-diagnostic.py`、`.tooling/epub-render-diagnostic/before-segments.json`。这是已确认的现有缺陷；用户尚未提供具体书页，不能据此断言已覆盖用户看到的所有问题。

数据流原因：

1. `Epub.kt` 删除书内 link/style 和所有 style 属性；递归遍历将文本积累到 StringBuilder，flush 后以纯文本重新生成 p/h 标签。br 变成空格，列表和表格容器消失，SVG 没有保留路径。
2. `ReaderView.kt` 再将 segment.text 转义后拼为 p/h，仅单独提取 img，因此即使 segment.html 包含其他结构也无法显示。
3. `reader.js` 的分页、跳转和当前页原文提取依赖 `.source.firstChild` 为单个文本节点。恢复富文本后，需要同步建立跨文本节点的字符位置映射，才能保住当前页 AI 上下文和引用定位。
4. WebView 资源拦截明确禁止 SVG。需要在受控资源策略下单独处理图像资源，不能仅放宽 HTML/脚本访问。

## 实书检查

仅统计本机原始 EPUB 文档结构，未调用 AI 或读取密钥：

| 书籍 | 相关结构 |
| --- | --- |
| 为何家会伤人 | 273 个 br、84 个 link、717 个行内样式、4328 个 class 属性、1 个 SVG/嵌入图像 |
| 学会提问（原书第10版） | 33 个 ol、146 个 li、116 个 link、1747 个 class 属性、1 个 SVG/嵌入图像 |

这证明结构丢失会影响现有实书，而非仅影响合成边界样例。此次未宣称完成两本书的逐页视觉验证。

## 开源实现对照

- [epub.js Section](https://github.com/futurepress/epub.js/blob/master/src/section.js)：读取章节原文档，经 content hook 后序列化文档结构；文本检索通过多个文本节点和 DOM Range 定位。
- [epub.js resource/link replacements](https://github.com/futurepress/epub.js/blob/master/src/utils/replacements.js)：按章节基准地址解析资源和链接。
- [Readium CSS 样式顺序](https://github.com/readium/css/blob/develop/docs/CSS06-stylesheets_order.md)：基础保护样式、作者样式、分页和用户设置依次应用；用户主题和排版设置与书籍语义结构可以共存。

本轮为只读参考，没有复制或引入第三方实现，也没有新增依赖。

## 修复约束与待选择路线

已确认约束：保留现有暖白/墨绿界面、书架/知识/讨论/笔记页面、阅读控制和设置风格；不能为修复渲染而破坏旧笔记、阅读位置和引用。导入时保存了 original.epub 和 content 解压目录，因此恢复书籍结构不必要求用户重新导入。

推荐在现有引擎内参考上述开源实现修复：分离阅读 DOM 和 AI 片段索引，恢复书籍语义与本地资源，同步适配字符位置映射。保留既有 segment ID/text/offset，旧书按原始资源恢复渲染；映射无法可靠建立时需要保留原阅读方式，不能静默改写引用数据。

另一条可选路线是接入 Readium 内核并适配现有定位/当前页 AI 上下文。它拥有成熟的导航与排版实现，但涉及额外依赖及更大范围集成。

调查阶段向用户列出路线并询问具体出错书籍和现象，当时未修改产品源码或交付新包。随后用户提供《为何家会伤人》，明确问题为「显示都是正文」；后续按这一明确的文字排版故障范围修复现有引擎。最终实现、实书验证和 0.10.1 交付见 [EPUB 文字排版修复](2026-11-01-epub-typography.md)。

## 基线验证

- `gradle --offline testDebugUnitTest` 成功（任务命中缓存）。
- 为避免仅依赖缓存，另直接运行当前编译产物的全部 JUnit 测试类：**67 tests，0 failures，exit 0**。
- 原测试覆盖片段文字保留、图片和锚点等，但未覆盖富文本、列表、表格或 SVG 的视觉结构保真。
- 未运行设备渲染回归：尚未实施修复。本轮不宣称用户问题已解决。
