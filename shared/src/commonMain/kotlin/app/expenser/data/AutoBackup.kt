package app.expenser.data

import kotlinx.coroutines.CancellationException
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.daysUntil

/** The place the owner picked for automatic backups: a folder, or one file that is replaced every time. */
interface BackupTarget {
    /** False for a single file, where [write] replaces the previous backup and there is nothing to clean up. */
    val isFolder: Boolean
    suspend fun names(): List<String>

    /** Throws when the file could not be written completely. */
    suspend fun write(name: String, write: suspend (FileOut) -> Unit)

    /** Null when there is no such file. */
    suspend fun read(name: String): ReadableFile?
    suspend fun delete(name: String)
}

object AutoBackup {
    enum class Outcome { SAVED, UNCHANGED, FAILED }

    private const val KEEP = 5
    private val OWN_NAME = Regex("""expenser-auto-\d{4}-\d{2}-\d{2}-\d{6}\.(zip|expenser)""")

    fun extension(protected: Boolean): String = if (protected) "expenser" else "zip"

    /** Writes a backup if anything changed since the last one, and keeps the newest [KEEP] of its own files. */
    suspend fun run(repository: ExpenserRepository, target: BackupTarget, now: LocalDateTime, always: Boolean = false): Outcome {
        val state = repository.backupState()
        if (!always && state == repository.setting(ExpenserRepository.AUTO_STATE_KEY)) return Outcome.UNCHANGED
        val key = BackupKey.decode(repository.setting(ExpenserRepository.PASSWORD_KEY))
        val name = "expenser-auto-${now.date}-" + listOf(now.hour, now.minute, now.second).joinToString("") { it.toString().padStart(2, '0') } +
            "." + extension(key != null)
        try {
            target.write(name) { BackupFile.write(repository, it, key) }
            // What counts is that it can be read again.
            BackupFile.inspect(BackupFile.unlock(checkNotNull(target.read(name)), key))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            repository.putSetting(ExpenserRepository.AUTO_FAILED_KEY, "1")
            return Outcome.FAILED
        }
        repository.putSetting(ExpenserRepository.AUTO_STATE_KEY, state)
        repository.putSetting(ExpenserRepository.AUTO_FAILED_KEY, "0")
        repository.putSetting(ExpenserRepository.LAST_BACKUP_KEY, now.date.toString())
        // The date and time in the name sort by age. A file that cannot be deleted is no reason to report a failure.
        runCatching { target.names().filter(OWN_NAME::matches).sortedDescending().drop(KEEP).forEach { target.delete(it) } }
        return Outcome.SAVED
    }
}

/** What the month screen says about backups, at most one thing at a time. */
enum class BackupAdvice {
    AUTO_FAILED, OLD, NEVER,

    /** Nothing here yet: maybe there is a backup from another phone. */
    RESTORE;

    companion object {
        private const val ENTRIES = 10
        private const val DAYS = 30

        fun of(entries: Int, lastBackup: String?, dismissed: String?, automatic: Boolean, autoFailed: Boolean, today: LocalDate): BackupAdvice? {
            val dismissedOn = date(dismissed)
            if (automatic && autoFailed) return AUTO_FAILED.takeIf { dismissedOn != today }
            if (dismissedOn != null && dismissedOn.daysUntil(today) < DAYS) return null
            if (entries == 0) return RESTORE
            if (automatic || entries < ENTRIES) return null
            val last = date(lastBackup) ?: return NEVER
            return OLD.takeIf { last.daysUntil(today) > DAYS }
        }

        private fun date(text: String?): LocalDate? = text?.let(LocalDate.Formats.ISO::parseOrNull)
    }
}
