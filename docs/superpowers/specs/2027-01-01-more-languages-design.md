# Twelve more languages

**Why:** users ask for Spanish and Russian. Spanish ships already but is hard to find; other scripts don't work at all.

**This round:** Russian, Ukrainian, Hindi, Marathi, Arabic, Urdu, Persian, Vietnamese, Korean, Tamil, Telugu, Filipino, all in beta.
**Not now:** Chinese and Japanese. They need a converter and a big dictionary each, and come next.

**Approaches:** (1) make the existing language table, layouts and word lists work for any script; (2) a separate engine per
script; (3) bundle another keyboard's engine. Picked 1: adding a language stays a table row, a layout file and a word list.

**Behaviour**
- Word lists are downloaded only when a language is added, as today. New lists need a new tag, `words-2`; `words-1` never moves.
- Scripts without capitals: shift shows the layout's second half, and holding a key gives the same letter.
- Passwords and email addresses always get Latin keys.
- Autocorrect: Russian and Ukrainian as in Spanish. Arabic, Persian and Urdu only put back a missing hamza or madda; other fixes
  are offered. Hindi, Marathi, Tamil, Telugu and Korean only suggest, like বাংলা. Vietnamese offers the accented word.
- Swipe typing: Russian, Ukrainian, Arabic, Persian, Vietnamese, Filipino. Not where vowel signs or syllables are composed.
- Vietnamese is typed with Telex; Korean keys build syllables and backspace takes them apart while one is being typed.
- Settings home offers the phone's own language in one tap when Keyora has it and it isn't added. It can be dismissed.

**Anti-goal:** nothing changes for English, Banglish, বাংলা or the 31 existing languages.
