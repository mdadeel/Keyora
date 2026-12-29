# Keyora Bangla Typing Engine

Keyora has two separate Bangla input pipelines:

1. **Banglish / Avro phonetic typing** (`language == "banglish"`): Latin letters typed on the
   keyboard are converted into Bangla with the Avro phonetic method and an offline spelling
   dictionary.
2. **Direct Bangla typing** (`language == "bn"`, Probhat layout): keys produce Bangla code points
   directly in logical Unicode order. No Avro rules are applied.

English typing (`language == "en"`) and downloaded languages use the ordinary suggestion and
correction pipeline. Bangla script is never passed through English autocorrect.

All lookup tables and dictionary files ship with the APK; the engine makes no network requests.

## 1. Avro phonetic pipeline

### Engine

`app/src/main/java/com/keyora/ime/features/Avro.kt` is an independent Kotlin implementation of the
Avro phonetic matching model. Its 289-entry match-order table lives in
`app/src/main/java/com/keyora/ime/features/AvroPatterns.kt`.

Behaviour matched from the public Avro reference:

- **Case folding:** capitals are preserved only for keys Avro treats as case-sensitive
  (`oiudgjnrstyz`); every other character is lowercased. `Avro.fold()` exposes this so dictionary
  keys behave the same way.
- **Pattern matching:** scan left to right; at each position try the ordered pattern table and use
  the first matching `find` (longest / most specific entries are ordered first by the table).
  Rules never fall through to a later pattern once a pattern matches.
- **Context conditions:** `prefix` examines the character before the match, `suffix` the character
  after it. `vowel`/`consonant` test membership in `aeiou` / `bcdfghjklmnpqrstvwxyz`;
  `punctuation` passes at the matching side of the string boundary or for a non-vowel/non-consonant
  character; `exact` compares a literal span and checks bounds. Negative tests invert the result.
  A rule applies only when every condition on it passes; if no rule passes, the pattern's default
  replacement is used.
- **Required mappings:** `s→স`, `sh/S→শ`, `Sh→ষ`, `c→চ`, `ch→ছ`, `j→জ`, `jh→ঝ`, `z→য`,
  `y→য়` (see deviation below), `Y→য়`, `k→ক`, `kh→খ`, `g→গ`, `gh→ঘ`, `Ng→ঙ`, `NG→ঞ`,
  `T→ট`, `Th→ঠ`, `D→ড`, `Dh→ঢ`, `N→ণ`, `t→ত`, `th→থ`, `d→দ`, `dh→ধ`, `n→ন`, `p→প`,
  `ph/f→ফ`, `b→ব`, `bh/v→ভ`, `m→ম`, `r→র`, `l→ল`, `h→হ`, `R→ড়`, `Rh→ঢ়`.
- **Vowels and kar:** `o→অ`, `a→আ/া`, `i→ই/ি`, `I/ee→ঈ/ী`, `u/oo→উ/ু`, `U→ঊ/ূ`,
  `rri→ঋ/ৃ`, `e→এ/ে`, `OI→ঐ/ৈ`, `O→ও/ো`, `OU→ঔ/ৌ`. A vowel is independent when it starts
  a word or follows a non-consonant; after a consonant it becomes the dependent vowel sign (kar).
  `o` after a consonant is the inherent vowel and produces no visible sign.
- **Conjuncts, phala and signs:** adjacent consonants join with U+09CD virama where Avro joins
  them (`kkh`/`kx→ক্ষ`, `gg→জ্ঞ`, `ng→ং`, `nt→ন্ত`, `sk→স্ক`, `kkh→ক্ষ`, etc.); `r` after a
  consonant gives র-ফলা, `y` gives য-ফলা, `b`/`m` give ব-ফলা/ম-ফলা where the table requires;
  `rr` supplies reph contexts (`korrmo→কর্ম`); `^→ঁ`, `:→ঃ`, `$→৳`, ``` ``→ৎ ```, `,,→্‌`.
- **Escaping:** a backtick after a consonant forces the next vowel to stand alone and breaks an
  unwanted conjunct: `am\`ra→আমরা`, `ek\`i→একই`, `k\`i→কই`, `k\`a→কআ`, `.``→.`,
  `:\``→`:`, `^``→^`. `t` followed by two backticks yields খণ্ড-ত (ৎ) via the khanda-ta
  pattern. Explicit hasanta is `,,` (`k,,a→ক্‌আ`).
- **Unjoined alternative:** `Avro.convert(latin, join = false)` removes U+09CD from the result,
  giving the alternate spelling used for ambiguous words (`amra→আমরা` besides `আম্রা`).

