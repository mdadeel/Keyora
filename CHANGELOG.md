# Changelog

## 1.20.1

**Better autocorrect outside English, and updates that install themselves.**

- Autocorrect fixes far more slips in Spanish, Portuguese, Russian, French, German and the other languages in Latin or Cyrillic letters: a neighbouring key, a missing, doubled or swapped letter, also in short words and in the first word of a sentence. It changes fewer words that were right, and only offers a word when another is about as likely.
- **Update automatically**, a new switch in **Settings → About** (Android 12 and newer): Keyora installs new versions by itself on Wi-Fi while your phone lies unused. Off until you turn it on.

## 1.20.0

**Suggestions and offline voice for every language, and a friendlier Settings.**

**Suggestions**
- Every language suggests the next word now, not only English and Bangla, and the word before helps to finish the one you are typing. Bangla, Banglish and English got better at both.
- Word lists you already have are replaced by the better ones on Wi-Fi.

**Offline voice typing**
- No longer a test. The first time you tap Voice in a language, Keyora offers its model (about 40 MB, one tap). Until you take it, your phone's speech service listens as before.
- More than 70 languages, all listed in **Voice typing**, yours first. You can speak one without having a keyboard for it.
- Portuguese finds its model, Urdu stays Urdu, Hindi and Marathi are written in their own letters, and Serbian in Latin ones. A keyboard without a model uses the phone's speech service.
- A newer speech engine from Telegram loses fewer words when you talk on without stopping, above all the first word of a sentence.

**Letters**
- Hold `.` for `¿ ¡` in Spanish, Galician and Catalan, and `a` and `o` for `ª º` there and in Portuguese. Catalan has a `ç` key. Signs such as `£`, `«` and `¿` are back under held keys.
- Settings also offers the main language of the country you are in.

**Keyboard tools**
- A new **Edit** panel: arrows around Select, which extends the selection while it is on. Arrows and Delete repeat while you hold them.
- Put the tools in any order: drag them around, or onto the bar. The order is saved and backed up.
- **Adjust** has labelled Reset and Done buttons and shows the key height.

**Privacy**
- On a locked phone, Clipboard, Quiet AI, Paste and Settings ask you to unlock first, and no copied text or learned words are shown.
- Quiet AI stays closed in password boxes.
- The clipboard skips more secrets: more kinds of API keys, login tokens, and codes such as 482-913. Look through your saved clips once: older ones aren't removed.

**Settings**
- The controls come first on every page, and the explanations moved under them. Buttons are bigger and everything you can tap shows it.
- Undo for a deleted clip or a forgotten word. Tap a saved clip to copy it.
- Search the languages and change their order, edit a text shortcut, and turn game mode off for one app at a time.
- **Test connection** checks your AI key without sending any text.
- Letters and hints are easier to read in many themes.
- The keycap themes look more like real keys, with a framed plate and small bars on F and J.

**Fixed**
- Undo and redo work in apps that ignored them, and Cut tells you when nothing is selected.

## 1.10.0

**12 more languages, and calmer settings.**

**Languages (beta)**

- Russian, Ukrainian, Hindi, Marathi, Arabic, Urdu, Persian, Korean, Vietnamese, Tamil, Telugu and Filipino. Add them in Settings → Languages.
- Russian and Ukrainian have autocorrect and swipe typing like Spanish. Arabic and Persian can be swiped, and get a missing hamza or half space put back.
- Korean keys build syllables, and Vietnamese is typed with Telex: `tieengs` is tiếng.
- Settings offers your phone's own language if Keyora has it, such as Spanish, so you don't have to look for it.
- Chinese and Japanese aren't supported yet. If a word reads wrong in your language, [tell us](https://github.com/mdadeel/Keyora/issues).

**Settings: shorter pages, nothing removed**

- **Typing** is now three short groups: Corrections, Suggestions and Swipe. The space bar and delete slides, text shortcuts and the gesture guide are one tap further, in **Gestures & shortcuts**.
- **Layout** keeps its preview in view while you scroll. Text size, popups, hints and borders moved to **Keys**; game mode and quick chat moved to **Games**.
- **Voice typing** and **Backup** have their own pages. Remember the language per app and the Avro typing guide are in **Languages**; theme charms are in **Theme**.
- Clearer colours: yellow for what is on or chosen, green for what you can tap.

