# Keyora Upgrade Implementation Plan

> Executed natively in one session. Not a git repository, so no commit steps; the original is in `../android-backup-2026-12-24`.

**Goal:** Make Keyora type reliably, handle images, and look like its own product.
**Architecture:** Keep the Canvas keyboard + View drawers. Pure logic goes in `features/` with JVM tests; Android wiring stays in the service and views.
**Tech Stack:** Kotlin, Android Views/Canvas, SQLite, JUnit 4.
**Spec:** `docs/superpowers/specs/2026-12-24-keyora-upgrade-design.md`

## Global Constraints
- minSdk 26; no new runtime dependency; no data loss on upgrade (DB v1 -> v2 by ALTER TABLE).
- No suggestions, correction or learning in password, email, URL or no-suggestions fields.

## Review Focus
- Names/slang the dictionary lacks: never corrected again after one undo (test: Dictionary learned words).
- Emoji before the cursor: backspace removes the whole emoji (test: lastGraphemeLength).
- Old database with pins: rows survive migration (check: upgrade install over the old build).
- Image too large, unreadable or of an unaccepted type: strip notice, no crash (check on emulator).
- Two overlapping fingers: both letters, in press order (check on emulator).

### Task 1: Assets and pure logic
Files: `tools/build_assets.py`, `app/src/main/assets/{words.txt,emoji.txt,figtree.ttf,licenses.txt}`, `features/{Dictionary,TextRules,WordSuggestions}.kt`, `app/src/test/.../FeaturesTest.kt`
- [ ] Tests: `correct("teh")=="the"`, `correct("dont")=="don't"`, `correct("im")=="I'm"`, known and learned words -> null, offensive never offered, grapheme lengths, double-space rule
- [ ] `Dictionary.correct(word): String?`, `Dictionary.complete(prefix, max): List<String>`, `TextRules.lastGraphemeLength(text): Int`, `TextRules.isDoubleSpace(before): Boolean`
### Task 2: Keyboard view and service
Files: `ui/KeyoraKeyboardView.kt`, `KeyoraImeService.kt`
- [ ] Per-pointer tracking, nearest-key hits, hold menu, return-key label, live strip states, TalkBack nodes
- [ ] Autocorrect on space/punctuation, one-backspace undo, auto-capitals, editor action
### Task 3: Clipboard images
Files: `data/ClipboardVaultDb.kt`, `data/ClipImages.kt`, `ui/VaultPanel.kt`, manifest, `res/xml/clip_paths.xml`
- [ ] v2 schema (`file`, `mime`), import from content URI, commitContent with fallback, thumbnails, filters, search
### Task 4: Emoji
Files: `features/EmojiData.kt`, `ui/EmojiPanel.kt`
- [ ] Full set, recents, skin tone, strip search
### Task 5: Look and settings
Files: `theme/KeyoraTheme.kt`, `ui/KeyoraDrawerOverlay.kt`, `settings/KeyoraSettingsActivity.kt`
- [ ] Day/Night + auto, Figtree, motion, setup flow, new toggles, real keyboard as preview
### Task 6: Verify on emulator
- [ ] Unit tests, debug + release builds, upgrade install over old build, typing, images, emoji, dark mode
