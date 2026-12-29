# Contributing to Keyora

Thanks for helping. Bug reports, words in your language, translations, layouts, themes and code are all welcome.

## Easy ways to start

- **Words:** add Banglish words to [`banglish.txt`](app/src/main/assets/banglish.txt), one `word<TAB>weight` per line, or `word next<TAB>weight` for a word pair. This list outranks `romanized.txt`, which `tools/build_words.py` makes: don't edit that one by hand.
- **A layout:** add a text file to [`assets/layouts`](app/src/main/assets/layouts) (one line per row, shifted keys after `|`) and its name to `LATIN_LAYOUTS` in `KeyoraTheme.kt`.
- **Bugs and ideas:** [open an issue](https://github.com/mdadeel/Keyora/issues/new/choose).

## Build and test

You need the Android SDK (platform 37) and any JDK 17 or newer to start the wrapper. Gradle itself runs on JetBrains JDK 25, as `gradle/gradle-daemon-jvm.properties` asks, and downloads it on the first run if you don't have it. CI installs the same JDK.

```bash
./gradlew :app:testDebugUnitTest   # unit tests
./gradlew :app:lintDebug           # Android lint
./gradlew :app:installDebug        # install on a connected phone
```

A debug build can't be installed over a released one, because they are signed with different keys. Back up first (Settings → Typing → Backup), then uninstall.

## Rules that keep Keyora what it is

1. **No tracking, ever.** No analytics, crash reporters, ads or Google Play Services. Network use stays off until the user asks for it.
2. **What people type never leaves the phone or reaches a log.** Learning respects password fields, incognito and `IME_FLAG_NO_PERSONALIZED_LEARNING`.
3. **Typing stays fast.** `SpeedTest` fails when suggestions take too long per key. Avoid allocating in `onDraw`.
4. **Everything works with TalkBack.** Keys and buttons drawn on the Canvas need a `spoken` name.
5. **Few dependencies.** Ask in an issue before adding one.

Keep a pull request to one change, add a test for new logic, and describe what you tried. The [project map](README.md#project-map-appsrcmainjavacomkeyoraime) shows where things live. Contributions are licensed under GPL-3.0, like the rest of the project.
