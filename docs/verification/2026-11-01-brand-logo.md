# 0.11.2 品牌：新图标、改名「伴读」、启动页文案

日期：2026-11-01

## 需求

用户提供一张 1254×1254 的方形图标（深绿圆角底、白色与薄荷绿两只对话气泡压在摊开的书页上），要求：

1. logo 换成这张图；
2. 应用名由「下文」改为「伴读」；
3. 加载页改为「伴读·让每一次阅读，都有回声。」

## 实现

- 图标来源固定在 `tools/BrandIcon.java`，用 JDK 直接运行，不引入第三方图像库：
  `java tools/BrandIcon.java <source.png> app/src/main/res docs/verification/brand/icon-report.txt`
- 处理步骤：按「饱和色众数」实测品牌绿 `#018350`，以该色为锚点裁掉白页（1254 → 995，偏移 129,135）；再从边界泛洪清掉页面底色，让圆角保留自身的抗锯齿；最后外扩 2px 收边，去掉原图边界那一圈与白页混合出的浅色光晕。
- 产出：
  - `mipmap-{m,h,x,xx,xxx}dpi/ic_launcher.png`（48/72/96/144/192，圆角外透明，作为旧版图标与工具兜底）；
  - `mipmap-*/ic_launcher_foreground.png`（108/162/216/324/432，品牌绿铺满整张画布，图案按 0.75 内缩，供启动器裁切，四角不再露出白页）；
  - `mipmap-*/ic_launcher_monochrome.png`（同一套尺寸，只保留气泡与书本的浅色剪影，同样按 0.75 内缩，供 Android 13+ 主题图标着色）；
  - `drawable-nodpi/logo_mark.png`（384，圆角外透明，启动页使用）。
- 前景比例：原始素材里「气泡 + 书本」宽占方块 74%，而自适应图标只保证中心 66/108（61%）的安全区，满幅摆放会顶到边框、被启动器裁掉。`tools/BrandIcon.java` 的 `MARK_SCALE = 0.75` 把整块图形连底缩到画布 75% 居中，图案宽约 56%（实测 bbox 96–335 / 432），稳稳落在安全区内，与相邻图标视觉重量一致；底绿与背景层同色，内缩边缘看不出来。
- `res/mipmap-anydpi-v26/ic_launcher.xml` 组装自适应图标：背景 `@color/brand_green`（`values/colors.xml`）、前景、`monochrome`。
- `AndroidManifest.xml` 的 `android:icon` 由 `@drawable/ic_launcher` 改为 `@mipmap/ic_launcher`，旧的矢量图标文件删除。
- `strings.xml`：`app_name` 改「伴读」，`brand_tagline` 改「让每一次阅读，都有回声。」；启动页在应用名上方加 92dp 的品牌图标，标题 42sp 墨绿衬线、标语 16sp 灰绿，整体读作「伴读 · 让每一次阅读，都有回声。」。启动页展示时长、跳过重建的策略未变。
- 书架标题与默认封面品牌字样都由 `R.string.app_name` 渲染，随改名自动生效。

## 验证

- JVM 单元测试 85 项通过；设备端 UI 测试 68 项通过（模拟器 AiBanduUiTest）。
- `lintDebug`：0 error、17 warning，均为既有条目（依赖版本提示、setText 拼接、自定义 View 构造器等）；新增的两条图标提示已按提示处理——补 `monochrome`，自适应图标放回标准 `mipmap-anydpi-v26`，仅保留「minSdk 已是 26，v26 目录多余」这条提示性说明。
- 模拟器（API 33 级 AOSP Launcher）实测截图：
  - 应用抽屉：图标为整块深绿圆角方块，图案居中无白边、无白底衬，名称显示「伴读」；
  - 启动页：图标 + 「伴读」+「让每一次阅读，都有回声。」；
  - 书架：标题与书籍封面品牌字样均为「伴读」。
- 首轮交付后按用户反馈调整：图案原本满幅，桌面看是「撑满、顶到边框」，改为 0.75 内缩后与同排图标比例一致，重拍截图 `shots/launcher.png`。
- 覆盖安装（同包名 `cn.aibandu`、同签名）成功，安装后 `files/books` 仍是原有 5 本书。
- 构建：`versionCode 24`、`versionName 0.11.2`，产物 `dist/伴读-0.11.2-debug.apk`，SHA256 见 `dist/SHA256-0.11.2.txt`。

## 未验证 / 边界

- 只在模拟器的 AOSP Launcher 上看过裁切效果，没有在国内常见 ROM（小米、华为等）上复核圆角与主题图标的实际表现。
- Android 13「主题图标」只做了资源与剪影生成，未在开启该功能的环境里实拍。
- 未调用真实云端接口；本轮不涉及任何 AI 链路。

## 截图

`docs/verification/brand/shots/` 下：`launcher.png`、`splash.png`、`shelf.png`；图集见 `docs/verification/brand/index.html`。
