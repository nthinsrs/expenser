package app.expenser.data

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.expenser.db.ExpenserDatabase
import app.expenser.domain.Entry
import app.expenser.domain.Kind
import app.expenser.domain.Seed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AutoBackupTest {
    private var clock = 1_000L

    private class Folder : BackupTarget {
        val files = sortedMapOf<String, ByteArray>()
        var fail = false
        var cutShort = false
        override val isFolder = true
        override suspend fun names() = files.keys.toList()
        override suspend fun write(name: String, write: suspend (FileOut) -> Unit) {
            if (fail) throw IOException("full")
            val data = ByteArrayOutputStream().also { write(it) }.toByteArray()
            files[name] = if (cutShort) data.copyOf(data.size / 2) else data
        }
        override suspend fun read(name: String) = files[name]?.let { data -> ReadableFile { ByteArrayInputStream(data) } }
        override suspend fun delete(name: String) { files.remove(name) }
    }

    private fun repo(): ExpenserRepository {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties(), ExpenserDatabase.Schema)
        return ExpenserRepository(ExpenserDatabase(driver), Dispatchers.Unconfined) { clock }.also { runBlocking { it.seedIfNeeded() } }
    }

    private suspend fun ExpenserRepository.add(n: Int) {
        clock++
        val id = "00000000-0000-4000-9000-" + n.toString().padStart(12, '0')
        saveEntry(Entry(id, 100, Kind.EXPENSE, Seed.idFor("groceries"), "", LocalDate(2026, 12, 1)))
    }

    private fun at(day: Int) = LocalDateTime(2026, 12, day, 9, 5, 7)

    @Test fun savesOnlyWhenSomethingChangedAndKeepsFive() = runBlocking {
        val repo = repo()
        val folder = Folder().apply { files["holiday.zip"] = ByteArray(1); files["expenser-backup-2026-01-01.zip"] = ByteArray(1) }
        repeat(7) { i ->
            repo.add(i)
            assertEquals(AutoBackup.Outcome.SAVED, AutoBackup.run(repo, folder, at(i + 1)))
            assertEquals(AutoBackup.Outcome.UNCHANGED, AutoBackup.run(repo, folder, at(i + 1)))
        }
        val own = folder.files.keys.filter { it.startsWith("expenser-auto") }
        assertEquals((3..7).map { "expenser-auto-2026-12-0$it-090507.zip" }, own)
        assertEquals(7, folder.files.size, "files of others stay")
        assertEquals("2026-12-07", repo.setting(ExpenserRepository.LAST_BACKUP_KEY))
        repo.putSetting(ExpenserRepository.OVERALL_BUDGET_KEY, "5000")
        clock++
        repo.putSetting(ExpenserRepository.OVERALL_BUDGET_KEY, "6000")
        assertEquals(AutoBackup.Outcome.SAVED, AutoBackup.run(repo, folder, at(8)), "the overall budget counts")
        repo.putSetting(ExpenserRepository.LOCK_KEY, "1")
        assertEquals(AutoBackup.Outcome.UNCHANGED, AutoBackup.run(repo, folder, at(9)), "settings of this phone do not")
    }

    @Test fun aWrongDateDoesNotCostTheNewBackup() = runBlocking {
        val repo = repo().apply { add(1) }
        val folder = Folder().apply { (1..5).forEach { files["expenser-auto-2027-12-0$it-090507.zip"] = ByteArray(1) } }
        (1..6).forEach { repo.add(it + 1); AutoBackup.run(repo, folder, at(it)) }
        assertEquals((2..6).map { "expenser-auto-2026-12-0$it-090507.zip" }, folder.files.keys.toList())
    }

    @Test fun olderEntriesFromABackupAreSavedToo() = runBlocking {
        val other = repo().apply { add(1) }.exportLedger()
        clock = 5_000
        val repo = repo().apply { add(2) }
        val folder = Folder()
        assertEquals(AutoBackup.Outcome.SAVED, AutoBackup.run(repo, folder, at(1)))
        repo.importLedger(other, RestoreMode.MERGE)
        assertEquals(AutoBackup.Outcome.SAVED, AutoBackup.run(repo, folder, at(2)), "their times are older than the last change")
        assertEquals(AutoBackup.Outcome.UNCHANGED, AutoBackup.run(repo, folder, at(3)))
        // The clock of the phone was put back.
        clock = 10
        repo.add(3)
        assertEquals(AutoBackup.Outcome.SAVED, AutoBackup.run(repo, folder, at(4)))
    }

    @Test fun aPasswordProtectsTheNextBackup() = runBlocking {
        val repo = repo().apply { add(1) }
        val folder = Folder()
        AutoBackup.run(repo, folder, at(1))
        val key = Sealed.keyFrom("correct horse", iterations = 1000)
        repo.putSetting(ExpenserRepository.PASSWORD_KEY, key.encode())
        assertEquals(AutoBackup.Outcome.SAVED, AutoBackup.run(repo, folder, at(2)))
        val file = folder.read("expenser-auto-2026-12-02-090507.expenser")!!

        suspend fun problem(remembered: BackupKey?, password: String?) =
            assertFailsWith<BackupException> { BackupFile.unlock(file, remembered, password) }.problem
        assertEquals(BackupProblem.UNREADABLE, assertFailsWith<BackupException> { BackupFile.inspect(file) }.problem)
        assertEquals(BackupProblem.WRONG_PASSWORD, problem(null, null))
        assertEquals(BackupProblem.WRONG_PASSWORD, problem(Sealed.keyFrom("other", iterations = 1000), null))
        assertEquals(BackupProblem.WRONG_PASSWORD, problem(key, "wrong horse"))

        val other = repo()
        assertEquals(1, BackupFile.restore(other, BackupFile.unlock(file, null, "correct horse"), RestoreMode.MERGE).entries)
        assertEquals(1, BackupFile.inspect(BackupFile.unlock(file, key)).entryCount)
        assertNull(other.setting(ExpenserRepository.PASSWORD_KEY), "the key itself is not in the backup")
    }

    @Test fun aFailureIsReportedAndKeepsTheOldFiles() = runBlocking {
        val repo = repo().apply { add(1) }
        val folder = Folder()
        AutoBackup.run(repo, folder, at(1))
        repo.add(2)
        folder.fail = true
        assertEquals(AutoBackup.Outcome.FAILED, AutoBackup.run(repo, folder, at(2)))
        folder.fail = false
        folder.cutShort = true
        assertEquals(AutoBackup.Outcome.FAILED, AutoBackup.run(repo, folder, at(3)))
        assertEquals("1", repo.setting(ExpenserRepository.AUTO_FAILED_KEY))
        assertEquals("2026-12-01", repo.setting(ExpenserRepository.LAST_BACKUP_KEY))
        assertTrue("expenser-auto-2026-12-01-090507.zip" in folder.files)
        repo.putSetting(ExpenserRepository.AUTO_TARGET_KEY, "somewhere")
        assertEquals(BackupAdvice.AUTO_FAILED, repo.backupAdvice(LocalDate(2026, 12, 3)).first())
        folder.cutShort = false
        assertEquals(AutoBackup.Outcome.SAVED, AutoBackup.run(repo, folder, at(4)), "still due")
        assertNull(repo.backupAdvice(LocalDate(2026, 12, 4)).first())
    }

    @Test fun adviceComesWhenItHelps() {
        val today = LocalDate(2026, 12, 22)
        fun advice(entries: Int, last: String? = null, dismissed: String? = null, automatic: Boolean = false, failed: Boolean = false) =
            BackupAdvice.of(entries, last, dismissed, automatic, failed, today)
        assertNull(advice(0))
        assertNull(advice(9))
        assertEquals(BackupAdvice.NEVER, advice(10))
        assertNull(advice(10, dismissed = "2026-11-23"))
        assertEquals(BackupAdvice.NEVER, advice(10, dismissed = "2026-11-22"))
        assertNull(advice(10, last = "2026-11-22"))
        assertEquals(BackupAdvice.OLD, advice(10, last = "2026-11-21"))
        assertNull(advice(10, automatic = true))
        assertNull(advice(10, last = "2026-11-21", failed = true, dismissed = "2026-12-01"), "a failure of a backup that is off now")
        assertEquals(BackupAdvice.AUTO_FAILED, advice(1, automatic = true, failed = true, dismissed = "2026-12-21"))
    }
}
