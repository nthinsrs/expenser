package app.expenser.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

    /**
     * All but the newest [KEEP] of the own files among [names], the one just [written] being the newest. Their names sort by
     * age, but one from a later day was made while the phone had the wrong date.
     */
    internal fun tooMany(names: List<String>, written: String): List<String> = (names - written).filter(OWN_NAME::matches)
        .sortedWith(compareByDescending<String> { it < written }.thenByDescending { it }).drop(KEEP - 1)

    /** One backup at a time. Installing an update ends the app, so that waits for it, too. */
    val running = Mutex()

    /** Writes a backup if anything changed since the last one, and keeps the newest [KEEP] of its own files. */
    suspend fun run(repository: ExpenserRepository, target: BackupTarget, now: LocalDateTime, always: Boolean = false): Outcome =
        running.withLock { runNow(repository, target, now, always) }

    private suspend fun runNow(repository: ExpenserRepository, target: BackupTarget, now: LocalDateTime, always: Boolean): Outcome {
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
            // This fails, too, when the phone is full.
            runCatching { repository.putSetting(ExpenserRepository.AUTO_FAILED_KEY, "1") }
            return Outcome.FAILED
        }
        repository.putSetting(ExpenserRepository.AUTO_STATE_KEY, state)
        repository.putSetting(ExpenserRepository.AUTO_FAILED_KEY, "0")
        repository.putSetting(ExpenserRepository.LAST_BACKUP_KEY, now.date.toString())
        // A file that cannot be deleted is no reason to report a failure.
        runCatching { tooMany(target.names(), name).forEach { target.delete(it) } }
        return Outcome.SAVED
    }
}

/** What the month screen says about backups, at most one thing at a time. */
enum class BackupAdvice {
    AUTO_FAILED, OLD, NEVER;

    companion object {
        /** The query behind it stops counting there. */
        private const val ENTRIES = 10
        private const val DAYS = 30

        fun of(entries: Int, lastBackup: String?, dismissed: String?, automatic: Boolean, autoFailed: Boolean, today: LocalDate): BackupAdvice? {
            val dismissedOn = date(dismissed)
            if (automatic && autoFailed) return AUTO_FAILED.takeIf { dismissedOn != today }
            if (dismissedOn != null && dismissedOn.daysUntil(today) < DAYS) return null
            if (automatic || entries < ENTRIES) return null
            val last = date(lastBackup) ?: return NEVER
            return OLD.takeIf { last.daysUntil(today) > DAYS }
        }

        private fun date(text: String?): LocalDate? = text?.let(LocalDate.Formats.ISO::parseOrNull)
    }
}
