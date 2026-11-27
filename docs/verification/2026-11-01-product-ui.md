# 全应用界面统一 · 0.8.0 源码验证

日期：2026-11-01。目标为用户要求的“所有页面都做成大厂风格”，明确覆盖原先粗糙的目录与更多菜单。用户已授权后续细节直接决定。

## 当前结果

全部应用页面沿用暖白/墨绿、统一线性图标与原生控件；MainActivity 已没有默认 setItems、系统消息/确认/输入弹窗。AppSheet 统一标题、关闭、用途说明、滚动、底部操作及键盘避让；阅读设置保留已有原生 positive button 行为，但已定制外观。Android 文件选择器属于系统界面，沿用系统行为。

| 范围 | 结果与权威证据 |
| --- | --- |
| 书架/空态 | 封面与阅读进度保留，状态标签、次级图标入口；product-shelf.png、empty-shelf.png；UiTest 空书架与长书名测试 |
| 目录 | 180章夹具搜索至第153章仍绑定c152原对象；当前章节标记、返回当前、无结果状态、关闭不改位置；ProductUiTest 目录测试、product-directory*.png |
| 阅读/夜间 | 原全屏排版与翻页保留；目录/更多随阅读背景；product-night-directory.png、product-reader-more.png；29项ReaderTest回归 |
| 阅读设置 | 手柄、标题、关闭与定制完成按钮；原实时预览/持久化保持；product-reading-settings.png、ReadingSettings设备测试 |
| 四类更多 | 书籍/阅读/讲解/聊天均为语义操作面板；图标、标题、说明，删除单独分隔与确认；product-*-more.png |
| 讲解/聊天/空对话 | 保留完整正文、模型名、气泡与输入区；统一菜单；product-lecture.png、product-chat-start.png、chat-messages.png；原UiTest功能回归 |
| 历史/版本 | 卡片历史行；版本选择与恢复预览面板，恢复前保留当前讲解；ProductUiTest版本恢复、UiTest按天分组；product-history/lecture-versions/restore-version.png |
| 笔记 | 标题副标题、数量、来源标签与编辑/删除；长文本编辑，空值提示不丢草稿，改正后提示消失；ProductUiTest笔记测试、product-notes/note-editor.png |
| 书籍记忆 | 版本标签、正文、待确认原/新内容与接受/拒绝分层；用量简化为输入/输出；product-memory.png；原协议夹具确认测试 |
| 设置/模型 | 分组卡片、原生开关、固定保存区；模型面板只填表不提前保存；product-settings/model-picker.png，UiTest预设/超大预算测试 |
| 引用/确认/错误/长消息 | 同一AppSheet；引用仍高亮且去原文是独立动作；quote-popup.png、product-error.png、原引用/草稿/定位测试 |
| 小屏/字体/键盘 | 900×1600、420dpi、130%系统字体，8项ProductUiTest全部通过，真实IME下搜索与笔记保存可点；small-largefont/截图与tests.txt |

[直接浏览实际截图图集](product-ui/index.html)。截图为真实模拟器画面，非设计稿。

## 执行结果

- `gradlew.bat testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest --console=plain`：BUILD SUCCESSFUL，退出码0。JVM **43项**，0失败/错误/跳过；lint **0错误、17警告**（既有硬编码文案、自定义View构造器及依赖等）。见 product-ui/build.log、unit-tests.json、lint.txt。
- `adb -s emulator-5586 shell am instrument -w cn.aibandu.test/android.test.InstrumentationTestRunner`：**OK (45 tests)**，103.822秒。ProductUiTest8 + ReaderTest29 + UiTest8。见 product-ui/device-tests.txt。
- 小屏与大字体专项：**OK (8 tests)**，27.501秒。完成后已恢复原1080×1920和font_scale=1.0。
- JDK仅在命令进程内使用已有JDK21，未更改系统JAVA_HOME；编译target仍17。模拟器为Android10/API29。

## 真实失败与修复

