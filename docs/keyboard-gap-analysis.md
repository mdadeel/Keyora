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

## Still missing (ranked by how much users notice it)
| Gap | Who has it | Effort | Note |
|---|---|---|---|
| **Offline voice input** | FUTO | L | The mic key hands over to the phone's voice keyboard, so speech is handled by that app |
| **More languages** (Hindi, French, German …) | All | M per language | Layouts are data files now, but QWERTZ and AZERTY still use the English word list, and Bangla script has no word list |
| **Floating mode** | Gboard, Samsung | M | One-handed mode and Adjust already move and resize the keyboard |
| **Emoji kitchen / GIF and sticker search** | Gboard (closed source) | M | Optional; needs a network provider |

## Closed since the first comparison
| Gap | What shipped |
|---|---|
| Swipe / glide typing | `features/GlideDecoder.kt`, for English, Banglish and your own words (not in Avro mode) |
| Voice key | Hands over to the phone's voice keyboard |
| Layouts as data | QWERTZ, AZERTY and Bangla Probhat in `assets/layouts` |
| Next-word prediction that learns | `features/UserModel.kt` |
| One-handed mode | Adjust → 1 hand |
| Text shortcuts | Settings → Typing → Text shortcuts |
| Custom themes | Theme builder and your own photo as the background |
| Key-press sound | Four sounds of Keyora's own with a volume, or the phone's |
| Split keyboard | In landscape and on tablets |
| Backup and restore | Settings → Typing → Backup |
| Number pad | Shown in number and phone fields |
