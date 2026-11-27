# 0.9.0 流式回答渲染设计（对齐 GPT / DeepSeek 网页对话）

日期：2026-11-01。用户反馈：“ai解读流式回答过程中体验不好，没有实时渲染超链接的原文，ai回复md没有渲染。回答的时候显示也不好，页面晃动，卡死，参考gpt，deepseek的网页流式对话的设计”。

## 四个症状与各自的根因

| 症状 | 根因（改造前的代码事实） |
| --- | --- |
| 流式过程中没有实时原文链接 | `AiEngine.reply` 的 `onDelta` 把 `displayPartial(raw)` 原文直接写进 `chatLive?.text=text`。那个 View 是普通 TextView，既没解析 `[[id|引文]]` 标记，也没有 `LinkMovementMethod`，所以标记要么以裸符号出现，要么就是不可点的纯文本。链接只在**整条消息结束**后走 `answerText()` 才产生。 |
| 回答里的 markdown 不渲染 | 聊天页的 `answerText()` 只做引用替换；markdown 处理只存在于讲座页的 `readableLecture()`（它还只是把 `##` 加粗、把 `-` 换成 `·`、把 `**` 删掉）。因此 `**加粗**`、`## 标题`、列表、代码块在对话里全部以符号原文显示。 |
| 页面晃动 | `generate()` 在发起后 `handler.postDelayed({...rerender(...)},150)` **整页重建**一次，结束时 `finally` 又 `rerender(...)` 一次。`rerender` 走 `chat()` → `show()` → `setContentView`，两次重建都重置滚动位置、输入框焦点与光标。 |
| 卡死 | 两处叠加：① 每个 token 都执行 `chatLive?.text=text`（全量 setText，触发整段重排）+ `chatScroller?.fullScroll(FOCUS_DOWN)`（强制到底）；② 流式期间每 700ms 调一次 `Store.update(id)`，它是 `@Synchronized` 的整份 `state.json` 读-改-写（`AtomicFile`），与主线程的读操作互斥。 |

## 分层

渲染链路拆成四层，前两层是纯 Kotlin，可在 JVM 上单测；后两层依赖 Android。

```
Markdown.kt    纯 Kotlin   raw 文本 → Doc(text, styles[], citations[])
Citations.kt   纯 Kotlin   引用校验与定位（配合 BookIndex）
BookIndex.kt   纯 Kotlin   书片段索引 + quote→segment 记忆化缓存
AnswerText.kt  Android     Doc + Link → SpannableString（样式 span + ClickableSpan）
LiveAnswer.kt  Android     节流渲染 + 光标闪烁 + 完成态切换
```

### Markdown：流式安全的解析

`Markdown.parse(raw, streaming)` 返回 `Doc(text, styles, citations)`，`styles` 是 `(start, end, kind, level)` 的样式区间，不直接产生 span——这样纯逻辑层不需要 Android。

关键取舍都在“不要把正常文字改坏”上：

