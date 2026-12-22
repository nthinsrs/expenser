package app.expenser.data

/** A byte stream being written or read; the java.io streams on both targets. */
expect abstract class FileOut
expect abstract class FileIn

expect fun FileOut.writeAll(data: ByteArray)

/** A file that can be read more than once: first to describe it, then to restore it. */
fun interface ReadableFile {
    fun open(): FileIn
}

/**
 * A backup is a zip file with "ledger.json" first, then the photos as "receipts/<id>.webp".
 * Reading never uses the names in the archive as paths on disk.
 */
expect object BackupFile {
    suspend fun write(repository: ExpenserRepository, out: FileOut)

    /** Reads and checks the ledger only. Throws [BackupException]. */
    suspend fun inspect(file: ReadableFile): Ledger

    /** Restores in one transaction: if anything fails, nothing changes. Throws [BackupException]. */
    suspend fun restore(repository: ExpenserRepository, file: ReadableFile, mode: RestoreMode): RestoreResult
}
