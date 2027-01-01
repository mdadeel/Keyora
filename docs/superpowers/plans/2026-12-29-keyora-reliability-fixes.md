# Keyora Reliability & Performance Fixes — Implementation Plan

Date: 2026-12-29
Status: Completed

## Goal
Fix the verified reliability bugs and apply safe, high-value performance improvements from the codebase review without changing user-facing behavior unnecessarily. Build and unit tests must pass; the user's uncommitted `switch_kb` work must be preserved.

## Constraints
- Kotlin, single `:app` module, minSdk 26 / targetSdk 35 / compileSdk 37.
- No new Gradle dependencies (offline-friendly; unit tests are plain JVM JUnit).
- Keep uncommitted dictionary/`switch_kb` edits intact.
- Verify with `gradlew.bat :app:compileDebugKotlin :app:testDebugUnitTest --console=plain`.

## Task 1 — Preserve autocorrect undo & glide alternatives after selection updates
File: `app/src/main/java/com/keyora/ime/KeyoraImeService.kt`
- In `onUpdateSelection`'s non-Avro branch, only clear `lastFix`/`glided` when the selection is no longer collapsed at the text we just inserted.
- Keep `lastFix` while `before(300)` ends with `fix.inserted + fix.separator`; keep `glided` while it ends with `word + " "`.
- Still clear both on non-collapsed selections or cursor moves elsewhere.
- Add source/regression assertions in `BengaliTypingRegressionTest.kt` for the guarded clearing.

## Task 2 — Clean update-download cancellation
Files: `updates/UpdateInstaller.kt`, `settings/KeyoraSettingsActivity.kt`
- `UpdateInstaller.download`: rethrow `CancellationException` instead of wrapping it in `Result.failure` via `runCatching`.
- `downloadUpdate`: wrap download in `try/finally` so the non-cancelable progress dialog always dismisses; swallow cancellation silently; clear `updateProgress`/`updateDownload` references.
- Ensure cancellation via the Cancel button never shows the "Couldn't download" dialog.

## Task 3 — Harden clipboard flow
Files: `data/ClipboardVaultDb.kt`, `data/ClipImages.kt`, `KeyoraImeService.kt`
- `ClipboardVaultDb.upsert`: make update/insert race-safe (`insertWithOnConflict(...CONFLICT_IGNORE)` then update) so `UNIQUE(text)` races cannot throw.
- `ClipboardVaultDb.detectType` / `isOtpCode`: hoist regexes to constants.
- `ClipImages`: add `cachedThumbnail(name)` (no decode) and prune converted PNGs in `delete` / `deleteAll`.
- `KeyoraImeService.onClipCopied`: wrap IO save in try/catch (rethrow cancellation) so a DB error never crashes the IME via an uncaught coroutine exception.
- `KeyoraImeService.refresh`: only use cached clipboard thumbnails on the main thread.
- `KeyoraImeService.pasteImage`: abort if focus/input connection changed during IO conversion; re-read `currentInputEditorInfo`.
- `KeyoraImeService.onCommitText` rawToken separator: commit with `raw = true, learn = false`.
- `KeyoraImeService.learn`: gate persistence on `mayLearn()` (incl. `smartField`).

## Task 4 — Voice lifecycle safety
File: `KeyoraImeService.kt`, `voice/VoiceInput.kt`
- `onVoiceCancel`: clear composing voice text with `setComposingText("", 1)` + `finishComposingText()` in a batch edit instead of `commitText("", 1)`.
- `onVoiceStop`: if not listening or already `FINISHING`, call `endVoice()`.
- `endVoice`: always clear `voiceState` and cancel state even if `voice.listening` is already false; cancel any stop-timeout job.
- `stopVoice`: add a ~2.5 s fallback timeout that calls `endVoice()` if the speech service never responds.
- `VoiceInput.formatTranscript`: hoist cleanup regexes to constants.

## Task 5 — Validated, ordered backup restore
File: `data/Backup.kt`
- Whitelist known `keyora_prefs` keys (including legacy `avro`/`probhat`/`bangla_split`/`haptic_ms` and `layout_*`) with expected JSON value type.
- Validate every setting, require `words` to be a string, and validate every clip entry as an object with a string `text` before modifying anything.
- Apply in safe order: clips → settings → words; keep local `last_clip_copy_at`.
- Throw `IllegalArgumentException` for invalid/missing required data, changing nothing.
- Skip unknown pref keys from newer versions instead of clearing/injecting arbitrary keys.

## Task 6 — Settings reliability & off-main work
File: `settings/KeyoraSettingsActivity.kt`
- Persist/restore `currentRoute` and `backStack` in `onSaveInstanceState`/`onCreate`.
- Run backup save, word export/import, backup restore, and photo decode/compress on `Dispatchers.IO`; update UI on Main.
- Debounce/offload vault list/count queries in `buildVaultRoute`; run pin/delete/clear/prune DB writes off Main.
- Cache the sorted learned-word list in `buildWordsRoute` instead of re-sorting on each search keystroke.
- Complete "Reset settings": also reset `oneHand`, `banglaLayout`, `skinTone`, `bgPhoto`, `skipOtp`, `incognito`; use `prefs.banglish` for `applyPacks`; re-render after reset.
- Reset `smartbar_pinned` in `KeyoraPrefs.resetLayoutDefaults`.
- `removeLanguage`: if removing the active language, persist the fallback choice.
- `pickLayout`: redraw the Languages route after choosing.

## Task 7 — Hot-path performance
Files: `features/InlineCalc.kt`, `features/WordSuggestions.kt`, `features/Dictionary.kt`, `features/UserModel.kt`, `voice/ReadAloud.kt`, `updates/UpdateChecker.kt`, `KeyoraImeService.kt`
- `InlineCalc`: hoist trigger regex; early-out unless text ends with `=`.
- `WordSuggestions.avro`: accept optional precomputed `best`; `refresh` passes `avroShown` to avoid recomputing `avroBest()`.
- `Dictionary.distance`: reuse 3 DP row buffers instead of allocating per row.
- `UserModel.next`: inline `isKnown` check to avoid reentrant synchronized calls per key.
- `ReadAloud`, `UpdateChecker`: hoist regex constants.
- `KeyoraImeService.onDestroy`: move final `model.save()` off the main thread.
- `KeyoraImeService.pasteLatest` and `updateSearch`: run vault queries off main; ignore stale search results.

## Verification
1. `gradlew.bat :app:compileDebugKotlin :app:testDebugUnitTest --console=plain` — all existing + new tests pass.
2. Re-run forced (`--rerun-tasks`) at the end.
3. Review `git diff --stat` and confirm only intended files changed; uncommitted `switch_kb` work preserved.

## Result
- Verified with `cmd /c "gradlew.bat :app:compileDebugKotlin :app:testDebugUnitTest --rerun-tasks --console=plain"` — BUILD SUCCESSFUL.
- Only the pre-existing deprecated `EncryptedSharedPreferences` / `MasterKey` warnings remain in `ByokAiClient.kt`.
- Added regression tests for download cancellation propagation, backup setting whitelist, own-commit retention, and precomputed Avro best.
- Existing uncommitted dictionary/`switch_kb` changes were preserved.