- `**bold**` / `~~strike~~` / `*italic*` / `_italic_`：内容为空或首尾含空白时**不吞定界符**、原样输出。否则 `2 * 3 * 4` 会被当成斜体。
- `_italic_` 额外要求左右邻非字母数字，保护 `snake_case`。
- 引用标记 `[[片段ID|逐字原文]]`：`id` 必须匹配 `^[^|\]\s]+$`，否则原样输出（不当引用）。
- `streaming=true` 且标记**未闭合**时，只输出 `|` 之后已到达的引文片段，不输出 `[[id|`。这样流式过程中读者看到的是引文逐渐长出来，而不是先看到一串裸符号再被替换。
- 行级：`#`~`######` 标题、`-`/`*`/`+` 无序列表（输出 `· `）、`1.` 有序列表、`>` 引用、``` 代码块、`---` 分隔线。

### Citations：引用必须能在原文里逐字命中

`BookIndex` 持有书的 `segments`，`segmentOf(quote)` 用 `HashMap` 记忆 quote→segment，避免每次渲染全量扫描（一本书几千段，逐段 `contains` 会直接卡住 UI 线程）。

`Citations` 五个纯函数，职责单一：

- `references(index, text, raw)`：从文本的 `[[id|quote]]` 标记 + 模型返回的 citations 数组，产出 `Ref(id, quote, offset)`；校验失败的不进结果。
- `verified(index, stored)`：校验存储的 citations（片段存在 + `original.contains(quote)`），offset 优先用 hint，否则 `indexOf`。
- `quoted(index, text)`：兼容旧数据的“书名引号”规则（`“…”`/`「…」`/`『…』`/`"…"`）。
- `collect(...)`：合并上述三种来源。
- `links(index, rendered, markers, refs)`：把已渲染文本里的引文片段定位成可点区间 `Link(start, end, id, offset, quote)`；marker 优先占位（`covered` 记录已占区间，同段不重复落链）。

伪造引文（片段里不含这句话）一律不可点——这条不变量从 0.6.x 一直保留。

### AnswerText：样式落到 span

`AnswerText.render(index, raw, rawCitations, streaming, density, onQuote)` 返回 `Rendered(SpannableString, List<Link>)`。

- `BOLD`/`ITALIC`/`STRIKE` → `StyleSpan` / `StrikethroughSpan`
- `CODE` → `TypefaceSpan("monospace")` + 浅底；`CODE_BLOCK` → 等宽 + 浅底 + `RelativeSizeSpan(0.92)`
- `HEADING` → 粗体 + 字号 1.22/1.14/1.06 三档
- `QUOTE` → 灰字 + 浅底
- `BULLET`/`ORDERED` → `LeadingMarginSpan.Standard(dp(16), 0)`
- 链接 → `ClickableSpan`，`updateDrawState` 设 `UiKit.GREEN` + 下划线

`streaming=true` 时不产出 refs（消息未定稿，citations 还没回来），但**仍然**调 `Citations.links()`——所以流式阶段照样有可点链接，这是这次修复的核心。

### LiveAnswer：50ms 节流 + 光标不重排

- `update(text)` 由网络线程调用，只写 `@Volatile raw`，用 `AtomicBoolean scheduled` 保证最多每 `CADENCE=50ms` 渲染一次。token 之间的高频文本不再触发等量的 `setText`。
- 光标是文本末尾的一个 `▍` 字符 + `ForegroundColorSpan(GREEN)`。闪烁只改 span 颜色并 `invalidate()`，**文本长度不变，不触发重排**。（早期版本用“重建 text 实现闪烁”，反而更卡，已废弃。）
- `finish(text, citations)` 停闪烁，用 `streaming=false` 重渲染一次（此时 markdown 完整、citations 可用）。
- `onFrame` 回调交给外部做贴底跟随。

## 主流程改造（MainActivity）

改造前：`generate()` → 后台生成 → 每个 token 直接 `setText` + `fullScroll` → 150ms 后整页 `rerender` → 结束时再整页 `rerender`。

改造后：

1. `chat()` 拆成消息区 `chatThread`（`LinearLayout`）与独立的 live 气泡 `liveBlock`；`show()` 置空这两个引用并 `liveAnswer?.stop()`（旧 View 属于被替换的页面，流不会断，由下一个显示该会话的页面重新 attach）。
2. `generate()` 不再有 150ms 的 `postDelayed(rerender)`。发送时就地 `userBubble(chatThread, query)` 追加用户气泡，然后 `attachLive()` 挂上 `LiveAnswer`，并置 `chatFollow=true`。
3. `onDelta` 只做 `streamText=text; liveAnswer?.update(text)`，不碰整页。
4. 结束（`finally`）在聊天页调 `finishLive()`：停止光标、用最终文本 + citations 重渲染 live 气泡、就地写入 `noteId`/`hasProposal`/`lectureUpdated`/`actionWarning`/重试/复制这些尾注，然后 `followBottom()`。只有讲座页才走 `rerender`。
5. 滚动改成**贴底跟随**：`setOnScrollChangeListener` 里维护 `chatFollow = 用户当前是否在底部（留 64dp 容差）`，`followBottom()` 只在 `chatFollow` 为真时才 `fullScroll`。读者往上翻不会被强行拉回底部——这是 GPT / DeepSeek 网页对话的行为。
6. `answerText()` 从 `CitationText.render()` 切到 `AnswerText.render(..., streaming=false, ...)`，`openQuote` 接收 `Citations.Link` 的 `id/offset/quote` 三元组。

## 顺带收口的两处

- `AiEngine` 的引用生成从 `CitationText.references` 换成 `Citations.collect(BookIndex(book), ...)`；旧的 `CitationText.kt` 与其测试删除，其 4 条不变量迁移到 `CitationsTest`。
- 流式期间的落盘间隔从 700ms 放宽到 1500ms，减少 `Store.update` 与主线程的锁竞争（进程被杀最多丢最后 1.5s 的内容，完成时仍会写最终文本）。

## 不变量（测试锁定）

`MarkdownTest`（6 项）：加粗/标题/列表解析；`2 * 3` 不被当斜体；`snake_case` 不被当斜体；流式未闭合 marker 只显示引文片段；非引用标记原样保留。

`CitationsTest`（7 项）：marker 替换为引文文本；伪造引用不可点；同文不同 id 各保留自己的 id；非法 marker 不借用别的 marker 的链接；旧引号引用仍可识别；offset 优先用 hint。

设备侧：`CitationInlineTest` 要求回答正文是 `Spanned` 且含 `ClickableSpan`、点击弹出原文段落、正文不得再出现“原文 ·”列表；`ReaderTest` 要求 `「$quote」` 内联成链接且不额外出现按钮；`UiTest` 要求聊天页存在 `contentDescription=="发送"`。