### Keyora deviations from the JS reference

- **Output encoding:** nukta letters are emitted decomposed (`য+়`, `ড+়`, `ঢ+়`) to match
  Keyora's word lists, Probhat layout and existing tests. Only those three letters are replaced;
  Bangla vowel signs such as `ো`/`ৌ` are **not** decomposed.
- **`y` default:** the prompt requires `y` after a consonant to be য-ফলা (`্য`) and otherwise
  `য়`, including after punctuation. The upstream rule uses `ইয়` at a punctuation boundary; Keyora
  uses `য়` there.
- **Dictionary layer:** the raw Avro output is reconciled with the offline spelling dictionary
  (below), so real words such as `byakti→ব্যক্তি`, `lokkhmi→লক্ষ্মী`, `porikkha→পরীক্ষা` and
  `amra→আমরা` are preferred over a literal but wrong raw transliteration. `ag\`lano` has a
  structured dictionary override to produce `আগলানো` instead of the raw `আগলান`; no global
  `o`-rule hack is used and no non-standard Smart-O behaviour is introduced.
- **Period and digits:** raw conversion keeps Avro's digit mapping (`0-9→০-৯`) and its
  punctuation patterns. The IME turns a typed `.` after a letter into দাঁড়ি `।` in Bangla modes,
  but keeps `.` when it follows a digit so decimals such as `1.5` and `2026.` remain intact.

## 2. Offline dictionary layer

`WordSuggestions.avroBest(latin, bangla, model)` chooses the spelling shown in the composing
span and on the strip:

1. The user's explicit choice for the exact Latin buffer (`UserModel.choiceFor`).
2. The user's choice keyed by `Avro.fold(latin)` when that differs (so `Korchi` finds the
   folded key while case-sensitive `Sh` never matches lowercase `sh`).
3. A bundled or custom dictionary spelling for the folded key (`UserModel.banglaFor`).
4. Trailing `,` `:` `$` are split off and reattached as punctuation after resolving the word
   (`bhalo,→ভালো,`).
5. Real raw Avro or unjoined spellings from `Avro.alternatives` that exist in the Bangla list or
   user dictionary.
6. The raw Avro spelling.

`WordSuggestions.avro()` returns the best spelling first followed by alternatives (unjoined and
joined), dictionary completions and the Latin buffer itself. Ambiguous spellings therefore stay
reachable on the strip (`amra`, `porikkha`, `ainjibi`, `bhalo`).

Custom and user vocabulary:

- Bundled `assets/banglish.txt` and `assets/romanized.txt` use
  `latin-key<TAB>weight<TAB>bangla`, loaded through `UserModel.loadPack`; the same format accepts
  custom entries. Weights control ranking; `-1` marks an override entry.
- Tapping a candidate in the Avro strip calls `onApplySuggestion`, which records
  `choose(Avro.fold(latin), word)` and the next-word pair. Learning is gated by `mayLearn()`
  (`learnWords`, not incognito, not password/email/URI/no-suggestions fields) and can be undone
  with backspace in the ordinary editing flow.
- `WordSuggestions.fix()` explicitly ignores any word containing Bangla code points
  (`U+0980..U+09FF`), so the English autocorrect path can never rewrite Bangla output.

## 3. Direct Bangla (Probhat)

`assets/layouts/probhat.txt` defines the phone-adapted Probhat layout. Pressing keys emits
logical-order Unicode directly:

- consonant + U+09CD + consonant (`ক` `্` `ষ` → U+0995 U+09CD U+09B7),
- consonant + vowel sign (`ক` `ি` → U+0995 U+09BF, `ক` `ে` → U+0995 U+09C7,
  `ক` `ো` → U+0995 U+09CB),
- nukta forms as base + U+09BC, never precomposed U+09DC/U+09DD/U+09DF,
- no visual-order reordering, no arbitrary ZWJ/ZWNJ inserted by the keyboard.

The layout preserves the Probhat key positions (with the desktop row-end characters available via
the documented layout keys); the Avro pattern engine is not consulted in this mode.

## 4. IME composition and editing

`KeyoraImeService` keeps the Roman buffer while composing:

- `avroBuf` — Latin keys typed for the current word;
- `avroShown` — Bangla text last placed in the field for that buffer;
- `avroComposing` / `avroSpanActive` — whether we still own a live composing span;
- `avroUpdating` — guards our own `InputConnection` edits from being treated as a user tap.