1. 新目录/当前章节/菜单说明测试先在旧界面产生3个预期失败，再全部通过。空笔记测试先失败，再实现就地校验。
2. 目录改为ListView后，旧测试在同一主线程调用内立刻找尚未布局的行，导致测试NPE；改为等待布局后再点AI讲解，业务行为保持原语义。后续全量45项通过。
3. 独立审查发现空笔记错误提示在有效文字输入后残留。新增断言先失败，TextWatcher清除提示后通过，最终全套通过。
4. 真IME截图显示全屏目录底部被键盘盖住：footer屏幕y1758–1884，IME顶部1145。初版检查使用root相对坐标，不能反映窗口在屏幕上的偏移；改用getLocationOnScreen与真实AccessibilityWindowInfo输入法边界后得到正确失败。去除弹窗继承的沉浸标记，保留阅读Activity全屏；RED→GREEN，截图中搜索结果与底部按钮均在键盘上方。
5. 笔记键盘测试曾把正文中“保存”二字匹配成按钮；限定Button类与完整文本后，真实屏幕点按保存成功。这是测试选择器问题，未为其修改业务代码。
6. 终稿检查将此前40/46dp的聊天圆形按钮、阅读进度和设置选项扩为48dp；全书对话的重新生成入口明确范围，无效接口地址显示中文填写指引。新增范围与错误提示断言分别观察失败后修复。一次回归在测试APK重新安装时被测试操作中断，该次不计为通过；最终结果以重新运行的完整日志为准。
7. 启动页真实截图显示ScrollView默认焦点高亮形成灰色大矩形，关闭该系统焦点效果后背景统一，保留原文案与时序，见startup.png。之后一轮全套的大书测试发生1次“No actual page”：测试只等过早的ready标记，未等窗口尺寸变化后的重排完成；测试辅助函数改为最多10秒等待真实非空页面，永久空白仍失败。大书定向1项通过、最终全套45项通过；未为此修改生产阅读器逻辑。

## 独立审查与裁定

使用 requesting-code-review / executing-plans 的独立只读审查，基于任务开始快照与新增文件，未把工作区既有未提交业务改动算成本轮。静态审查无Critical/Important；1项笔记提示Minor已按原校验交付范围修复并RED→GREEN，没有遗留Minor。

审查留待核验的IME与大字体已补充实际设备验证。其他裁定：真实云端供应商与生成质量不在本次UI变更中调用，仍按原配置使用；API30+、其他OEM、横屏/折叠屏未做设备验证。旧EPUB书内脚注限制保留。源码中此前的翻页修复与「下文」品牌/启动页保留，不把本次测试结果当作它们全部平台生命周期行为的独立证明。

## 交付与工作区

实施期间曾按“暂不打包”约定只验证源码；用户随后明确授权“差不多优化好了就打包apk吧”，已按最新要求统一交付。

- APK：`dist/下文-0.8.0-debug.apk`，11,193,573字节，版本0.8.0/code15，显示名称「下文」，包名cn.aibandu，minSdk26/targetSdk36。
- SHA256：`97209b7519b38055966f634aab61e47c4b585736322dbd9f99d7d53f0e735765`，另存dist/SHA256-0.8.0.txt。
- APK Signature Scheme v2校验通过。签名证书SHA256 `ca964a98697c657606513eb0c699ec9d92b8c2f538aff100684491e71ccd45ae`，与此前0.7.0 APK相同；证据见product-ui/apksigner.txt、apk-metadata.txt。
- 模拟器先写入持久化夹具，再`adb install -r`覆盖安装交付APK，成功后在新进程读取书籍记忆/版本、阅读位置、笔记、聊天草稿，全部断言通过（1项写入+1项读取）。见upgrade-seed/install/read.txt。此为模拟器覆盖重装证据，未声称已在实体手机升级验证。

继续保留当前codex/immersive-reader分支与全部既有未提交更改，没有合并、推送、删除工作区或整包提交混合业务代码。原任务前快照和审查diff位于.tooling/product-ui，用于区分本轮UI改动与之前/同时加入的更名与阅读修复。
