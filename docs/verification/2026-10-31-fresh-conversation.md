# AI伴读 0.5.1 新开对话残留上一轮 · 修复与验证

日期：2026-10-31。用户反馈：「全书讲解，点击新开对话，旧的对话还在」。

## 问题与根因

全书讲解页的「新开对话」确实新建了会话（`AiEngine.conversation(..., fresh=true)`），聊天页也只渲染当前会话的消息，所以旧消息本身不会串。残留的其实是**全书范围自己存的那份“本范围讲解”**：

- `AiEngine.reply()` 在收尾时把本次回答写成 `scopes[scopeId].explanation`（范围级，不属于某个会话）。
- `MainActivity.chat()` 对所有范围都渲染这张「已保存讲解」卡片。

于是：只要全书对话里出过一次回答，这份文字就贴在全书范围上；之后再点「新开对话」，新会话虽然消息为空，页面顶部仍会把上一轮那整段回答显示出来，看起来就是“旧的对话还在”。这与 0.5.0 约定的「聊天页不再堆放大段讲解，改为一行入口」相矛盾。

## 改动

- `app/src/main/java/cn/aibandu/AiEngine.kt`
  - 全书（`type=="book"`）范围不再写入 `explanation` / `revisions`：全书的讲解就是 AI 自己在讲解页维护的 `lectureDoc`。
  - 提示词里的 `savedExplanation` 对全书范围传空，不再把第一次回答重复塞进上下文（原本最多 2000 字）。
- `app/src/main/java/cn/aibandu/MainActivity.kt`
  - `chat()`：只在章节/页面范围渲染「已保存讲解」；全书范围保留「本次对话带入全书讲解 · 第 N 版」+「查看全书讲解」一行入口。
  - `chat()`：新开的全书会话不再自动发起一次生成，等读者先提问；章节/页面首次进入仍自动生成讲解。自动补生成也只在真正新打开范围时触发（补上 `auto` 判断），从「历史」进入旧会话不再误触发。
  - `chatActions()`：全书对话的「更多」里去掉「讲解历史 / 恢复」——那份历史已不再展示，讲解的版本历史以讲解页为准；其余项不变。
- `app/src/androidTest/java/cn/aibandu/ReaderTest.kt`
  - 新增 `testNewWholeBookConversationStartsEmptyAndKeepsOldOneInHistory`：先跑一轮夹具对话，再从全书范围新开对话，断言页面不再出现上一轮回答、会话数变为 2、且仍提示带入了讲解。
  - 同步更新 `testWholeBookReplyIncludesActualTextBeforeAnalysis`：全书范围不再另存 `explanation`，改为断言回答写进了该会话的消息里。
- `app/build.gradle.kts`：versionCode 9 / versionName 0.5.1。
- `README.md`：新增 0.5.1 说明。

## 验证结果

| 项目 | 结果 |
| --- | --- |
| JVM 单元测试 | 40 项通过（6 个测试类），0 失败 |
| Android 10 / API29，1080×1920，420dpi | 24 项设备测试通过，0 失败；原始结果 `fresh-conversation/instrumentation-result.txt` |
| 界面证据 | `fresh-conversation/book-chat-fresh.png`：新开对话页只有「本次对话带入全书讲解 · 第 2 版」一行与「查看全书讲解」，聊天区干净 |
| 回滚验证 | 临时去掉上述两处修复后，新测试失败：`A new conversation must not carry the previous conversation's answer`；恢复后通过。说明该测试确实能抓住用户报的问题 |
| lintDebug | 通过，0 错误；报告 `app/build/reports/lint-results-debug.html` |
| APK | `dist/AI伴读-0.5.1-debug.apk`，versionCode 9 / 0.5.1，minSdk26、targetSdk36，v2 签名校验通过；校验值 `dist/SHA256-0.5.1.txt` |

测试使用确定性协议夹具，不代表真实云端模型调用成功；插桩测试只在 `emulator-5584` 运行，没有清除应用数据以外的用户内容。

## 未验收

- 真实服务商、真实手机上的本 APK 未经本轮验证；讲解内容质量仍需人工判断。
- 早期版本已在全书范围写入的 `explanation` 字段不再读取、不再展示，也不做删除迁移；旧对话本身在「对话历史」里仍可完整查看。
