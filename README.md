# Expenser

A simple expense and income tracker for Android, built with Kotlin and Compose Multiplatform. Your data stays on your phone unless you save or share it.

<p>
  <img src="docs/month.webp" width="200" alt="A month: spending by category and what is left">
  <img src="docs/entry.webp" width="200" alt="A new expense with the calculator keypad">
  <img src="docs/budgets.webp" width="200" alt="Budgets, for each category and for everything">
  <img src="docs/trends.webp" width="200" alt="Trends over six months">
</p>

## Download

**[Download Expenser.apk](https://github.com/nthinsrs/expenser-releases/releases/latest/download/Expenser.apk)** for Android 12 or later, then open the file to install it. Android may ask you to allow installs from your browser first.

New versions are offered in the app. What changed in each one is on the [releases page](https://github.com/nthinsrs/expenser-releases/releases).

## What it does

- Expenses and income in a few taps, with a calculator keypad, categories and sub-categories.
- Recurring entries, set up in full or made from an entry with "Repeat".
- Monthly budgets, one for all spending and one for each main category you choose. For each of them, what is left can be carried over to the next month.
- Favourites that add a usual expense with one tap, and purchases split over several categories.
- What is left per day and what the month will probably come to, from what is planned and what you usually spend.
- What your subscriptions and other recurring expenses cost per month and per year.
- Tags for a trip or a project, with their own totals and report.
- Search through all entries by text or amount, and change the category or tags of several at once, or delete them.
- Savings goals, with what to put aside each month to get there.
- Trends: 6 or 12 months of spending, overall or for one category or sub-category, and what changed since the month before.
- "Ask an AI" in Trends: share your totals as text with Claude, ChatGPT or another app you pick. You see the exact text first, and shops and descriptions are only in it if you want.
- Highlights from your own history: regular payments you could add as recurring, price changes, bills that are due again, and months that stand out.
- Reports for a month, a year or any dates: a PDF with totals by category, which can include the receipt photos, or a CSV with one line per entry.
- Receipt photos on entries.
- An encrypted database, and an optional password that protects backups and moves the data to a new phone.
- Backup to a file, by hand or every day to a place you pick, and restore on the same or another phone.
- Bank and card statements (PDF, OFX, QFX or CSV): shops are recognized and sorted into categories, and transfers, card payments and likely duplicates are set apart for you to check. CSV files from other apps work too.
- A home-screen widget, app shortcuts, and optional reminders for budgets, recurring entries and days with nothing added.
- An entry you were typing is still there when Android closes the app in the background, with its photos.
- A short setup the first time, where every step can be skipped: restore or import, budgets, app lock and backup.
- French and English, light and dark.
- Amounts are in Canadian dollars. Files in another currency can be imported, but nothing is converted.

## Modules

| Module | What it holds |
| --- | --- |
| `shared` | Domain logic, statement import, encrypted database and backups, updates, and all Compose UI |
| `androidApp` | Android entry point, widget, reminders, automatic backup, app shortcuts and files shared with the app |

The `desktop` target of `shared` only exists to run the tests on a PC, screens included, without a phone. Version 0.2.0 was the last Windows release.

## Data model

Every table has `id` (UUID text), `updated_at` (UTC epoch ms) and `deleted` (tombstone).
Money is stored as integer cents; entry dates are local `YYYY-MM-DD`.

- `category`: name, parent (one level of sub-categories), kind, colour, icon, order, archived, monthly budget and since when it is carried over
- `entry`: amount, kind, category, description, date, optional recurring link, and for a split purchase the id of its main entry, tag ids
- `favourite`: kind, category, description, optional amount, order
- `tag`: name
- `goal`: name, amount to reach, optional date
- `goal_deposit`: goal, amount put aside (negative when taken out), date
- `past_budget`: a budget as it was up to a month, so that changing it leaves earlier months alone
- `recurring`: amount, kind, category, description, repeat rule (weekly, monthly or yearly with an interval), start and end dates, paused
- `receipt`: entry link and a WebP photo of at most 500 KB, usually about 100 KB
- `setting`: key/value

## Month rules

- With no income recorded in a month, only spending and budgets are shown, never a balance.
- With income, the header shows Income, Spent and Left. Left turns amber below 10% of income and red only when negative.
- Sub-category totals roll up into their parent. Income never counts toward budgets.
- Budget bars turn amber at 80% and red when over.
- Every budget has its own choice to carry over. What is left of it at the end of a month is then added to the next one, starting with the month this was switched on. It adds up from month to month. Overspending is never carried.
- Money put aside for a goal is not an expense and changes no total.
- The forecast adds up what is spent, what is planned (recurring entries still to come and entries with a later date) and the usual everyday spending. That is the middle value of the same days in up to three earlier months. Without an earlier month it is taken from the current one, without its most expensive days, and appears after ten days.
- What is left per day needs a budget for all spending, or income in that month.

## Importing

Open a file from Settings, or share it to the app from a file manager or browser. Everything is read on the phone. Excel files are not supported.

PDF statements are read without a list of supported banks, in English or French: what counts are lines with a date, a text and an amount in a column.

- It tries several ways to read the page and takes the one that fits the opening and closing balances, the running balance or the totals. It then says whether the statement adds up, by how much it is off, or that there are no balances to compare with.
- Files that are only locked against changes can be read. A file that needs a password to open cannot, and neither can a scan.
- Letters that the file does not explain are left out, so a name can be incomplete.

OFX and QFX files are read as they are. A CSV file needs a date and an amount. Its columns are recognized by their names, in English or French, or by their content when there are no names.

- The separator (comma, semicolon or tab), the encoding, the decimal sign and the order of day and month are detected. When the file leaves the order open, the app asks.
- A file with categories, from another app, keeps them: known names are matched, others are created, and each can be changed before importing. In such a file a minus sign means an expense, and a file without any is a list of expenses.
- Rows with the day and amount of an entry you already have are set apart as possible duplicates, and only added when you tick them.
- Any other file is a statement. The direction of each amount follows from the columns, the balance, the payments of the card or the signs, and can be swapped.
- Shops go to the category used for them before, or else to a usual one from a built-in list.
- Left out unless you select them: transfers between your own accounts, card payments, refunds, and lines that match an entry you already have (same amount and a close date, or a recurring entry of the same shop at a slightly different price). Single lines of a shop can be left out, too.
- The entry ids are derived from the bank's id or from the line, so importing the same file again adds nothing.
- A copy of everything is kept first, so an import can be undone.

## Highlights

They are worked out on the phone each time Trends opens (`Insights.kt`). Comparisons only use full months, recorded from start to end with at least half the usual number of entries, and need three of them. Regular payments, price changes and yearly bills go by the dates of the payments instead. "Usual" is the middle value of up to six earlier months, so one expensive month does not change it.

## Backup file

A zip with `ledger.json` (every table above except device settings, with a `schema_version`) and `receipts/<id>.webp`.
Restoring either adds to what is there, where the newer `updated_at` wins, or replaces everything. The state before a restore or an import is kept, so it can be undone.

With a password set, the zip is encrypted and the file ends in `.expenser` (`Sealed.kt`):

| Bytes | Content |
| --- | --- |
| 8 | `EXPNSR`, 0, 1 (format version) |
| 4 | PBKDF2 rounds, big-endian |
| 16 | Salt of the password |
| 16 | Salt of the file |
| rest | Chunks of 64 KB, each AES-256-GCM encrypted with a 16-byte tag |

- The password key is 32 bytes of PBKDF2-HMAC-SHA256 of the password (UTF-8, NFC). The file key is HMAC-SHA256 of `expenser file` and the file salt under the password key.
- The nonce of a chunk is 3 zero bytes, its number in 8 bytes (big-endian, from 0) and 1 for the last chunk or 0. The 44 header bytes are authenticated with every chunk, so a changed, cut or reordered file is refused.

Automatic backup runs once a day when something changed, through the system file picker. A folder keeps the last 5 backups; a single file, which can be in a cloud storage app, is replaced every time and keeps its name, with or without a password.

## Build

Requires JDK 17+ and the Android SDK (compile SDK 37.2).

```
./gradlew :shared:desktopTest                       # unit tests
./gradlew :shared:lintAndroidMain :androidApp:lintRelease      # includes a check for calls missing on Android 12
./gradlew :androidApp:assembleDebug                 # debug APK
```

The debug APK has the same app id as the released app but another signature. Android only installs it once the released app is removed, so make a backup first.

## Toolchain

Kotlin 2.5.0 · Compose Multiplatform 1.13.0 · Android Gradle Plugin 9.5.3 · Gradle 9.9.4 · SQLDelight 2.4.1 · SQLCipher 4.22.0

## Security and privacy

- All data stays on the phone, in the app's private storage. There is no account, no sync and no analytics. Backups go only where you put them.
- The database is encrypted with SQLCipher (AES-256). Its key is random, and is itself encrypted with a key in the Android Keystore that cannot leave the phone. Should a phone be unable to keep keys, the app still works and its settings say that the data is not encrypted.
- With a password set, backups are encrypted, and a second copy of the database key is kept encrypted with that password. Without one, backups are plain zip files. Reports are never encrypted. A forgotten password cannot be recovered.
- Data is excluded from Android's cloud backup. A direct phone-to-phone transfer when setting up a new phone copies the encrypted database, which the new phone can only open with the password. Set one before you change phones, or restore a backup file.
- The optional app lock (biometrics or screen lock) hides the app's screens, the app in the recent apps, and amounts in the widget and reminders.
- Receipt photos are re-encoded when added, which drops their location and other metadata. They come from the camera app or the system photo picker, so the app has no camera or storage permission.
- Reminders and automatic backup are off until switched on, and run on the phone.
- The network is only used for updates of the app itself. It downloads a manifest from GitHub and accepts it only if its ECDSA signature matches the public key built into the app. The manifest holds the size and SHA-256 of the APK, which are checked again while the file is handed to Android's installer. Android then only accepts a file signed with the same key as the installed app. Builds from a fork cannot push updates to existing installs.
- "Ask an AI" sends nothing by itself. It hands the text on the screen to the app you choose in Android's share menu, and that app's own rules apply from then on. Income, tags and photos are never in it, and e-transfers are added up without names where the wording of the bank shows what they are.
- New versions are looked for when you open the app, unless you switch that off. On an unmetered connection, such as most Wi-Fi, the file is downloaded too. Nothing is installed until you tap Install, and nothing about updates starts in the background. GitHub sees your IP address, but not the model of your phone.

To report a security issue, please open a GitHub security advisory on this repository rather than a public issue.

## Contributing

This is a small personal project. Bug reports and suggestions are welcome as issues. They are public, so never attach a real statement or backup: describe the layout with made-up names and amounts. Pull requests may not be reviewed quickly or merged, so please open an issue first for anything larger than a small fix.

## License

Apache License 2.0. See [LICENSE](LICENSE) and [NOTICE](NOTICE).
