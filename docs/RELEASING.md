# Releasing Keyora

1. Raise `versionCode` and `versionName` in `app/build.gradle.kts`. Android only updates to a higher `versionCode`.
2. Write the changes in `CHANGELOG.md`, `docs/releases/<version>.md` and `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` (500 characters at most). Update the "Updated to" list in `settings/HomePage.kt` too.
3. Run `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleRelease`. Signing needs `keystore.properties`, which is never committed.
4. Install **the release APK** over the previous release on a phone, then open Settings and type something. Your words and settings must still be there. Debug builds and unit tests don't show what R8 removes: 1.2.0 passed them all and crashed for everyone.
5. Name the APK `keyora-<version>.apk`: the in-app updater looks for exactly that name. Phones with automatic updates on install a release by themselves a day after it was last edited; delete a bad one before then.
6. Publish the release with the tag `v<version>`:

   ```bash
   gh release create v1.3.0 keyora-1.3.0.apk --title "Keyora 1.3.0" --notes-file docs/releases/1.3.0.md
   ```

7. The Release check workflow verifies the name, version and signature. If it fails, take the release down: phones may already be offered it.

**Keep a second copy of the signing key and its passwords somewhere safe.** Without them no installed copy of Keyora can be updated again.

## Word lists

The app downloads `languages/<code>.txt.gz` at the tag named in `data/WordLists.kt` (`words-3`) and checks them against `languages.txt`. `tools/build_next.py` adds the next words, so run it after `build_langs.py` or `build_words.py`. After rebuilding a list, change that name to a new tag and push the tag before publishing the release. Never move or delete an old one: installed versions still download from it.

## App stores

Upload the same signed APK everywhere, or updates from one source won't install over another. Texts and pictures are in `fastlane/metadata/android/`.

- [ ] Register the package name `com.keyora.ime` and the signing key with [Android developer verification](https://developer.android.com/developer-verification/guides)
- [ ] Uptodown, through its developer console
- [ ] APKPure, through its developer console
- [ ] Obtainium needs nothing: it reads GitHub Releases
