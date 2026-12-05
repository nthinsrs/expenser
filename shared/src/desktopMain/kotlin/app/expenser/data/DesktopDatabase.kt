package app.expenser.data

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.expenser.db.ExpenserDatabase
import java.io.File
import java.util.Properties

/** Stores the database in the user's application data folder (%APPDATA%\Expenser on Windows). */
fun createDesktopDatabase(): ExpenserDatabase {
    val base = System.getenv("APPDATA")?.let(::File) ?: File(System.getProperty("user.home"), ".local/share")
    val dir = File(base, "Expenser").apply { mkdirs() }
    val driver = JdbcSqliteDriver("jdbc:sqlite:${File(dir, "expenser.db").absolutePath}", Properties(), ExpenserDatabase.Schema)
    return ExpenserDatabase(driver)
}
