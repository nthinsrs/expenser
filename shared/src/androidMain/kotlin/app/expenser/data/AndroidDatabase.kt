package app.expenser.data

import android.content.Context
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import app.expenser.db.ExpenserDatabase

/** One database connection for the whole process, so the app, the widget and the reminders see each other's changes. */
object AndroidData {
    private var repository: ExpenserRepository? = null

    @Synchronized
    fun repository(context: Context): ExpenserRepository = repository ?: ExpenserRepository(
        ExpenserDatabase(AndroidSqliteDriver(ExpenserDatabase.Schema, context.applicationContext, "expenser.db")),
    ).also { repository = it }
}
