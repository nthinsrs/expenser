package app.expenser.data

import android.content.Context
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import app.expenser.db.ExpenserDatabase

fun createAndroidDatabase(context: Context): ExpenserDatabase =
    ExpenserDatabase(AndroidSqliteDriver(ExpenserDatabase.Schema, context.applicationContext, "expenser.db"))
