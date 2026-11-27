# Fixed Book Overview Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [x]`) syntax for tracking.

**Goal:** Replace knowledge management with a generated-once book overview.
**Architecture:** BookOverview owns first-write rules; AiEngine and AnalysisJob reuse full-book generation and the serialized background queue. Native book-space views render one immutable document.
**Tech Stack:** Kotlin, Android Views, JSONObject, JUnit, Android instrumentation.
**Spec:** docs/superpowers/specs/2026-11-01-book-overview-design.md (approved by user: 开始修改).

## Global Constraints

- Work in the fixed existing checkout; preserve all previous uncommitted work and old book fields. No wholesale commit of prior changes.
- Keep cn.aibandu and existing signing. Keep discussions, notes, drafts and reading positions.
- Successful overview cannot be overwritten. Missing configuration and generation failure must permit later completion.

## Review Focus

- Old analysisComplete books still need their first overview.
- Interrupted jobs must not lock a partial answer.
- Duplicate callbacks must not overwrite a successful overview.
- No stale knowledge or curation directions in chat context or visible actions.
- Background completion must become visible without losing reader/chat state.

### Task 1: Fixed overview and generation

**Files:** Create BookOverview.kt and BookOverviewTest.kt; modify AiEngine.kt, AnalysisJob.kt, Rules.kt; add BookOverviewTest device coverage.
**Interfaces:** BookOverview.text(JSONObject): String; needsGeneration(JSONObject): Boolean; save(JSONObject,String): Boolean (called inside Store.update).
- [x] Write tests for first-write lock, empty rejection, existing-book scheduling, full-source generation, retry and cancellation; run RED.
- [x] Implement the rule and reuse analyze to produce overview; queue by missing overview rather than old analysisComplete. Replace chat knowledge with bookOverview and remove curation instructions.
- [x] Run JVM and targeted device tests; expect all pass.

### Task 2: Simple overview UI

**Files:** KnowledgeViews.kt, MainActivity.kt, BookSpaceTest.kt, new device BookOverviewTest.kt.
**Interfaces:** Overview view takes book, cover, onRead, onRetry, render callbacks; navigation selects 总览.
- [x] Write device tests for plain overview, absent management actions, pending/retry, cross-scope history and draft retention; run RED.
- [x] Remove visible curation/legacy/history entry points, render document and pending state, preserve discussions/notes. Remove obsolete UI tests for deleted curation flows; retain legacy storage rule tests.
- [x] Run full device suite and inspect screenshot.

### Task 3: Review and APK

**Files:** app/build.gradle.kts, README.md, AGENTS.md, docs/verification/2026-11-01-book-overview.md, dist.
- [x] Review final changes independently; fix material findings with regression coverage.
- [x] Set 22 / 0.11.0, run testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest; expect BUILD SUCCESSFUL and zero lint errors.
- [x] Snapshot existing book fields, cover-install matching-signature APK, compare protected data; run instrumentation.
- [x] Deliver dist/下文-0.11.0-debug.apk and SHA256; record exact evidence and cloud-quality limitation.

## Execution ledger

Ruling: user explicitly authorized implementation; continue directly in this session without another plan approval. Existing checkout contains all recent deliveries as uncommitted work; do not split or commit those changes.

Task 1: complete — JVM78/78, old completed analysis, first-write lock, cancellation/retry and context coverage verified.
Task 2: complete — device66/66; small-screen 320dp/130% 2/2; screenshots inspected.
Task 3: complete — independent reviewer found commit-time cancellation race; regression RED→GREEN and final suite passed. APK22/0.11.0 signed, hash recorded, original5books/10fields unchanged.
Ruling: no branch integration or blanket commit; fixed user workspace contains prior uncommitted deliveries and is retained as requested.
