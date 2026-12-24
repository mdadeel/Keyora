# Keyora: problems found, what was fixed, and what makes it unique (Dec 2026)

## Problems found in the code
| # | Problem | Why it hurt | Status |
|---|---|---|---|
| 1 | Autocorrect knew only English (a 1.4 MB English list) | Banglish got "fixed" into English, and words like `ami`, `ache`, `keno`, `bolo` collide with rare English entries | **Fixed**: a Banglish sentence is never autocorrected; pack and own words are protected |
| 2 | No learning from typing; a word was learned only by undoing a fix | Your most used words never ranked first | **Fixed**: every finished word is counted (`features/UserModel.kt`) |
| 3 | Next-word prediction was about 30 hard-coded English pairs | Useless outside English | **Fixed**: learns your own word pairs and ships Banglish pairs (`kemon → acho`, `ki → koro`) |
| 4 | Learned words were an unordered set; at most 1 appeared in suggestions | No ranking by how often you use a word | **Fixed**: ranked by use; your own words count 40× a pack word |
| 5 | Number and phone fields opened the symbol page | Small, cramped digits | **Fixed**: a phone-style 3×4 number pad with big keys |
| 6 | No voice input | A must-have in every keyboard | **Fixed**: a mic tool hands over to the phone's voice keyboard |
| 7 | No key sound | A must-have | **Fixed**: optional, follows the system touch-sound volume |
| 8 | No text shortcuts | A must-have | **Fixed**: settings → Typing → Text shortcuts |
| 9 | No way to see or delete what was learned | A privacy gap | **Fixed**: Your words → see and remove, or forget everything |
| 10 | Only English QWERTY; no swipe typing | Still the largest gaps vs HeliBoard and FUTO | Open, see below |
| 11 | Bangla script (অ আ) input | Many users mix Banglish and Bangla | Open |

## Learning: how it behaves
- It learns only in normal text fields. It never learns in passwords, email or URL fields, apps that ask for no personalised learning, or while the clipboard is paused.
- Data stays on the phone in `files/user_words.tsv`. It is written atomically when you leave a text field, and capped at 20,000 words with the rarest pruned first.
- Undoing an autocorrect (delete right after it) teaches Keyora the word you meant. It is then never corrected again.
- A slip on one of your own words (`shuov` → `shuvo`) is fixed, but never by turning a real English word into one of yours.

## What makes Keyora unique (positioning)
No other keyboard combines these:
1. **Speaks Banglish natively.** Gboard, HeliBoard and FUTO treat Banglish as misspelled English. Keyora understands a Banglish sentence, stops "fixing" it, and learns your own spellings (`valo` or `bhalo`, it follows you).
2. **The live strip.** One smart slot shows the right thing at the right moment: the photo you just copied, a calculator answer (`24*15=`), a correction, your next word, or your text shortcut.
3. **A visual clipboard with photos**, pins, search and skipped OTP codes, all on the device.
4. **Private by design.** No Keyora servers. Learning is local and can be seen and deleted. AI uses your own key, sent straight to your provider.
5. **A premium, physical feel.** Spring-loaded keys, popups that grow from their key, gradient and glass themes.

Tagline idea: *"The private keyboard that speaks Banglish."*

## Next, in order
1. **Bangla script layout** plus Banglish → Bangla transliteration on the strip (type `ami`, tap `আমি`). This deepens the unique angle more than anything else.
2. **Glide (swipe) typing** over the merged English + Banglish + your-words list.
3. **Layouts as data** (QWERTZ, AZERTY, Bangla Probhat), so adding a language means adding a file.
4. **Backup and restore** of your words, shortcuts and settings to a file.
5. **One-handed mode**: done (Adjust → 1 hand).
