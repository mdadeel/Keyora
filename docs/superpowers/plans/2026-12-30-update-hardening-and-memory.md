# Update verification and memory hardening (2026-12-30)

## Goal
Make the in-app update path verify what it installs, bring in the pending CI/keystore fixes from
`origin/chore/engineering-modernization`, and reduce memory pressure/allocation spikes.

## Changes
- `updates/UpdateInstaller.kt`
  - Downloaded APK must have a newer `versionCode` than the installed app and signer certificate
    digests matching the installed app (API 28+ `signingInfo`, API 26/27 `signatures`).
  - Verification failures throw `UpdateVerificationException` instead of launching the installer.
  - Pure helpers (`updateProblem`, `sha256Hex`) covered by unit tests.
- `settings/KeyoraSettingsActivity.kt`: verification failures show a separate "Couldn't verify the
  update" dialog pointing at the release page.
- `updates/UpdateWorker.kt`: notification failures no longer crash/retry the worker or mark the
  version as notified.
- `ui/EmojiGrid.kt`: category icon drawing reuses one `RectF`/`Path` and a constant float array;
  removes all per-frame allocations (10 lint `DrawAllocation` warnings).
- `ui/KeyoraKeyboardView.kt`: background photo decode uses `inSampleSize` sized to the keyboard;
  `releaseMemory()` drops photo/shaders/cached thumbnail shader and `restoreAfterMemoryTrim()`
  reloads when the keyboard returns.
- `KeyoraImeService.kt`: `onTrimMemory` releases keyboard bitmaps, clipboard thumbnail cache and
  stale search results when UI is hidden.
- `data/ClipImages.kt`: `trimMemory()` evicts the thumbnail LRU; `asPng()` recycles its temporary
  bitmap.
- CI/keystore fixes from `origin/chore/engineering-modernization` applied without commits:
  - `app/build.gradle.kts`: `keyPassword` falls back to `storePassword`.
  - `.github/workflows/ci.yml`: wrapper validation, JetBrains JDK 25, R8 release build job.
  - `CONTRIBUTING.md`: updated JDK note.

## Verification
- `gradlew.bat :app:compileDebugKotlin :app:testDebugUnitTest --console=plain` - BUILD SUCCESSFUL,
  10 suites / 125 tests / 0 failures.
- `gradlew.bat :app:lintDebug --console=plain` - BUILD SUCCESSFUL, 238 warnings/errors-free,
  `DrawAllocation` warnings now 0 (previously 10).
- `gradlew.bat :app:assembleRelease --console=plain` - BUILD SUCCESSFUL (R8 + signing with local
  keystore).
- Note: running `:app:lintDebug :app:assembleRelease` in the same Gradle invocation hit an Android
  Lint/IntelliJ `AsyncExecutionService` internal crash on Windows; both tasks pass when run
  separately.

## Follow-up fixes
- Accented Latin hold hints/menu entries (like ç/ć/č) are filtered out in `holdOptions`
  (`Letters.isAccentedLatin`), while shortcut text options (undo, cut, copy, paste, select all),
  digits, symbols and Bangla hold letters stay. Key hints and Settings/README copy updated.
- Orphan clip images left by a crash between copy and DB save are deleted on IME startup;
  image import and cleanup share a lock (`ClipboardVaultDb.saveImageFrom/deleteOrphanImages`,
  `ClipImages.deleteOrphans`).
- `targetSdk` bumped 35 -> 37; removed redundant activity label and silenced the API 33
  `enableOnBackInvokedCallback` lint warning with `tools:targetApi="33"`.
- Added tests for accented-hint filtering and orphan detection; 10 suites / 126 tests pass.
- Lint now 235 issues (OldTargetApi, RedundantLabel, UnusedAttribute cleared; `DrawAllocation` 0).
  `mipmap-anydpi-v26` kept because moving adaptive icons to `mipmap-anydpi` made aapt fail to find
  the launcher resources despite the `ObsoleteSdkInt` suggestion.

## Still worth considering (not changed)
- Clipboard vault is intentionally permanent/unbounded (user-facing design).
- Remaining lint noise is mostly `UseKtx` / `SetTextI18n`.
