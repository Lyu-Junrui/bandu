# 伴读 TTS 设计

用户于 2026-11-02 授权直接实施并自行决定细节。

## 目的与方案
正文从当前 UTF-16 阅读位置连续朗读到书尾；本书总览及已完成的 AI 回答可独立播放。默认阿里云百炼 CosyVoice，另提供 Android 系统 TTS。采用原生 Kotlin + Android 媒体前台服务，复用 AppSheet、UiKit、KeyVault 与 Store，不改变 AI 请求、书籍索引和既有阅读进度。

考虑过仅系统 TTS（配置体验依赖另装引擎）、内置阿里云 SDK（增加 native 包与平台依赖）、直接官方 HTTP 接口。选最后一项并支持系统 TTS：短分段合成 MP3，MediaPlayer 播放，最多保留当前和下一段音频，后台 MediaSession / 通知控制。默认 cosyvoice-v3-plus / longanyang，独立密钥、业务空间和音色可编辑，语速 0.5–2.0。

## 行为
- 阅读工具增加「朗读正文」，本书总览和已完成回答增加「朗读」。生成中的草稿不朗读。
- 播放面板显示来源、当前文字、上一段/暂停继续/下一段/停止；全局入口可重新打开，跨页面保持唯一会话，锁屏与通知可控制。
- 书籍按原段落及标点拆成最多 300 UTF-16 单元的块，不拆代理对；只按需提取播放文本。原书正文不按 Markdown 清洗。AI 文本用既有 Markdown 解析为可读文字，过滤链接地址，保留引文正文。
- 朗读位置与阅读位置独立；面板可「去当前原文」，不强迫用户跟随翻页。系统 TTS 暂停后从当前短段开头恢复；云端暂停保留段内音频位置。
- 接口、网络和音频错误在面板可见并可重试；切换/停止取消未完成请求，旧回调不能启动播放。音频焦点丢失或拔耳机暂停，不自动恢复。
- 密钥使用现有 Android Keystore 加密；不复用聊天密钥。只在用户播放后向配置的云端发送短段文字。系统引擎是否联网由该引擎决定。无音色克隆、自动播放新回答、音频导出或离线模型下载。
- 网络只接受无凭据 HTTPS 地址；拒绝重定向带走密钥，音频 URL 不携带 API Key；HTTP 阿里云结果 URL 升级为 HTTPS。请求和音频有大小/时间限制，音频缓存位于私有 cache，停止清理。

## 开源参考与接口依据
- https://github.com/jing332/tts-server-android/tree/compose ：系统 TTS 与可配置云端引擎分离的组织方式。
- https://github.com/readest/readest/blob/main/apps/readest-app/src-tauri/plugins/tauri-plugin-native-tts/android/src/main/java/MediaPlaybackService.kt ：媒体服务、会话隔离、音频焦点暂停的架构参考。仅参考行为，不复制 AGPL 源码。
- Legado 当前官方主分支已移除源码，未以残缺源码作为依赖。
- https://help.aliyun.com/zh/model-studio/cosyvoice-tts-http-api ：业务空间 HTTPS 接口、请求 input 字段、返回 output.audio.url。

## 验证与限制
JVM 验证分段、位置、Unicode、AI 文本和官方请求/响应约定；设备验证真实媒体播放、暂停/切换/过期回调、服务生命周期、通知、UI 与配置保存，使用本地协议夹具避免产生真实云端费用。完整现有回归、lint、构建与同签名覆盖安装的数据校验。真实阿里云音质与各 ROM 后台限制若无凭据/真机则明确未测。
