# 0.12.0 选中原文后提问

## 功能

用户确认采用「先填写自己的问题」：正文长按选字 → 系统选字菜单「问伴读」→ 显示原文和出处的独立讨论 → 主动发送。进入时不填默认问题、不请求 AI、不自动弹键盘。每次选段另开讨论，保留旧草稿；讨论进入本书历史，沿用流式回答、引用弹窗、笔记与返回阅读。

`reader.js` 使用 Range 与各 reader-source 文本节点的交集输出 UTF-16 位置，`SelectionDiscussion` 在不可变原文索引中逐字校验并合并跨样式片段。跨段选区允许跳过纯图片的空文本片段，但不允许跳过正文。选段、所在完整段落为必需上下文，邻近前后各一段为可选上下文；预算统一采用既有 TokenBudget，必要时收缩历史、总览与邻段，不能截断选中原文。

`ReaderView` 包装原生 ActionMode，保留复制等系统菜单；菜单点击时才读取当前选区，重复点击及已关闭菜单的异步回调受保护。`SelectionDiscussionViews` 按实际排版溢出显示展开按钮，回答结束不重建不变的选段卡片。

## 验证过程

- 核心功能先红后绿：`.tooling/selection-unit-red.log`、`.tooling/selection-unit-green.log`，设备初始缺少选段功能失败记录 `.tooling/selection-device-red.log`。
- 初始六项选段设备专项通过：`.tooling/selection-device-green2.log`。
- 独立只读审阅发现五个功能边界，全部补充回归复现：字符预算误拦截有效请求、窄屏短选段不能展开、回答完成后收起原文、单字原文跳到段首、跨图片选择被误判为缺正文。失败证据 `.tooling/selection-review-red.log`；修复后选段专项 11 项通过，`.tooling/selection-review-green2.log`。
- JVM 全量 91 项，0 failure / error；lint 0 error、17 warning（与 0.11.3 一致）；`assembleDebug` 通过。证据 `.tooling/selection-review-green2.log` 与 app/build 的测试 / lint 报告。
- 第一轮完整设备回归有一项测试时序错误：测试清空选区后仍操作旧菜单。后续独立复测暴露测试辅助代码的空值强转，导致模拟器测试进程退出。测试改为分别验证 DOM 选区映射和真实原生长按菜单，并把 UI 线程异常传回测试线程；没有通过修改产品的过期菜单保护来迁就测试。
- 上述测试退出时，模拟器留下协议夹具接口配置。交付前仅清除了识别出的 fixture 接口四个字段，阅读偏好保留，原数据库备份在 `.tooling/selection-db-recovery/after-tests-backup.db`；模拟器需重新填写接口。不宣称本轮保留了测试前的模拟器接口配置。APK 不包含夹具配置，真实设备覆盖安装的接口配置迁移未另行实测。

## 交付检查

- 最终全量设备回归：`connectedDebugAndroidTest` 82 项，0 skipped / failed，Android 10 / API 29，耗时 3m20s。证据 `.tooling/selection-full-device-final.log`。
- 小屏专项：840×1680 / density 420（320dp 宽）、系统字体 130%，选段专项 11 项全部通过，包含长按、跨样式、跨段、重复句、单字引用位置、窄屏展开、完成后保持展开、预算、真实键盘、草稿与返回位置。证据 `.tooling/selection-small-screen.log`。结束后已恢复 1080×1920、字体 100%。
- 覆盖安装专项：先安装 0.11.3，再安装 0.12.0，均 Success；安装前后 5 本书完整 state.json SHA256 一致，清理模拟器接口夹具后再次一致。脚本 `.tooling/selection-upgrade.py`，快照 `.tooling/selection-upgrade-before.json`；未使用卸载或清空应用数据。
- 包信息：安装后的 `dumpsys package` 为 versionCode 26 / versionName 0.12.0；apksigner 校验通过，证书与前版一致。

## 产物与限制

- APK：`dist/伴读-0.12.0-debug.apk`，包名 `cn.aibandu`，versionCode 26 / versionName 0.12.0，11,726,708 bytes。
- 签名证书 SHA256：`ca964a98697c657606513eb0c699ec9d92b8c2f538aff100684491e71ccd45ae`，与前版一致。
- APK SHA256：`dist/SHA256-0.12.0.txt`。
- 实拍：[选字菜单](selection-discussion/selection-menu.png)、[选段讨论](selection-discussion/selection-discussion.png)、[真实键盘](selection-discussion/selection-keyboard.png)。
- 小屏实拍：[菜单](selection-discussion/small-selection-menu.png)、[讨论](selection-discussion/small-selection-discussion.png)、[键盘避让](selection-discussion/small-selection-keyboard.png)。
- 未调用真实云端接口。请求及回答引用通过注入协议夹具验证，不代表真实模型回答质量。设备环境为 Android 10 / API 29 模拟器；其他 WebView 版本、国内 ROM 原生菜单行为未实测。

## 实施判断

- 保留当前固定工作目录与既有未提交交付，不混合提交、不合并、不推送；审阅比较 `.tooling/selection-baseline` 的任务前快照。
- 预算以现有 TokenBudget 为唯一依据，避免 ASCII 总览按字符计数被误拦截；来源原文仍须完整。
- 纯图片片段允许跨越，不允许省略非空正文；附近上下文取紧邻的非空文字段。
- 审阅者列为 Minor 的四项来源交互问题，按其实际影响提升为本次必须修复的问题，全部完成回归。没有遗留已知审阅问题。