**Voice (test)**
- A much smaller start: about 42 MB instead of 106 MB. Bangla comes first and also takes English; if you don't type Bangla, you get your own language.
- Add or remove English, Hindi and others one by one in **Voice typing**, each with its size.
- It listens for the names you write and the words you taught Keyora, so they are spelled your way more often. They stay on your phone.
- It writes in the letters of your keyboard. On English and Banglish, spoken Bangla and Hindi come out as `ami bolte pari` and `main bol sakta hoon`; on বাংলা, everything is in Bangla.
- Going from Bangla to English or Hindi in the middle of a sentence is noticed, without a pause.

**Fixed**
- Swiping "hello" no longer gives "helo". Rare Banglish spellings rank below common words; everyday ones such as `kemon` are unchanged.
- Banglish no longer writes a word twice when an app ends the word you are typing by itself.
- Shift stays on if a copy, a message or suggestions arrive before the next letter.
- Cut and Copy in the Edit panel work when an app restarts its text box with text selected.
- Pulling a floating keyboard's handles or the resize frame at the edge of the screen no longer goes back.

**Games**
- Quick chat phrases that don't fit have an arrow at the end of the strip.

## 1.9.0

**A keyboard that fits landscape and games, and autocorrect that leaves Banglish alone.**

**Landscape, one hand and floating**
- Five layouts: Full, Split, Left, Right and Float. Upright, sideways and games each remember their own layout, size, number row and toolbar.
- Landscape is full width unless you pick Split. Drag the gap as wide as you like, with one space bar or one in each half.
- **Drag to resize.** Adjust puts a frame around the keys: pull any corner or side to change their shape, and drag the middle to move them. Pull a side in and the keyboard goes to that hand. It works the same upright, sideways, split and floating.
- The floating keyboard moves anywhere, resizes from both bottom corners, docks when you drop it at the bottom, can be see-through, and lets you use the app around it.
- One-handed width is adjustable for each side, with your own buttons beside the keys.
- **Adjust** also changes the layout and the number row. The toolbar can sit on the left or be hidden: tap the small arrow above the keys to bring it back, or hold `123` for the tools.

**Games**
- **Game mode** is remembered per app: a small floating keyboard, no full-screen text box, and quick chat phrases you can edit.

**Typing**
- **Banglish is never autocorrected.** You type it your way; better spellings are only offered above the keys. Everyday words such as `ei`, `ki`, `nai` and `chai` are safe even when Banglish isn't one of your languages.
- Smoother English: the word before helps choose the right correction, and a tap on the border of two keys goes to the letter that makes a word.
- Autocorrect can be Off, Gentle or Strong. Gentle is the default.
- Undo brings back text you just deleted. The speed of a held delete, sliding by whole words and the space bar cursor are settings.
- Each app opens in the language you last used there. You can turn this off in Settings → Typing.
- A `.com` key in email and web address boxes, and more emoji for Bangla and Banglish words.

**Voice (test)**
- **New voice typing**, off until you turn it on in Settings → Typing. It runs on the phone itself, hears which language you speak without switching anything, and writes the punctuation. Bangla, English, Hindi, Spanish, Italian, Portuguese, Marathi and Urdu come first; speak another language, such as Arabic, and Keyora offers to add it.
- It downloads about 106 MB by itself, on Wi-Fi. It needs a 64-bit phone with 4 GB of memory. In Bangla it writes only full stops and question marks for now.
- Left off, Voice works as before, through your phone's speech service.

**Screenshots**
- Turn on **Paste new screenshots** in Settings → Clipboard: each screenshot is copied and waits above the keys with a small preview, one tap from pasted.

**Privacy and look**
- Copies made while a password box is open are not saved to the clipboard. Unpinned clips can clear after 7 days.
- New High Contrast theme and a key borders option.

## 1.8.4

**Paste as often as you like, a smoother backspace drag, seven new themes and fewer repeated typos.**

**Copy and paste**
- Paste stays on the strip after you use it, so you can paste the same text again and again. It goes away when you type something else or hide the keyboard.
- Holding `V` still pastes your last saved copy after Android has emptied its own clipboard.
- New option: **Offer new screenshots** puts a screenshot above the keys right after you take it. It is off until you turn it on in Settings → Clipboard and allow access to photos.
- Hold `C` with nothing selected to copy all the text. Password boxes are left alone.
- Undo and redo work in more apps.

**Typing**
- Dragging backspace is smoother, starts letter by letter and then speeds up. A drag the system interrupts no longer deletes anything.
- Common typos such as `teh`, `adn` and `dont` no longer become "your" words by repetition, and ones learned earlier are corrected again. Undo a correction to keep your spelling.
- Banglish written with `sh` finds the right word: `valobashi` → `ভালোবাসি`. `keyboard` → `কীবোর্ড`.
- Tapping a suggestion right after a fast key press replaces the whole word, and grammar suggestions such as `could of` → `could have` replace the phrase again.
- New **Switch keyboard** tool. Accents that don't belong to your language are gone from the held-key menus.
- Voice typing no longer hangs on "Finishing…".

