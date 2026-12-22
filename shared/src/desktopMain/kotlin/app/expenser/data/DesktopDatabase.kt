package app.expenser.data

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.expenser.db.ExpenserDatabase
import java.io.File
import java.util.Properties

/** The user's application data folder (%APPDATA%\Expenser on Windows). */
fun desktopDataFolder(): File {
    val base = System.getenv("APPDATA")?.let(::File) ?: File(System.getProperty("user.home"), ".local/share")
    return File(base, "Expenser").apply { mkdirs() }
}

fun createDesktopDatabase(): ExpenserDatabase {
    val file = File(desktopDataFolder(), "expenser.db")
    return ExpenserDatabase(JdbcSqliteDriver("jdbc:sqlite:${file.absolutePath}", Properties(), ExpenserDatabase.Schema))
}
