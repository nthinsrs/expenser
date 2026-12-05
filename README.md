# Expenser

A simple expense and income tracker for Android and Windows, built with Kotlin and Compose Multiplatform.

## Modules

| Module | What it holds |
| --- | --- |
| `shared` | Domain logic (money math, month aggregation), SQLDelight database, and all Compose UI |
| `androidApp` | Android entry point (splash screen, edge-to-edge, predictive back) |
| `desktopApp` | Windows/JVM entry point |

## Data model

All synced tables carry `id` (UUID text), `updated_at` (UTC epoch ms) and `deleted` (tombstone).
Money is stored as integer cents; entry dates are local `YYYY-MM-DD`.

- `category`: name, parent (one level of sub-categories), kind, colour, icon, order, archived, monthly budget
- `entry`: amount, kind, category, description, date, optional recurring link
- `recurring`: schema only for now
- `setting`: key/value

## Month rules

- With no income recorded in a month, only spending and budgets are shown, never a balance.
- With income, the header shows Income, Spent and Left. Left turns amber below 10% of income and red only when negative.
- Sub-category totals roll up into their parent. Income never counts toward budgets.
- Budget bars turn amber at 80% and red when over.

## Build

Requires JDK 17+ and the Android SDK (compile SDK 37.2).

```
./gradlew :shared:desktopTest          # unit tests
./gradlew :androidApp:assembleDebug    # debug APK
./gradlew :desktopApp:run              # run on desktop
```

## Toolchain

Kotlin 2.5.0 · Compose Multiplatform 1.13.0 · Android Gradle Plugin 9.5.3 · Gradle 9.9.3 · SQLDelight 2.4.1
