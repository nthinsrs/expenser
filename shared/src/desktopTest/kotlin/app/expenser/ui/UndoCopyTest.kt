package app.expenser.ui

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.expenser.data.BackupFile
import app.expenser.data.BackupKey
import app.expenser.data.ExpenserRepository
import app.expenser.data.FileOut
import app.expenser.data.ReadableFile
import app.expenser.db.ExpenserDatabase
import app.expenser.domain.Entry
import app.expenser.domain.Kind
import app.expenser.domain.Seed
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

/** The copy that takes back a restore or an import. */
class UndoCopyTest {
    private val repository = ExpenserRepository(
        ExpenserDatabase(JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties(), ExpenserDatabase.Schema)), Dispatchers.Unconfined,
    ).also { runBlocking { it.seedIfNeeded() } }

    private class Files(var isFull: Boolean = false) : FileAccess {
        val stored = HashMap<String, ByteArray>()
        override suspend fun writePrivate(name: String, write: suspend (FileOut) -> Unit) {
            if (isFull) throw IOException("No space left")
            stored[name] = ByteArrayOutputStream().also { write(it) }.toByteArray()
        }
        override suspend fun readPrivate(name: String) = stored[name]?.let { ReadableFile { ByteArrayInputStream(it) } }
        override suspend fun deletePrivate(name: String) { stored -= name }
        override suspend fun movePrivate(from: String, to: String) { stored.remove(from)?.let { stored[to] = it } }
        override suspend fun save(suggestedName: String, mimeType: String, onSaved: suspend () -> Unit, write: suspend (FileOut) -> Unit) = SaveResult.CANCELLED
        override suspend fun open(mimeTypes: List<String>): ReadableFile? = null
        override suspend fun setDatabasePassword(key: BackupKey?) = Unit
        override val automatic: AutomaticBackupAccess get() = error("Not needed")
    }

    private fun add(id: String) = runBlocking { repository.saveEntry(Entry("00000000-0000-4000-9000-00000000000$id", 100, Kind.EXPENSE, Seed.idFor("health"), id, today())) }
    private fun Files.entries() = runBlocking { readPrivate(BEFORE_RESTORE)?.let { file -> BackupFile.inspect(file).entries.map { it.description } } }

    @Test fun aChangeThatFailsLeavesTheCopyFromBefore() = runBlocking {
        val files = Files()
        add("a")
        files.withUndo(repository) { add("b") }
        assertEquals(listOf("a"), files.entries())

        assertFailsWith<IOException> { files.withUndo(repository) { throw IOException("Damaged file") } }
        assertEquals(listOf("a"), files.entries())

        files.isFull = true
        assertFailsWith<IOException> { files.withUndo(repository) { error("Never without a copy") } }
        assertEquals(listOf("a"), files.entries())

        files.isFull = false
        files.withUndo(repository) { add("c") }
        assertEquals(listOf("a", "b"), files.entries()?.sorted())
        assertEquals(setOf(BEFORE_RESTORE), files.stored.keys)
    }

    @Test fun theFirstOneThatFailsLeavesNothing() = runBlocking {
        val files = Files()
        assertFailsWith<IOException> { files.withUndo(repository) { throw IOException("Damaged file") } }
        assertEquals(emptySet(), files.stored.keys)
    }
}
