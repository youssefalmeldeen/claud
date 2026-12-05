# Building a signed release APK

Debug APKs (from GitHub Actions or Android Studio) are fine for personal use. A **release**
build is smaller and faster (R8 shrinking) and is signed with **your own key**, which never
leaves your PC.

> A release build has a different package name than the debug build
> (`com.cardsense` vs `com.cardsense.debug`), so they install side by side. To move your data
> from debug to release, use **Settings → Back up**, install the release, then **Restore**.

## 1. Create your signing key (once)

In a terminal (Android Studio's JDK includes `keytool`):

```
keytool -genkeypair -v -keystore cardsense-release.jks -alias cardsense ^
  -keyalg RSA -keysize 4096 -validity 10000
```

Keep `cardsense-release.jks` and its passwords safe (e.g. a password manager). If you lose
them you cannot update the release app; you would have to uninstall and restore from a backup.
`*.jks` is already git-ignored.

## 2. Tell Gradle where it is

Create `keystore.properties` next to `settings.gradle.kts` (git-ignored):

```
storeFile=cardsense-release.jks
storePassword=YOUR_STORE_PASSWORD
keyAlias=cardsense
keyPassword=YOUR_KEY_PASSWORD
```

## 3. Build

```
gradlew.bat assembleRelease
```

Output: `app/build/outputs/apk/release/app-release.apk`. Install it like the debug APK.

Without `keystore.properties` the release build still compiles but is unsigned (Android will
refuse to install it), and debug builds are not affected at all.

## Release checklist

- [ ] `gradlew.bat :core:test` passes
- [ ] Install, open, grant SMS, import messages, check Home totals
- [ ] Settings → Back up works and Restore of that file works
- [ ] App lock on: close the app for > 1 minute, reopen, it asks to unlock
- [ ] No `INTERNET` permission in the manifest (the app cannot send data anywhere)
