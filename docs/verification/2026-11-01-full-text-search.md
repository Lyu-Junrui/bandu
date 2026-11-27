# 0.13.0 全文搜索

## 功能与实现

阅读页中央点按呼出工具，右上角「更多 → 搜索全文」进入独立底部面板。输入关键词后在当前整本书的本地正文中搜索，按正文顺序列出章节与命中句，关键词高亮；点击结果收起面板和键盘，按原片段 ID 与 UTF-16 偏移定位，沿用阅读器原有短暂段落高亮。

同段重复词、重叠命中均按每处位置分别列出；每批显示 100 条，可继续加载至完整结果。旧书无需重新导入，关闭搜索不会改变阅读位置。同书保留关键词、加载数量和列表位置，不同书籍隔离；会话保存在进程内，不写入书籍或接口配置，Activity 重建不丢失已有会话数据。

`FullTextSearch` 使用正文索引检索，结果以每段 IntArray 保存命中偏移，列表取行时才生成上下文，避免为大量命中提前复制句子。`FullTextSearchSheet` 复用 AppSheet / UiKit / 原生 ListView，输入防抖 250ms，工作线程检查中断，主线程用版本号拒绝过期结果；关闭面板及销毁 Activity 均取消任务并关闭线程。删除书籍同步移除该书的内存搜索会话。

匹配规则：去除输入首尾空白，连续字面匹配，忽略英文大小写，不跨段落、不分词、不做正则或模糊搜索、不做图片 OCR。长句最多取命中前后各约 65 个 UTF-16 字符的上下文，边缘不切断代理对；命中文字自身完整保留。

## 验证证据

- 初始 JVM 红灯：`.tooling/search-unit-red.log`，缺少检索类；实现后 `.tooling/search-unit-green.log` 全量通过。
- 设备红灯：`.tooling/search-device-red.log`，原有产品缺少入口和面板。初轮集成测试发现两项测试问题：无障碍窗口尚未就绪，以及把阅读页页首位置误认为命中位置。改为等待真实菜单可访问，并通过 reader.capture 的当前页片段范围验证章节命中。修正后最初 7 项专项通过，见 `.tooling/search-device-green2.log`。
- 独立只读审阅发现两项需修复问题：密集命中提前复制全部上下文导致内存放大；Activity 销毁时未显式 dismiss 搜索面板。新增百万命中和销毁专项，先复现后修复。另补删除书籍时清理会话、无结果返回空列表，避免无用正文引用。
- 内存红灯：`.tooling/search-memory-red.log`，百万处命中在 96MB JVM 堆限制下实际 OutOfMemoryError。紧凑位置 + 按需上下文后，在同样限制下全量 99 项 JVM 测试通过：`.tooling/search-memory-green.log`。独立审阅者另在 128MB JVM 复现旧实现 OOM，并复审确认修复。
- 生命周期红灯：`.tooling/search-lifecycle-red.log`，销毁后清理搜索窗口时出现窗口已移除异常。显式 onDestroy dismiss 后设备专项通过。
- 全量 JVM 99 项、设备 90 项，均 0 failure / error / skipped；`assembleDebug` 与 `lintDebug` 通过，lint 0 error、17 warning，与 0.12.0 一致：`.tooling/search-full-final.log`。设备全量耗时 4m09s（含构建 / lint）。
- 审阅小修补后，最终源码再跑 JVM 99 项、构建、lint 及搜索设备专项 8 项，全部通过：`.tooling/search-final-targeted.log`。包含入口、取消不移位、结果高亮与章节、加载完整结果、快速换词与空结果、重开恢复、同段后一次命中和其他章节定位、真实键盘夜间显示、书籍隔离、Activity 销毁；部分流程合并在同一测试中。
- 小屏专项：840×1680、density 420（320dp 宽）、字体 130%，8 项搜索设备测试全部通过：`.tooling/search-small-screen.log`。包含真实键盘、首条结果可见可点、加载按钮完整露出、长段落的重复命中定位和滚动恢复。检查截图后已恢复 1080×1920 / 字体 100%。

## 覆盖安装与产物

- 测试开始前记录模拟器原有 5 本书的完整 state.json SHA256，全部测试后仍一致：`.tooling/search-upgrade-before.json`、`.tooling/search-upgrade.py`。
- 交付前先 `adb install -r -d` 覆盖为 0.12.0，再 `adb install -r` 升级到 0.13.0，均 Success；两次安装后再次逐书核对完整状态 SHA256，均与任务前一致。未卸载或清空应用数据。
- 包名 `cn.aibandu`，versionCode 27 / versionName 0.13.0；安装后 dumpsys 已确认。apksigner 验证通过，证书 SHA256 与 0.12.0 相同：`ca964a98697c657606513eb0c699ec9d92b8c2f538aff100684491e71ccd45ae`。
- APK：`dist/伴读-0.13.0-debug.apk`，12,016,667 bytes。
- SHA256：`8425fb712e61cb03ec6538bd58f5c7e063f3f1036959bc77a5c1fd395bdf38f0`，另存 `dist/SHA256-0.13.0.txt`。

## 实拍与限制

- [搜索结果](full-text-search/results.png)、[恢复列表位置](full-text-search/restored.png)、[原文定位](full-text-search/jump.png)、[夜间真实键盘](full-text-search/keyboard-night.png)。
- [小屏结果](full-text-search/small-results.png)、[小屏恢复列表](full-text-search/small-restored.png)、[小屏原文定位](full-text-search/small-jump.png)、[小屏夜间键盘](full-text-search/small-keyboard-night.png)。截图为专用本地测试书。
- 环境为 Android 10 / API 29 模拟器；其他 Android / ROM / WebView 未实测。搜索不依赖网络，未调用真实云端接口；既有 AI 流程的回归使用协议夹具，不代表真实模型质量。
- 保留此前测试后的模拟器接口状态，不重新配置真实接口；本轮不宣称恢复上一轮已清理的接口信息。
- 当前固定工作区已有多轮未提交成果，本轮未混合提交、合并或推送。
