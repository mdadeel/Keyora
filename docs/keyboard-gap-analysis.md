# Keyora vs open-source Android keyboards (Dec 2026)

## Who we compared against
| Keyboard | Licence | What it is known for |
|---|---|---|
| **HeliBoard** | GPL-3 (OpenBoard/AOSP fork) | Fully offline, no network permission, many languages, custom layouts, glide typing via an optional library |
| **FlorisBoard** | Apache-2 (Kotlin) | Deep theming (its own theme engine), clipboard history, extensions, smartbar |
| **FUTO Keyboard** | Source-available (not OSI) | Offline voice input (Whisper), swipe typing, a transformer model that learns next words |
| **AnySoftKeyboard** | Apache-2 | Language packs, theme packs, gesture typing, an incognito mode |
| **Unexpected Keyboard / Thumb-Key** | GPL | Swipe-to-corner keys for coders; thumb-optimised layouts |
| **LeanType** | GPL (HeliBoard fork) | AI provider of your choice built on HeliBoard |

## Where Keyora already leads
- A **visual clipboard** with photos, pins, search and skipping OTP codes. Only FlorisBoard comes close, and it shows text only.
- **Live strip**: inline calculator answers, the fresh clip and suggestions share one smart slot.
- **Ctrl layer** for cut, copy, paste, undo and select all, plus an edit pad.
- **BYOK AI rewrite** that sends text straight to your own provider. Most others have none, and LeanType's is new.

## What is missing (ranked by how much users notice it)
| # | Gap | Who has it | Effort | Note |
|---|---|---|---|---|
| 1 | **Swipe / glide typing** | HeliBoard, FUTO, ASK | L | Needs a path decoder over the existing word list; the biggest switching blocker |
| 2 | **Voice input** | FUTO (offline), others via the system | M | Quick version: a mic key that hands off to `RecognizerIntent` / the system voice IME |
| 3 | **More languages and layouts** (AZERTY, QWERTZ, Bangla, Hindi …) | All | M per language | `LETTERS` is hard-coded; move layouts to data first |
| 4 | **Next-word prediction that learns** | FUTO, HeliBoard (user history) | M | Today's suggestions are a static frequency list plus learned exceptions |
| 5 | **One-handed and floating modes** | HeliBoard, FlorisBoard | S–M | Adjust already moves and resizes the keyboard; add side docking |
| 6 | **Personal dictionary and text expansion** (`;addr` → address) | HeliBoard, Gboard-likes | S | Reuses the learned-words store |
| 7 | **Custom themes**: your own photo background or accent colour | FlorisBoard, ASK | M | The theme model now has gradient and rim fields to build on |
| 8 | **Key-press sound** | All | S | `AudioManager.playSoundEffect(FX_KEYPRESS_*)`; respect the system setting |
| 9 | **Split keyboard for tablets and foldables** | HeliBoard | M | |
| 10 | **Emoji kitchen / GIF and sticker search** | Gboard (closed source) | M | Optional; needs a network provider |
| 11 | **Backup and restore of settings and the clipboard** | HeliBoard, FlorisBoard | S | |
| 12 | **Number-pad layout for phone and number fields** | All | S | Keyora shows the symbol page for numeric fields |

## Recommended next three
1. Voice key (system hand-off): small, and closes a visible gap at once.
2. Layouts as data, plus QWERTZ and AZERTY: unlocks every later language.
3. Glide typing: the largest single feature, worth its own design pass.
