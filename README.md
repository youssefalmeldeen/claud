# CardSense

Offline, encrypted, bilingual (EN/AR) expense tracker for Egyptian bank cards and accounts.
Current build: **0.2.0 (Phases 1 + 2)**: architecture, encrypted database, UI, and live bank SMS detection.

## Get the APK onto your phone

Pick **one** way to build it. Both produce `app-debug.apk`, which installs directly on your phone with no Play Store.

### Option A: GitHub (no Android Studio needed)

1. Create a **private** repository on github.com and upload this folder (or `git push` it).
2. Open the repo's **Actions** tab. The "Build APK" workflow runs automatically (about 5–8 minutes).
3. Open the finished run and download **CardSense-debug-apk** under *Artifacts* (it's a zip that contains the APK).

### Option B: Android Studio

1. Open this folder in Android Studio and wait for Gradle sync.
2. **Build → Build App Bundle(s) / APK(s) → Build APK(s)**. Click *locate* in the popup: `app/build/outputs/apk/debug/app-debug.apk`.
   (Or plug the phone in with USB debugging on and press Run.)

### Install on the phone

1. Copy `app-debug.apk` to the phone (USB, Google Drive, Telegram "Saved messages", etc.) and tap it.
2. Allow **Install unknown apps** for the app you opened it from when Android asks.
3. Open CardSense → Home → **Turn on** automatic tracking → allow SMS.
4. If the SMS permission is blocked or greyed out (Android 13+ restricts sideloaded apps):
   **Settings → Apps → CardSense → ⋮ (top right) → Allow restricted settings**, then grant SMS again.
5. Optional: **Settings → Import past bank messages (90 days)** to load your history. This asks for SMS read access once.

Updating later: install the new APK over the old one. Data is kept.

## What it does now

- **Live SMS detection** for the Banque Misr formats you provided:
  card debit (English), instant transfer out (Arabic), account-to-account transfer (Arabic).
- **Other bank messages** are read by a cautious fallback parser and always go to **Review** first, so they're never counted automatically.
- **Ignored and never stored:** OTPs, verification codes, promos, and personal messages.
- **Duplicates** (the same SMS received, imported or pasted twice) are dropped.
- **Cards and accounts** named in a "your card / من حسابكم" message are added automatically. Rename or delete them in Cards.
- **Transfers:** money sent to another person counts as spending; received money and transfers between your own accounts don't.
- **Paste SMS** (Transactions → clipboard icon) adds a transaction from copied text, using the same rules.
- **Encryption:** the database is encrypted (SQLCipher + Android Keystore), and the app has no internet permission.
- **Kept data:** the SMS text is kept only while it waits for review, and account balances are never stored.

## Tests

```bash
./gradlew :core:test                 # 41 JVM tests: money, periods, SMS parser (redacted real samples)
./gradlew connectedDebugAndroidTest  # on a device: DB encryption, constraints, SMS ingest end-to-end, navigation
```

## Phase 1 + 2 check on your phone

- [ ] APK installs and opens; Home shows the "Automatic tracking" card
- [ ] Turning it on grants SMS permission (use "Allow restricted settings" if needed)
- [ ] Import past messages: your BM purchases and transfers appear with correct amounts and dates
- [ ] A new BM card purchase SMS appears on Home within seconds
- [ ] An OTP SMS does **not** appear anywhere
- [ ] Review screen: confirm / not spending / discard work; transfers ask "I sent it / I received it / Between my accounts"
- [ ] Arabic language: all new screens are translated and right-to-left
- [ ] Budget bar, totals and demo data still behave as in Phase 1

Report anything that's missing or wrong, ideally with the redacted SMS text.
