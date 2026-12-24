# Keyora upgrade: design (approved in chat 2026-12-24)

**Why:** the app feels cheap. Causes found: dropped letters, tiny dictionary, 64 emoji, broken image copy, an iPhone-clone look.

## Goals
- **Live strip** above the keys shows what matters now: just-copied photo/text, a sum's answer, suggestions, or search results.
- **Visual clipboard**: image thumbnails beside text and links; tap to paste, hold to pin, search, filter. Images stay on the phone. Copied passwords skipped. Pins survive re-copying.
- **Reliable typing**: every finger counts, taps land on the nearest key; auto-capitals; large offline dictionary; autocorrect undone by one backspace; hold for accents and numbers.
- **Own look**: Keyora Day/Night following the phone's setting, custom typeface, softer keys, smooth motion. The 14 existing themes stay.
- **Smart return key**: Send, Search, Next, Done...
- **Full emoji** with search, recents, skin tones.
- **Matching settings** with a short first-time setup.

## Non-goals
Swipe typing (the fake trail is removed), Bangla or other layouts, reading the photo library, cloud sync.

## Constraints
- Images insert only where the app accepts them; elsewhere say so and leave the image on the system clipboard.
- Existing saved clips, pins, settings and API key must survive the update.
- minSdk 26. No new runtime dependency. Everything except Quiet AI is offline.

## Approaches considered
1. **Upgrade the existing Canvas keyboard in place** (picked): keeps speed, settings and saved data.
2. Rebuild in Compose: larger app, slower first open, throws away working code.
3. Fork an open-source keyboard: strongest typing engine, but licence obligations and no identity of its own.

## Builder's calls
- Palette: mineral greens with a marigold action key. Typeface: Figtree (OFL).
- Dictionary: AOSP en_US word list. Emoji: Unicode 16 emoji-test. Both compiled to small assets by `tools/build_assets.py`.
- Z/X/C/V/A keep their hold shortcuts as the first option of the hold menu.