**Look**
- Seven new **Keycaps** themes: Ivory Typist, Tangerine Noir, Indigo Festival, Slate Fade, Cotton Candy, Biscuit Tin and Mochi Cat. Lit tops, shaded walls and a recessed plate, with letters, function keys and Enter each in their own colour.
- A new update screen: what's new, how far the download is, and clear next steps if something goes wrong.
- Theme groups fold up and show small previews, so there is less to scroll.
- Keyora Day and Night have flatter, lighter keys.

**Safer and lighter**
- An update must be newer and signed with Keyora's own key before it is installed.
- A damaged backup is refused before it can erase learned words, and settings of the wrong type are skipped.
- Less memory used while the keyboard is hidden, and slow work in settings and clipboard search moved off the main thread.

## 1.8.3

- Fixed Avro suggestion tap race: commits atomically while composing instead of deleting and reinserting when span updates lag.
- Prevented stale async suggestion `replaceLength` from deleting across word boundaries or newlines.
- Fixed `onDeleteWord()` Avro race when `getTextBeforeCursor` lags mid-paragraph.
- Batched `onEnter()` editor actions, skipped `applyFix()` while Avro is active, reused a single `before()` snapshot in `onCommitTextPlain()`, and cleared stale `glided` / `lastFix` on external cursor moves.

## 1.8.2

- Fixed Banglish (Avro) words disappearing during fast typing (such as `dhonnobad` → `ধন্যবাদ`) or at the end of a wrapped line: `showAvro()` now updates the active composing span atomically inside `beginBatchEdit`/`endBatchEdit` instead of calling `deleteSurroundingText()` between async `onUpdateSelection` callbacks.
- Prevented stale `onUpdateSelection` and IPC `getTextBeforeCursor` snapshots from prematurely cancelling an active Avro composition.

## 1.8.1

- Widened the adjustable key height range from `38–54dp` to `32–68dp` in both Adjust mode (bigger/smaller/drag/pinch) and Settings → Layout.
- Bound the Settings → Layout **Key height** slider directly to `MIN_KEY_HEIGHT_DP` / `MAX_KEY_HEIGHT_DP`.

## 1.8.0

**Bangla, Unijoy and juktoborno**
- **Unijoy layout** added for **বাংলা** alongside Probhat. Pick either in Settings → Languages → Letter layout → বাংলা.
- Typing a consonant followed by `্` (hasanta) now suggests common conjuncts right in the strip (for example `ক্` → `ক্ষ`, `ক্র`, `ক্ত`, `ক্য`, `ক্ল`).
- The `্` (hasanta) key is highlighted to stand apart from `ঁ`, and its long-press menu now includes `্র`, `্য`, `র্`, `্ব`, `্ম`, `ক্ষ`, and `জ্ঞ`.
- Long-press any Bangla kar key (`া`, `ি`, `ী`, `ু`, `ূ`, `ৃ`, `ে`, `ৈ`, `ো`, `ৌ`) for its independent vowel.
- Cleaner corner hint sizing and spacing on Bangla keys.

