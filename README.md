# Expenser

A simple expense and income tracker for Android, built with Kotlin and Compose Multiplatform.

The code also runs on the desktop, which is used for development and tests. Version 0.2.0 was the last Windows release.

## What it does

- Expenses and income in a few taps, with a calculator keypad, categories and sub-categories, recurring entries and monthly budgets.
- Trends: 6 or 12 months of spending, overall or for one category, and what changed since the month before.
- Reports for a month, a year or any dates, as PDF or CSV.
- Receipt photos on entries.
- Backup to a file, and restore on the same or another device.
- On Android: a home-screen widget, app shortcuts, and optional reminders for budgets and recurring entries.
- French and English, light and dark.

## Modules

| Module | What it holds |
| --- | --- |
| `shared` | Domain logic (money math, month aggregation), SQLDelight database, and all Compose UI |
| `androidApp` | Android entry point (splash screen, edge-to-edge, predictive back), widget and reminders |
| `desktopApp` | Desktop entry point, for development only |

## Data model

All synced tables carry `id` (UUID text), `updated_at` (UTC epoch ms) and `deleted` (tombstone).
Money is stored as integer cents; entry dates are local `YYYY-MM-DD`.

- `category`: name, parent (one level of sub-categories), kind, colour, icon, order, archived, monthly budget
- `entry`: amount, kind, category, description, date, optional recurring link
- `recurring`: amount, kind, category, repeat rule (weekly, monthly or yearly with an interval), start and end dates, paused
- `receipt`: entry link and a WebP photo of at most 500 KB, usually about 100 KB
- `setting`: key/value

## Month rules

- With no income recorded in a month, only spending and budgets are shown, never a balance.
- With income, the header shows Income, Spent and Left. Left turns amber below 10% of income and red only when negative.
- Sub-category totals roll up into their parent. Income never counts toward budgets.
- Budget bars turn amber at 80% and red when over.

## Backup file

A zip with `ledger.json` (every table above except device settings, with a `schema_version`) and `receipts/<id>.webp`.
Restoring either adds to what is there, where the newer `updated_at` wins, or replaces everything. The state before a restore is kept, so it can be undone.

## Build

Requires JDK 17+ and the Android SDK (compile SDK 37.2).

```
./gradlew :shared:desktopTest          # unit tests
./gradlew :androidApp:assembleDebug    # debug APK
./gradlew :desktopApp:run              # run on desktop, without a phone or emulator
```

## Toolchain

Kotlin 2.5.0 · Compose Multiplatform 1.13.0 · Android Gradle Plugin 9.5.3 · Gradle 9.9.3 · SQLDelight 2.4.1

## Security and privacy

- All data stays on the device in a local SQLite database: the app's private storage on Android, `%APPDATA%\Expenser` on Windows. There is no account, no sync and no analytics.
- The database, backups and reports are not encrypted. The optional app lock (biometrics or screen lock on Android, Windows Hello on Windows) only hides the app's screens; it does not protect the database file from someone with access to the device or user account. On Android it also hides the app in the recent apps, and amounts in the widget and reminders.
- On Android, data is excluded from cloud backups. A direct device-to-device transfer when setting up a new phone still copies it. Use Back up in the settings to keep your own copy.
- Receipt photos are re-encoded when added, which drops their location and other metadata. They come from the camera app or the system photo picker, so the app has no camera or storage permission.
- Reminders are off until switched on, and are worked out on the device.
- The only network access is the optional update check, which downloads a manifest from GitHub and accepts it only if its ECDSA signature matches the public key built into the app. Builds from a fork cannot push updates to existing installs.

To report a security issue, please open a GitHub security advisory on this repository rather than a public issue.

## Contributing

This is a small personal project. Bug reports and suggestions are welcome as issues. Pull requests may not be reviewed quickly or merged, so please open an issue first for anything larger than a small fix.

## License

Apache License 2.0. See [LICENSE](LICENSE) and [NOTICE](NOTICE).
