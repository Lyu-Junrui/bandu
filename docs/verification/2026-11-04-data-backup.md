# 数据备份验证记录（0.16.0）

交付：`dist/伴读-0.16.0-debug.apk`，SHA256 见 `dist/SHA256-0.16.0.txt`。版本 0.16.0 / versionCode 31，包名 `cn.aibandu`，与 0.15.0 使用同一 debug 签名证书（`apksigner --print-certs`：SHA-256 `ca964a98…5ae`），可覆盖安装。设计见 `docs/superpowers/specs/2026-11-04-data-backup-design.md`，计划见 `docs/superpowers/plans/2026-11-04-data-backup.md`。

## 功能

「接口与交流偏好」页底部新增「数据备份」：导出数据、从备份恢复。导出为一个 ZIP，含全部书籍的 `original.epub`、`content/`、`state.json`、`parsed.json` 等文件，以及 `records` 表全部设置记录；`manifest.json` 记录格式版本、生成时间、来源版本、书名清单与逐文件 SHA-256，另有 `README.txt` 说明。恢复先预览备份时间、版本、书名与同名覆盖数量，确认后按书籍 id 合并：备份中的书覆盖同名书，本机独有的书保留，接口偏好以备份为准但保留本机 Keystore 密钥。API Key 与 TTS Key 不导出、不导入。

## 验证结果

- JVM 单元测试 **125 项全部通过**（其中新增 `DataBackupTest` 18 项）。先写测试确认接口缺失（RED：`Unresolved reference 'DataBackup'`），实现后转 GREEN。覆盖：导出/恢复往返、逐文件摘要、清单与条目一致性、任意层级密钥剥离且不改动调用方对象、`config` 合并策略、缺清单/未知格式/额外或缺失条目/摘要不符/截断包拒绝、`../` 与绝对路径与非法书籍 id 拒绝、体积与条目上限、目录合并与失败回滚、全新安装无 books 目录、端到端合并往返（恢复已删除的书并保留本机独有书）。
- `lintDebug`：0 error / 21 warning（均为既有提示及依赖版本提示，新代码无新增 lint error）。
- 主源码、JVM 测试源码、`androidTest` 测试源码均编译通过；`assembleDebug` 成功。
- 新增 `DataBackupDeviceTest` 5 项（真实文件系统往返、本机独有书保留、包内无密钥、损坏包拒绝且不改动数据、设置页入口），**编译通过但本轮未执行**：本机测试 AVD 在本轮环境反复启动失败（PowerShell 传中文路径造成 `VerifiedBootParams.textproto` 路径编码错乱；改 Bash/UTF-8 后 emulator 以 SIGSEGV 退出，WHPX 与纯软件模式均无法完成开机）。因此本轮**没有**完整设备回归、窄屏专项、实机文件选择器（SAF）往返和覆盖安装后原书 SHA256 实测。
- 未调用任何真实云端 AI / TTS 接口，本功能本身不联网。

## 自查发现并修复

1. 导出与解压原计划全程持有 `Store` 实例锁，大书库会长时间阻塞界面线程的 `store.update`（阅读位置、设置、笔记），有 ANR 风险。改为锁内只取 records 快照，锁外把 books 复制到临时快照目录后打包；恢复的解压与校验也在锁外，锁内只做目录切换、SQLite 事务与 `parsedCache` 失效。设计文档已同步。
2. `state.json` 处于 AtomicFile 回滚状态时标题读不到，会让备份清单少列一本书。改为回退读 `state.json.bak`。
3. 目录切换与回滚由 `Store` 内联实现、JVM 无法覆盖，抽成 `DataBackup.prepareBookSwap / swapIn / finishBookSwap / rollbackBookSwap`，补 4 项 JVM 测试；回滚失败用 `addSuppressed` 附加，不掩盖原始异常。

## 未测与限制

- 未在真实设备或其他 ROM 上实测系统文件选择器、超 1.5GB 书库、导出中删除书籍、恢复中被杀进程或断电、外部工具重打包的 ZIP。
- 备份是**合并**而非清空覆盖；同名书以备份为准，本机独有数据保留。想完全回到备份状态需先自行删除现有书籍。
- 格式 `format = 1` 只在本版定义；未来格式变化需按版本分支，不能把本包当作可向后兼容的长期交换格式。
- 备份文件含书籍原文与私人笔记，无加密、无签名防篡改，逐文件摘要用于发现截断、损坏或单文件替换，不防同时改清单与内容的主动篡改；请自行保管。
- 导出需要额外一份书籍体积的临时空间；SAF 取消或写入失败时可能留下未完成的 ZIP 文件，可重新导出。
