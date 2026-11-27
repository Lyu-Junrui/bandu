# Immersive Reader Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [x]`) syntax for tracking.

**Goal:** Deliver an immersive Android EPUB reading experience and verified 0.7.0 APK.
**Architecture:** Retain existing WebView pagination, introduce normalized ReadingPreferences and a ReaderChrome overlay. Settings apply through a JS bridge while preserving stable text anchors.
**Tech Stack:** Kotlin, Android native Views, WebView JavaScript/CSS, offline Noto Serif SC.
**Spec:** docs/superpowers/specs/2026-11-01-immersive-reader-design.md

## Global Constraints

- Work in C:\Users\xingchen\Desktop\AI伴读; retain minSdk 26 and targetSdk 36.
- Keep existing book data, AI protocol, citation navigation and original-text scopes.
- Default serif/20px/1.8 line height/24px side margin/0.65em paragraph spacing.
- Settings: 14–34px; paper/white/green/night; serif/sans; app-window brightness only.
- User delegated subsequent decisions; execute inline without approval pauses.

## Review Focus

- Rapid font/size changes and viewport resizes must retain the same original text.
- Long press and source hyperlinks must not trigger page turns or menu toggles.
- Hidden overlays and transient system bars must not change the visible text range.
- Leaving the reader for chat/settings must restore system bars and brightness.
- Fonts must load offline; dark mode must cover reader metadata and controls too.

### Task 1: Persistent typography and reader rendering

**Files:** ReadingPreferences.kt (new), ReaderView.kt, reader.js, assets/fonts (new), ReadingPreferencesTest.kt (new), ReaderTest.kt.
**Interfaces:** ReadingPreferences.from(JSONObject), toJson(), CSS-safe normalized values; ReaderView.applyPreferences(ReadingPreferences), onToggleControls callback and progress navigation.

- [x] Add preference tests for legacy fontSize, malformed config and round-trip; run `./gradlew.bat testDebugUnitTest` and observe missing preferences fail.
- [x] Implement normalized preferences, bundle official font plus license, serve only exact font asset from epub.local, implement CSS and anchor-preserving async typography changes.
- [x] Run JVM tests and build Android test APK; expected no failed tests/compile errors.
- [x] Commit task after verification.

### Task 2: Fullscreen overlay and bottom reading settings

**Files:** ReaderChrome.kt (new), ReadingSettingsDialog.kt (new), MainActivity.kt, ReaderTest.kt.
**Interfaces:** ReaderChrome.showControls(Boolean), menuVisible, update(JSONObject); settings callbacks save preferences and apply them; MainActivity restores reader-only window state on leaving.

- [x] Add instrumentation tests for default fullscreen, overlay stable pagination and settings anchor preservation/offline font/theme; run before implementation and verify expected visible-toolbar failure.
- [x] Implement fullscreen and safe cutouts, fixed metadata strips, tap controls/turning, overlay chapter progress and bottom settings; retain old callable settings and font interfaces.
- [x] Run targeted device tests then full JVM and device suites. Expected text anchor retained, offline font loaded, bars restored, all existing tests passing.
- [x] Commit task after verification.

### Task 3: Review, visual verification and APK delivery

**Files:** build.gradle.kts, README.md, AGENTS.md, docs/verification/2026-11-01-immersive-reader.md, dist/ai-bandu-0.7.0.apk.
**Interfaces:** release 0.7.0 / versionCode 13, same application ID and debug signing key.

- [x] Fresh code-reviewer checks implementation against design and the five Review Focus items; resolve important findings with failing regression tests first.
- [x] Inspect screenshots for reading/menu/settings/night, manually test real taps and swipes in emulator, rerun affected tests.
- [x] Run `./gradlew.bat testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest`, full device instrumentation and apksigner verification; record exact results and limitations.
- [x] Save verified APK, hash, screenshots, usage notes and update project status; commit deliverable.

