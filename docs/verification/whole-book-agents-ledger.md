# SDD ledger — plan: docs/superpowers/plans/2026-10-31-whole-book-agents.md
Pre-flight: TokenBudget被Provider/WholeBookReader/AiEngine/设置页共享；BigInteger仅在输入/比较，分块处理真实可用字符串规模。
Ruling: 延续用户自主实施授权，无重复确认；技能脚本依赖的subagent-driven-development目录未安装，改用本持久化ledger记录，不假装运行缺失脚本。
Task1 complete — WholeBookReader/TokenBudget与Provider/AiEngine/设置页集成；完整正文及30%边界、超大BigInteger、Unicode、全部子任务覆盖、递归汇总、取消/缓存回归通过。
Task2 complete — 内联引用及旧引用校验，实际触摸跳转设备测试通过；0.3.0安装覆盖可见模拟器，原有数据保留。
Final review: one independent read-only gpt-6-astra review, 3 Important + 1 initially Minor; no Critical.
Final: fixed 重复引文丢ID/未知标记借用链接 — CitationTextTest两回归 RED→GREEN，按每个标记输出区间保留身份；显式无效区间禁止兼容匹配。
Final: fixed 汇总证据未纳入预算 — WholeBookTest.reductionIncludesEvidenceInItsBudget RED→GREEN，完整载荷分批且去除重复引文元数据；主上下文只裁剪可选目录/历史/记忆背景，不截正文/报告。
Final: fixed 大章节绕过分工 — 设备章节提问/补取回归先超预算失败后通过，所有全书检索继续独立子agent处理。
Final: Ruling: 界面重试无法复用成功任务原评Minor，但整书重新调用可能增加费用与时间，按实际影响列Important修复；新增requestContext快照及retryMessageId，设备验证首块仅调用一次、用户问题不重复写入，语义/模型配置改变仍有意失效缓存。
Final: Ruling: 子agent为App内独立上下文、同一供应商模型的顺序子任务，不需要供应商agent专有API；若用户期待并行运行则目前速度有差异，已在设计和说明中明确。
Final: minor (deferred): none.
Final verification: 完整Gradle构建通过；JVM37/37；设备19/19（含实际MotionEvent触摸引文）；lint0 errors/9 warnings；APK v2签名通过，SHA256记录于dist；无真实API调用。
Final: visible emulator5584 versionName0.3.0/versionCode4，保留当前系统文件选择页；独立测试模拟器5586已关闭。
