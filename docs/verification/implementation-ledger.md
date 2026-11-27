# Execution ledger — plan: docs/superpowers/plans/2026-10-31-ai-book-reader.md

Pre-flight: Task 1 Store/segment IDs feed Task 2 Reader and Task 3 AI; Task 4 consumes all. Signatures match.
Ruling: 按用户明确要求原地连续实施，跳过技能的再次批准计划；风险为用户未逐项审阅实施细节，可通过计划和 Git 审查。
Ruling: 使用 SQLite 事务 JSON、原生 Views、WebView 排版而非建议的 Room/Compose/Readium；风险是大书快照写入和排版能力需重点验证。
Ruling: 原项目无 Git，当前目录初始化 develop 分支，遵守固定工作目录，不创建外部 worktree。
Initial build: path guard rejected Chinese directory; enabled android.overridePathCheck. Kotlin 2.3 requires compilerOptions; migrated. Wrapper distribution URL test timed out; will use no-validate-url and actual installed Gradle.
TDD limitation: First dependency resolution finished after parser code had been written; initial parser tests did not receive clean preimplementation RED. Record this rather than claim full TDD. New protocol tests authored before implementation.

Task 1: safe EPUB import / parser tests implemented and JVM verified.
Task 2: actual WebView layout + viewport-width regression + rendered-pixel regression + font reflow verified on Android 10.
Task 3: HTTPS/SSE implemented; deterministic protocol fixture verified note/citation/proposal/cancel and analysis-resume; real provider blocked by absent credentials (not claimed tested).
Task 4: import result, three scope records, book/page UI, citation jump and return draft verified. Directory-specific manual/OEM scenarios remain in validation matrix.
Final review: independent read-only subagent completed against 6f4efa3; findings retained in independent-review.md. Important findings fixed, no reviewer Minor left deferred.
Ruling: 依据独立审阅改为正文/分析计划与可变状态分离的私有 AtomicFile JSON，设置保留 SQLite；避免 CursorWindow 限制，代价是需要自行维护格式升级，当前 schema 固定为 v1。
Ruling: Windows Gradle daemon 使用 GBK 解决中文路径参数文件解码；使用已安装 JDK 21.0.11 构建；跨平台构建者可按环境调整编码。
Ruling: 原生 Views/WebView 重排正文，保留常见位图，不复刻出版社复杂样式；代价是复杂排版保真度有限，README 明示。
Ruling: 模拟器缺省 16MB heap 暴露写整书临时副本 OOM；改成流式 JSON，不通过 largeHeap 掩盖问题。
Ruling: 旧 WebView GPU 字体失败使用 API<=29 软件渲染回退；代价是旧设备排版性能需后续实机验证。
Ruling: 没有现有 main/远程或合并目标，保留本地 develop 与 APK，不触发 finishing-a-development-branch 的合并/推送选择菜单；用户已明确交付目标，代价是后续由用户决定远程托管方式。

Task 5: build, lint, signed APK verification and direct APK installation succeeded. 15 JVM tests green; 8 device tests green; separate seed/force-stop/read process verification green. Real cloud validation intentionally remains unclaimed without credentials.
Final: fixed independent review Critical/Important findings with regressions; author checked final source and screenshots. No second independent review claimed.
Final: deferred validation is real-cloud/OEM/complex-publication coverage, explicitly tracked in 2026-10-31-validation.md. Lint has 8 non-error warnings retained, described in report.
