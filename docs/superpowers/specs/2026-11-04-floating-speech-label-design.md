# 朗读浮动标签设计（0.16.2）

## 需求与参照

用户要求「朗读的时候出现一个移动标签，可以暂停调节语速，参考 rikkahub 的实现」。

参照对象：RikkaHub 的 `TTSController`（`app/src/main/java/me/rerere/rikkahub/ui/components/ui/TTSController.kt`），挂在 `RouteActivity` 根布局的常驻浮层，朗读时自动出现、停止后隐藏，显示当前段/总段与播放位置，提供暂停/继续、跳过、快进、停止和 0.5–2.0× 语速选择器；状态来自 `LocalTTSState`。

本项目的现状与约束：

- 单 `MainActivity`，页面是函数，`show()` 每次 `setContentView(root)` 重建整棵内容树；纯代码 UI，无 XML 布局。
- 朗读由前台 `SpeechService`（系统 TextToSpeech / 阿里云 CosyVoice + MediaPlayer）驱动，状态在 companion 的 `SpeechState` + `observe()` 发布，与 Activity 生命周期解耦。
- 原控制入口只有 `SpeechUi.player()` 底部面板和通知；语速在设置面板里保存，保存即 `STOP`，必须重新开始朗读才生效。
- 没有 `SYSTEM_ALERT_WINDOW` 权限，也不该为应用内控件申请它。

## 方案

### 1. 浮层放在哪里

新增 `SpeechFloat.kt`，把一个全屏、不可点击的 `FrameLayout` 挂到 `activity.window.decorView`，浮标是它的子 View：

- `setContentView()` 只清 `mContentParent`，不动 decorView 的直接子 View，因此**跨 `show()` 重建保留**。
- 属于应用窗口内浮层，**不需要悬浮窗权限**，也不在 Activity 销毁后残留（后台仍由通知/MediaSession 控制）。
- 空白区域不消费触摸，事件继续下发给内容页，不会挡住翻页、选字和 WebView 长按。
- 不复用 `PopupWindow`（`SelectionMenu` 那种）：PopupWindow 依附内容 View，切页即消失。

### 2. 显隐与状态

`MainActivity` 常驻注册一个 `SpeechService.observe()`，`onDestroy` 移除并 `destroy()`：

- `state.active == true` → attach 并渲染；`false` → 从 decorView 移除（不是 `GONE`，避免隐藏控件仍进入无障碍/测试 View 树）。
- `complete` / `error` / `paused` 仍视为活跃，保留「重播 / 重试 / 继续」入口；只有 `STOP` 后 `state` 归零才隐藏。
- `SpeechState` 增加 `rate` 字段，由 `publish()` 从当前会话的 `settings.rate` 填入，浮标因此不需要再读 Store，也不会和 Service 实际语速脱节。

### 3. 形态与交互

折叠胶囊（约 224dp 宽）：拖动把手 / 暂停·继续 / 当前语速 `1.0×` / 展开箭头。
展开面板（约 248dp 宽）：状态与段数、语速 SeekBar、上一段 / 下一段、停止、完整播放器、折叠。

- 拖动只从把手发起，按钮点击不受影响；移动时夹在状态栏/导航栏安全区内，松手 `ValueAnimator` 吸附到最近侧边。折叠/展开、屏幕尺寸变化后重新夹位置。
- 展开状态在 Activity 存活期间保持，用户展开一次后语速随时可调。
- 色彩复用 `UiKit` 暖白 + 墨绿；阅读页夜间主题时跟随 `ReadingColors` 的卡片底色、文字色与按钮底色。所有按钮 `contentDescription` 齐全、触控目标 ≥48dp。
- 「完整播放器」仍打开原 `SpeechUi.player()` 底部面板，原功能零删减；朗读浮标是新增快捷入口，不替代面板与通知。

### 4. 语速即时生效

新增纯 Kotlin `SpeechRates`（0.5–2.0×、步进 0.1、进度 0–15、格式化），设置面板与浮标共用同一套刻度，避免两处漂移。

新增 `SpeechService.setRate(context, rate)`：

1. 把新语速写回 `config.tts`（保留密钥、模型、音色等其他字段），即使当前没有朗读也生效于下次播放。
2. 更新会话内 `settings.rate`。
3. **丢弃旧语速音频**：`invalidate()` 取消在途合成、`releasePlayer()` 释放并删除当前 MP3、清掉预取的下一段、停掉系统 TTS 当前 utterance。
4. 正在播放/缓冲 → `desiredPlay=true; playChunk()` 按新语速重新合成并**重播当前段**；暂停/完成/错误 → 不打断，只 `publish` 刷新状态，用户点继续/重播/重试时自然走新语速（暂停态的 player 已释放，`resume()` 会重新合成）。

选择「重新合成当前段」而不是 `MediaPlayer.setPlaybackParams(speed)`：阿里云合成请求体 `input.rate` 已经决定音频本身的语速，播放端再变速会双重叠加；统一由合成侧决定，系统 TTS 与云端行为一致，也不改动既有协议与 `SpeechTest` 的 `input.rate` 断言。代价是调一次语速会触发一次云端合成、当前段从头开始，属于可接受的边界（见验证文档）。

`SpeechUi.settings()` 的保存逻辑不变（保存其它字段仍 `STOP` 当前播放），只把进度换算换成 `SpeechRates`。

## 不做的事

- 不申请 `SYSTEM_ALERT_WINDOW`、不做跨应用悬浮窗；Activity 退出后靠通知控制。
- 不加秒级进度条与「快进 5s」：现有引擎没有可靠的跨段 seek / 位置模型，`PlaybackState` 用 `PLAYBACK_POSITION_UNKNOWN`，只展示段级进度。
- 不改通知、MediaSession、音频焦点、WakeLock、密钥存储与备份格式。
