# 0.14.0 伴读选字浮动菜单

## 行为与实现

长按正文保留 WebView 原生选区高亮、手柄与拖动操作，使用伴读自有圆角菜单「复制 · 问伴读 · 全选」。暖白／墨绿与夜间配色复用 UiKit 和阅读主题；菜单不抢 WebView 焦点，按完整可见选区避让并限制在阅读窗口内。

ReaderView 包装原生 ActionMode，创建和更新时清空系统操作项；SelectionMenu 使用不抢焦点的 PopupWindow。全选转发 WebView 原生全选菜单回调，兼容 WebView 自有资源 ID（匹配系统本地化全选标题），避免脚本替换 Range 结束原生手柄模式。reader.js 的 selectionchange 携带版本与可见矩形；原生端立即隐藏旧浮层，短暂合并变化后定位。复制／问伴读在点击时重新读取当前选区，校验版本、ActionMode 和页面附着状态，拒绝过期回调。

复制写入系统剪贴板并退出选字；问伴读复用 captureSelection、SelectionDiscussion 和现有讨论页，不自动请求 AI。全选覆盖整书正文，保留选区供后续操作。点正文空白或返回键先结束选字；偏好重排、窗口大小变化、离开阅读页和销毁均清理浮层。

## 开发与审阅证据

- 初始红灯：`.tooling/selection-menu-red.log`，旧实现缺少自有浮动菜单。首项真实长按进入讨论绿灯：`.tooling/selection-menu-green.log`。
- 扩展专项发现脚本全选和程序化替换 Range 会结束原生 ActionMode：`.tooling/selection-menu-expanded.log`、`.tooling/selection-menu-diagnostic.log`；原生全选最初因 WebView 私有资源 ID 未匹配而无效，读取实际菜单后改用平台本地化标题匹配，整书24段校验通过：`.tooling/selection-menu-nativeall3.log`。程序化改选区不代表用户拖动，调整复制测试改为真实触摸手柄。
- 独立只读代码审阅发现两项重要问题：顶部跨行选区仅取首行，菜单可能遮挡后续行；窗口尺寸重排未清理选区。跨行红灯 `.tooling/selection-menu-multiline-red.log` 记录菜单实际覆盖选区；改为合并全部可见行边界。
- 窗口尺寸测试最初仍受 LinearLayout 权重支配，未真正改变 WebView 高度；修正为 weight=0，并断言实际高度缩小，再临时移除重排修复复现：`.tooling/selection-menu-resize-red.log`。恢复 ReaderView.onSizeChanged 与 JS 重排清理后执行最终回归。
- 手柄拖动由原生独立窗口处理，不能仅依赖 WebView.onTouchEvent；selectionchange 立即隐藏旧菜单，再按新选区重现，真实拖动与复制测试覆盖此路径。

## 最终验证

- 最终 APK 全量 JVM 99 项通过，构建与 lint 成功，lint 0 error／17 warning，见 `.tooling/selection-menu-final-build.log` 与 `app/build/reports/lint-results-debug.txt`。
- 最终 APK 全量设备 100 项通过（包含选段／菜单专项21项），见 `.tooling/selection-menu-full-device.log`。首次 Gradle connected 运行中断后遗留 UTP 子进程和文件锁，第二次 connected 因报告文件占用失败；等待原测试进程完整结束、夹具正常清理后，重新安装最终 APK，使用 `adb shell am instrument -w cn.aibandu.test/android.test.InstrumentationTestRunner` 完整重跑取得100项通过，未跳过测试。
- 新增覆盖包括：实际手柄拖动并复制、重复提问点击只创建一轮讨论、全选整书24段后提问无自动请求、版本过期与空选区防护、返回及正文空白关闭不翻页、偏好重排、实际窗口尺寸变化、离开页面清理、夜间及屏幕边缘触摸目标、顶部跨行避让。
- 包名 `cn.aibandu`，版本 `28 / 0.14.0`。`adb install -r` 覆盖安装成功，前后原5本书完整 state.json SHA256 一致，见 `.tooling/selection-menu-upgrade-before.json` 与 `.tooling/selection-menu-upgrade.py`。签名与0.13.0一致，证书 SHA256 为 `ca964a98697c657606513eb0c699ec9d92b8c2f538aff100684491e71ccd45ae`。
- 交付 `dist/伴读-0.14.0-debug.apk`，与最终构建产物逐字节一致；包内 reader.js 与最终源码逐字节一致。APK SHA256：`291fffd1898c3d4c19337db56ebde44591a67ed048b865daa699a18ef245ab0b`，另存 `dist/SHA256-0.14.0.txt`。
- 窄屏专项中硬化测试代码后（每个用例固定阅读偏好、复制前重读当前选区、拖动目标限制在选区同一行），在恢复的 1080×1920／字体 100% 下重跑全量设备测试，100 项再次全部通过（291 秒），见 `.tooling/selection-menu-full-device.log`；应用源码与 APK 均未因此改动。
- 小屏与130%字体专项：840×1680、density 420（320dp 宽）、系统字体 130%，选段专项 21 项全部通过，见 `.tooling/selection-menu-small.log`（脚本记录前后配置，运行前为 840x1680 / 1.3，运行后仍为 840x1680 / 1.3，证明整轮都在窄屏下执行）。另两次全量复跑同样 21 项通过，见 `.tooling/selection-menu-small-2.log`、`.tooling/selection-menu-small-3.log`，合计 63 项无失败。首次运行曾失败 2 项：复制得到的字符与长按首个字符不同、拖动目标落在另一行。固定阅读偏好并在点击前读取选区、把拖动目标限制在选区同一行之后，两次单测与三次全量均未再复现，判定为测试对残留偏好与换行位置敏感，不是产品缺陷；本轮未改动任何应用源码。结束后已恢复 1080×1920、字体 100%，前后配置见 `.tooling/selection-menu-display-before.json`。

截图：[普通菜单](selection-menu/selection-menu.png)、[真实拖动后](selection-menu/selection-menu-drag.png)、[顶部跨行避让](selection-menu/selection-menu-multiline.png)、[夜间菜单](selection-menu/selection-menu-night.png)。

小屏实拍：[菜单](selection-menu/selection-menu-small.png)、[拖动后](selection-menu/selection-menu-drag-small.png)、[跨行避让](selection-menu/selection-menu-multiline-small.png)、[夜间菜单](selection-menu/selection-menu-night-small.png)，均为 840×1680、字体 130%。

## 范围与限制

使用 Android 10 模拟器 emulator-5586 验证。其他 ROM、更新版 WebView、Android 13+ 剪贴板预览和实际分屏环境未实测；窗口尺寸变化使用设备上实际改变 WebView 高度验证。默认不调用真实云端接口，协议行为沿用既有测试夹具。
