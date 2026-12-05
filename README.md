# CardSense

Offline, encrypted, bilingual (English / Arabic) expense tracker that reads your **Banque Misr**
SMS and turns them into a budget dashboard. Nothing leaves the phone: the app has no internet
permission at all.

Version **1.0.0**.

## Install / update

**GitHub (no Android Studio):** push this folder (double-click `push-to-github.bat`), open the
repo's **Actions** tab, wait for the green build, download **CardSense-debug-apk** and install
the APK inside it on your phone.

**Android Studio:** open the folder, *Build → Build APK(s)*; the APK is in
`app/build/outputs/apk/debug/`.

On the phone: allow *Install unknown apps* for the app you open the APK from. If Android blocks
the SMS permission for a sideloaded app: *Settings → Apps → CardSense → ⋮ → Allow restricted
settings*, then grant it again. Updating = installing the new APK over the old one; data is kept.

For a signed release build with your own key, see [RELEASE.md](RELEASE.md).

## First-time setup

1. **Home → Turn on** automatic tracking (SMS permission).
2. **Settings → Import past bank messages** and pick how far back (7 days to 10 years).
3. **Settings → Pay cycle → Month starts on day 25** (your salary day).
4. When salary / transport / call notices appear in **Review**, type each amount once.
5. **Home → Budgets**: overall budget, plus budgets per category or card if you like.
6. Optional: **Settings → Security → App lock**, and make a first **Back up**.

## What it does

**Reading messages**
- Only SMS from the senders in *Settings → Read SMS only from* (default **Banque Misr**).
  OTPs and every other sender are ignored and never stored.
- Banque Misr formats: card purchase, ATM withdrawal, ATM/purchase reversal, declined
  payment, InstaPay (instant transfer), account transfer, credit-card payment, credit-card
  statement, salary and allowance notices.
- Unknown formats are recorded automatically when they name a card/account; anything unclear
  goes to **Review**. Every Review decision is **learned**, so the same kind of message is
  handled automatically next time.
- Duplicates are dropped (same SMS twice, re-imports). One card/account per set of last-4 digits.

**Money rules**: declined = 0; reversal cancels its purchase; refunds reduce spending; transfers
between your own accounts and credit-card payments = 0; InstaPay sends count; income never
counts as spending.

**Screens**
- **Home**: pay-cycle total (panel turns amber at 75%, red at 90%), safe-to-spend per day,
  month-end estimate, income and what's left, credit-card bills, cards and accounts rows,
  quick stats. Almost everything is tappable and opens the matching transactions.
- **Transactions**: search, filter chips, swipe right to edit, swipe left to stop counting,
  add cash transactions, paste an SMS, export to **Excel** or **CSV**.
- **Analytics**: this cycle vs last, category donut with changes, 6-cycle trend, by card,
  subscriptions and repeating bills (with next date), unusual purchases.
- **Cards**: separate **Cards** and **Accounts** tabs; each opens a detail page (daily chart,
  top merchants, bill status). Rename / recolour.
- **Budgets**: overall, per category, per card; alert levels you choose (50–120%).
- **Settings**: tracking, senders, pay cycle, income amounts, notifications, summaries,
  app lock, backup/restore, learned formats, theme, language, delete all data.

**Notifications** (all local): each recorded transaction, budget levels per budget, card bill
reminders (3 days, 1 day, due date), morning summary, weekly summary on the first day of the
week.

## Permissions

| Permission | Why | If denied |
|---|---|---|
| RECEIVE_SMS | Read new bank SMS as they arrive | Paste SMS manually |
| READ_SMS | Only when you tap *Import past messages* | Live tracking only |
| POST_NOTIFICATIONS | Transaction, budget, bill and summary alerts | Alerts shown in-app only |
| USE_BIOMETRIC | Optional app lock | — |

Not requested: INTERNET, SEND_SMS, contacts, location, default-SMS-app role.

## Security

- SQLCipher-encrypted database; the key is wrapped by the Android Keystore.
- SMS text is kept only while a message waits in Review, and wiped after 30 days anyway; balances
  are never stored.
- Screenshots and the Recents preview are blocked (FLAG_SECURE). Backups are off for Android's
  cloud backup; use the app's own encrypted backup (PBKDF2 + AES-256-GCM, your password).
- Optional fingerprint / face / PIN lock, re-asked after a minute in the background.

## Project layout

- `core/`: pure Kotlin (parsing, money rules, insights, backup crypto) with unit tests:
  `gradlew.bat :core:test`.
- `data/`: Room + SQLCipher, repositories, SMS ingestion, backup.
- `app/`: Compose UI, notifications, WorkManager daily check, app lock.
