# Data Backup Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 在「接口与交流偏好」页导出一个包含全部书籍、讨论、笔记与偏好的 ZIP，并能从该 ZIP 合并恢复。
**Architecture:** `DataBackup.kt` 为不依赖 Android 的纯 Kotlin 打包/校验/合并层；`Store` 负责锁内快照、记录读写与缓存失效；`MainActivity` 只接 SAF 文件选择与底部面板。
**Tech Stack:** Kotlin, java.util.zip, java.security.MessageDigest, org.json, Android Storage Access Framework。
**Spec:** docs/superpowers/specs/2026-11-04-data-backup-design.md

## Global Constraints
- minSdk 26 / targetSdk 36；沿用包名 `cn.aibandu` 与原签名，不改动既有未提交修改。
- 版本 0.16.0 / versionCode 31；复用 AppSheet、UiKit、AiTasks 与现有设置页样式。
- 不导出 Keystore 密钥、不上传网络、不改动 EPUB 索引或 AI 请求；恢复为合并。
- 格式 `format = 1`；ZIP 条目白名单、大小与总数上限、逐文件 SHA-256 在落盘前校验。

## Review Focus
- 导出期间正在写 `state.json` 时不得产出半个文件；恢复失败不得留下半套书架。
- 备份包里任何层级的密钥字段都要剥离；恢复不得写入备份携带的密钥密文。
- `../`、绝对路径、非法 book id、超大条目、缺 manifest、校验和错误都必须整包拒绝。
- 恢复后 `parsedCache`、阅读器、正在进行的 AI 任务不能继续引用旧书。
- SAF 取消、无文件提供者、导出/恢复过程中的异常都要给用户明确结果，不吞错。

### Task 1: 纯 Kotlin 备份格式与校验
**Files:** `app/src/main/java/cn/aibandu/DataBackup.kt`; `app/src/test/java/cn/aibandu/DataBackupTest.kt`。
**Interfaces:** `DataBackup.export(booksDir, records, output, appVersion, now)`；`DataBackup.inspect(input)`；`DataBackup.restore(input, targetDir)`；`DataBackup.mergeConfig(backup, local)`。
- [ ] 先写往返、剥离密钥、路径/体积/校验和、版本与合并策略测试并执行 RED。
- [ ] 实现 manifest、逐文件 SHA-256、白名单解压、README、事务式目录切换与回滚，执行 JVM 全套 GREEN。

### Task 2: Store 一致性与设置页入口
**Files:** `Store.kt`, `MainActivity.kt`, `app/build.gradle.kts`。
**Interfaces:** `Store.exportTo(...)`, `Store.restoreFrom(...)`, `Store.exportRecords()`, `Store.clearParsedCache()`；`MainActivity` 的 SAF requestCode 11/12。
- [ ] `Store` 在实例锁内导出/恢复，记录写入用 SQLite 事务，恢复后清缓存。
- [ ] 设置页底部新增「数据备份」区：导出数据、从备份恢复、说明文案；恢复预览面板列出书籍与覆盖数量。
- [ ] 后台线程执行，UI 线程给结果；取消/失败/密钥提示齐全。

### Task 3: 设备验证与交付
**Files:** `app/src/androidTest/java/cn/aibandu/DataBackupDeviceTest.kt`, `README.md`, `AGENTS.md`, `docs/verification/2026-11-04-data-backup.md`, `dist/`。
- [ ] 设备验证真实导出→删除→恢复后书籍/进度/讨论/笔记/偏好一致，密钥保留，UI 入口可点击。
- [ ] JVM 全套、设备全套（若模拟器可用）、lint 0 error；同签名覆盖安装保留原有数据。
- [ ] 交付 `dist/伴读-0.16.0-debug.apk` 与校验文件；验证记录写明未测范围。

## 执行记录
- 用户于 2026-11-04 确认「完整备份包 / 同时做导入恢复 / 仅设置页一个入口」，据此定案。
- Task 1 complete：先写 14 项 JVM 测试确认接口缺失（RED），实现 `DataBackup.kt` 后 GREEN；自查时再抽出目录切换/回滚逻辑并补 4 项，共 18 项，JVM 全套 125 项通过。
- Task 2 complete：`Store.exportBackup / restoreBackup / applyRestored / exportRecords`，设置页「数据备份」区、SAF requestCode 11/12、预览确认面板、后台执行与结果提示，版本 0.16.0 / 31。自查发现长时间持锁会阻塞界面写操作，改为锁内只取记录快照与做目录切换。
- Task 3 部分完成：`DataBackupDeviceTest` 5 项已写且 `compileDebugAndroidTestKotlin` 通过，但本机 AVD 反复启动失败（中文路径编码错乱、emulator SIGSEGV），**设备回归、窄屏专项、实机 SAF 与覆盖安装原书 SHA256 实测均未执行**。JVM、lint（0 error / 21 warning）、assembleDebug、同签名证书比对、APK 与校验文件交付已完成。详见 docs/verification/2026-11-04-data-backup.md。