The service uses `setComposingText()` for live updates, `finishComposingText()` to commit on
space/punctuation/field end, and `deleteSurroundingText()` when the app has ended or replaced our
composing span. If the app's matching span is still active (`avroSpanActive`), updates use
`setComposingText()` in place; otherwise the stale display is removed and reinserted, preventing
duplicated text. Selection updates from the app verify that the shown Bangla text before the
cursor is intact; an external tap, selection or replacement cancels/commits cleanly.

Editing details:

- Backspace while composing removes one Latin key from `avroBuf` (never through the composed
  Bangla cluster); after composition it deletes one visible grapheme using
  `TextRules.lastGraphemeLength`, so Bangla conjuncts (`ক্ষ`), vowel signs (`কি`), nukta forms
  (`য়`), emoji ZWJ sequences, skin tones, flags, keycaps and variation selectors are removed
  whole. A 256-character read window covers long conjunct/emoji clusters.
- Selection replacement deletes the selection through the composing path and starts the new word
  without leaving stale composition. Cursor movement (`TextRules.moveCursor`) and select-back
  (`floorGraphemeBoundary`) never land inside a grapheme cluster.
- Space/punctuation commits the word once: Avro words ending in whitespace/punctuation are
  recorded by the plain commit path, not twice by both finish and plain paths. `Enter` goes
  through the same single-record path.
- **URLs and emails** typed in a normal Banglish field are kept in Latin: after a Latin local
  part `@`, after `http`/`https`/`ftp`/`file`/`mailto` a `:`, and after `www` a `.` switches to a
  raw Latin token (`rawToken`). URL/email punctuation and digits stay ASCII, the composing
  preview is replaced with the original Latin text, and the token ends at whitespace. Email and
  URI `InputType` fields disable `smartField` entirely, so they never transliterate or show
  Bangla suggestions.
- Punctuation/numbers: Avro digit mappings produce Bangla numerals while composing; decimals and
  dots after digits keep ASCII `.`; `.` after a letter becomes `।`; double-space period and
  selection-aware punctuation follow the existing keyboard rules.

## 5. Help and offline reference

The existing Settings → Writing help card has an **Avro typing guide** row
(`KeyoraSettingsActivity.showAvroGuide()`), a compact offline dialog covering consonants,
vowels/kar, join/sign rules, escaping, numbers and dictionary behaviour. The backtick escape is
reachable on the phone keyboard from the second symbol page and the hold-`'` popup.

## 6. Tests and verification

`app/src/test/java/com/keyora/ime/BengaliTypingRegressionTest.kt` covers:

- letter/vowel/kar mappings and explicit code-point assertions (`hex()` helper),
- conjuncts, phala, reph, khanda ta, anusvara/chandrabindu/bisarga/hasanta and escapes,
- prompt examples through `WordSuggestions.avroBest`/`avro`,
- case-sensitive folding, dictionary picks/alternatives, custom entries and user choices,
- no Bangla autocorrect,
- Probhat layout logical-order and key availability,
- grapheme-aware backspace/cursor/selection helpers,
- simulated Avro sentences, punctuation, Dari, decimals, digits and hasanta composition,
- URL/email raw-token triggers and non-smart email/URI input types,
- mobile backtick reachability and offline help wiring.

Existing `AvroTest`, `BanglaTest`, `MixedLanguageGateTest`, `FeaturesTest` and the other unit
tests remain in the suite. Run:

```powershell
.\gradlew.bat :app:testDebugUnitTest --console=plain --no-daemon
.\gradlew.bat :app:assembleDebug --console=plain --no-daemon
```

## 7. Third-party references and licence notes

The Avro work was implemented from behavioural references kept outside the app source tree:

- **jsAvroPhonetic** — OmicronLab Avro (Original Code by Rifat Nabi, Copyright OmicronLab,
  <https://github.com/torifat/jsAvroPhonetic>, <http://www.omicronlab.com/avro-keyboard.html>),
  Mozilla Public License 1.1 (MPL-1.1). The ordered phonetic mapping table in `AvroPatterns.kt`
  is adapted from that reference; the file retains the MPL-1.1 source notice above.
  Modifications: decomposed nukta output and Keyora's `y` default.
- **avro-phonetic** TypeScript port by Subhe Sadek
  (<https://github.com/SubheSadek/avro-phonetic>), Mozilla Public License 2.0 (MPL-2.0), used as
  a secondary behavioural cross-check; Keyora deliberately does not adopt its Smart-O or other
  deviations.

No reference source code is copied into the Kotlin engine; the context-matching implementation in
`Avro.kt` and the IME/dictionary integration are written for Keyora. The app's own GPLv3 licence
is in the repository root `LICENSE`; user-facing third-party notices are in
`app/src/main/assets/licenses.txt` and shown in Settings → About → Open-source licences.