**Banglish (Avro)**
- Upgraded Avro phonetic engine with full context-matching rules, backtick escaping (`` ` ``), URL/email passthrough, and an offline **Avro typing guide** in Settings → Typing.
- Real words and completions now rank ahead of unjoined fallback spellings (so `bondhu` puts `বন্ধুর`, `বন্ধুরা`, and `বন্ধুদের` before `বনধু`).
- Grapheme-aware backspace and cursor movement keep conjuncts and vowel signs intact.

**Symbols and switching**
- Merged `-` / `_` into one key (hold `-` for `_`) and `'` / `"` into one key (hold `'` for `"`), and brought `%` to the first symbol page.
- `৳` (Taka) is now the primary currency key on Bangla and Banglish symbol pages (hold for `$`).
- Banglish symbol digits now show `১–০` to match what gets typed.
- Pinned the 1-tap language switcher globe on the default toolbar, and widened the space-bar slide step so switching doesn't accidentally skip a language.
- Widened adjustable key height range from `38–54dp` to `32–68dp` in both Adjust mode and Settings → Layout.

## 1.7.0

**Bangla and Banglish**
- **Banglish** now writes Bangla the Avro way: `ami` gives আমি. **বাংলা** is the Probhat keyboard, with Bangla numbers and `।` too. The Probhat switch is gone. If you typed বাংলা with Avro, Keyora moves you to Banglish.
- To keep Bangla in English letters (`ami` stays `ami`), type it on the English keyboard.
- Every Bangla letter now has a key on the বাংলা keyboard. ে ৈ ো ৌ ৃ ঁ ঞ were missing or hidden.
- Avro spells more words right: `kkh` is ক্ষ, `nch` is ঞ্চ, `nj` is ঞ্জ, and `dia` is দিয়া.

**Keys and space bar**
- In every language, keys show at the top what holding them gives: numbers, accents, symbols and, in বাংলা, the second letter. Turn it off with **Key hints** in settings.
- Hold the space bar and all your languages appear above it. Slide to one and let go.
- Password and email boxes always get English letters, also while you type বাংলা.

**Toolbar and text editing**
- Hold a toolbar icon to lift it, then drag it along the bar, or off it. The Tools panel has a new look to match.
- The Edit panel has 16 buttons: line start and end, word by word, select word, delete word or line, undo and redo.

**Typing**
- The word exactly as you typed it always stays on offer.
- English slips such as "should of", "a apple" or "the the" get a suggestion above the keys. Nothing changes until you tap it.
- Suggestions now show in name boxes, such as those in Google Contacts.
- A swipe while searching emoji or the clipboard fills the search box, not the app behind it.
- Punctuation no longer removes a space you typed yourself.

**Voice**
- Say "comma", "question mark" or "new line" in English, or "কমা" and "দাঁড়ি" in Bangla, to get the mark.
- The strip shows how loud you are, with separate buttons to stop and to cancel.
- Quiet AI can read its text aloud, and has a new Expand style.

**Your words and privacy**
- Export your learned words, or import a list, in Settings → Your words.
- Settings → Privacy says what stays on your phone and what can use the internet.
- With **Skip codes and passwords** on, private keys and API tokens aren't saved to the clipboard either.

## 1.6.0

**Languages: 31 more, in beta**
- Albanian, Basque, Bosnian, Catalan, Croatian, Czech, Danish, Dutch, Estonian, Finnish, French, Galician, German, Hungarian, Icelandic, Indonesian, Italian, Latvian, Lithuanian, Malay, Norwegian, Polish, Portuguese (Brazil), Portuguese (Portugal), Romanian, Serbian (Latin), Slovak, Slovenian, Spanish, Swedish and Turkish.
- Add only the ones you use in Settings → Languages, and remove them again any time. Each word list (about 0.2 MB) is downloaded once from GitHub, then works offline.
- Each one has suggestions, autocorrect and swipe typing.
- Missing accents are put back: `manana` becomes `mañana`. German nouns get their capital.
- Spanish, German, Turkish, the Nordic languages and Estonian have keys for their own letters. Everywhere else, hold a key to find them first.
- When a word could just be another form of the right one, Keyora offers the fix and doesn't force it.
- Voice typing listens in the language you are using, if your phone's speech service knows it.

**Space bar**
- Hold the space bar, then swipe, to switch language. The names glide along with your finger, and letting go early changes nothing. Sliding by accident no longer switches.
- Slide without holding to move the cursor.
- The space bar shows the language you are typing.

**Banglish**
- Banglish is now a language of its own: swipe to it, or remove it in Settings → Languages. While it is on, Banglish words come first.
- English typos are fixed inside Banglish sentences: `ajke meetign` becomes `ajke meeting`. Banglish words are still left alone.
- When Keyora isn't sure, it offers the fix above the keys and changes nothing until you tap it.
- Suggestions show both languages when a word could be either: `man` offers `mane` and `many`.

**Faster**
- Finding a correction takes about a fifth of the time it did.

## 1.4.0

**Banglish**
- Everyday words like `pani`, `boi`, `meye` and `gorom` are no longer "corrected" into English. Keyora knows thousands more Banglish words and spellings.
- Keyora looks at the last few words, not just one, to tell Banglish from English. English typos are still fixed.
- In English sentences, English words come first on the strip.

**বাংলা**
- 20,000 words complete what you type from the first day, with Avro and with Probhat.
- Avro writes the real word when letter-by-letter spelling doesn't give one: `korchi` is করছি, `hocche` is হচ্ছে. The exact spelling stays on the strip.

**Next words**
- What comes next is suggested in English, Banglish and বাংলা, from offline lists. Your own habits still come first.
- New sentences start with words in the language you are typing.

**Voice typing**
- The Voice button now works: it asks for the microphone, then types as you speak, in English or বাংলা.
- It uses your phone's speech service, usually Google's, which may send your voice over the internet. Keyora keeps no recording and listens only after you tap Voice.

**Space bar**
- Swipe it left or right to switch between English and বাংলা. To move the cursor, hold it first, then slide.

**Quiet AI**
- A tidier panel: the styles stay on top and Try again, Copy and Replace stay below, however long the text is.
- The API key button only shows when a key is missing or refused.

## 1.3.0

**Fixed: 1.2.0 crashed as soon as it opened**
- The keyboard and Settings both stopped working. If you have 1.2.0, install this version by hand from the release page; your words and settings stay.

**Adjust mode**
- Icons instead of text: lower, higher, shorter, taller, one-handed, reset and done.
- A frame around the keys with a handle on top to resize and one in the middle to move or dock. Pinching still resizes, and the keyboard now changes size while you pinch, not after.
- New reset button for size and position.
- The Edit and Adjust tools have clearer icons: a text cursor for Edit, four arrows for Adjust.

**Your words**
- Suggestions take the word before into account, keep the capitals in names, and no longer offer a word you typed only once.
- In the middle of a sentence Keyora offers your favourite words instead of "Hi" and "Thanks".
- New Settings page to search, add and forget words.
- Hold a suggestion above the keys to forget it.
- Words ended with । are learned.

**Updates**
- Downloads show their progress and can be cancelled; a download that stops early is noticed.
- Test releases are never offered, and a failed daily check is tried again sooner.
- When update alerts are on, Settings shows the waiting update.

**Fixes**
- Messages above the keys make way for suggestions as soon as you type.
- Choosing বাংলা or English in Android's keyboard switcher now changes the language.
- Settings no longer crashes when the phone has lost its encryption key; only the AI key has to be entered again.

## 1.2.0

**Updates**
- Settings → About now checks GitHub for a new release, downloads the APK inside Keyora and opens Android's installer. Android asks you to allow installs from Keyora the first time and to confirm the install.
- Optional daily update alerts, off by default. Tap the notification to run the same download-and-install flow.
- Update checks use GitHub's public release feed only when you check, download or turn on alerts, and contact no other server.

**Clipboard**
- A freshly copied item is offered on the strip once; it no longer reappears after a refresh, field change or keyboard restart.
- One-time codes with labels such as Code, OTP, PIN, passcode or verification are offered on the strip but never saved.
- Pasting or dismissing the offered item clears it immediately.

**Keyboard and themes**
- Adjust mode shows an on-screen guide: drag to move or dock the keyboard and pinch with two fingers to resize it. The adjust toolbar stays put until Done.
- The live theme preview stays pinned above the theme list, and the preview no longer applies the bottom gap.
- README badges show total downloads and recent clones.

## 1.1.0

- Three new themes: Clover Jelly, Comic Doodle and Plush Pink (33 in total).
- Bubblegum redesigned.
- Jamdani, Rickshaw and Sundarban replace Crimson Web, Arc Armor and Steel Sovereign. If you used one of those, you get its replacement.
- The theme picker shows the real keyboard in each theme, sorted into five groups.
- Calmer charms: three at most, all one size.
- Paper, Terminal and Padma offer a key sound that suits them.
- Sound & vibration page: four new key sounds, a volume, and light, medium or strong vibration.
- New switches: word suggestions, learning, key popup, calculator, copied item on the strip, theme charms and hold time.
- Quiet AI shows the exact text before sending it, and won't replace text that changed in the meantime.
- Forgetting all learned words always asks first.

## 1.0.0

First public release.

**Typing**
- Offline autocorrect with one-backspace undo; next-word prediction learned on the phone.
- Swipe typing for English, Banglish and your own words.
- Text shortcuts, emoji suggestions, voice typing hand-off, key sound.
- Backspace drag selects letter by letter; space drag moves the cursor.
- QWERTY, QWERTZ and AZERTY layouts; number pad for number fields.

**Bangla and Banglish**
- Banglish word pack; Banglish sentences are never "corrected" into English.
- Avro phonetic (`ami` → আমি) with remembered spelling picks.
- Probhat Bangla layout; hold space to switch languages.

**Clipboard**
- Text, links and photos with pins, filters and search; one-time codes skipped.

**Looks**
- 30 themes including Liquid Glass, Candy Pastel, Bubblegum, Blue Ribbon, Crimson Web and Arc Armor.
- Theme builder, your own photo as background, one-handed mode, split keys on wide screens.

**Other**
- Backup and restore of settings, shortcuts and learned words (clipboard text optional).
- Faster suggestions and swipe decoding; a key press redraws only what changed.
