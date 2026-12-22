package app.expenser.data

/** A byte stream being written or read; the java.io streams on both targets. */
expect abstract class FileOut
expect abstract class FileIn

expect fun FileOut.writeAll(data: ByteArray)

/** A file that can be read more than once: first to describe it, then to restore it. */
fun interface ReadableFile {
    fun open(): FileIn
}

/** The whole file, or null when it is larger than [limit] bytes. */
expect fun ReadableFile.readAll(limit: Int): ByteArray?

/**
 * A backup is a zip file with "ledger.json" first, then the photos as "receipts/<id>.webp".
 * Reading never uses the names in the archive as paths on disk.
 */
expect object BackupFile {
    /** With a [key] the backup is encrypted; see Sealed for the format. */
    suspend fun write(repository: ExpenserRepository, out: FileOut, key: BackupKey? = null)

    suspend fun keyFrom(password: String): BackupKey

    /**
     * Returns [file] as it is when it is not encrypted, or a view on it that decrypts while reading. Tries [password]
     * if there is one, otherwise the key [remembered] on this device. Throws WRONG_PASSWORD when that does not fit.
     */
    suspend fun unlock(file: ReadableFile, remembered: BackupKey?, password: String? = null): ReadableFile

    /** Reads and checks the ledger only. Throws [BackupException]. */
    suspend fun inspect(file: ReadableFile): Ledger

    /** Restores in one transaction: if anything fails, nothing changes. Throws [BackupException]. */
    suspend fun restore(repository: ExpenserRepository, file: ReadableFile, mode: RestoreMode): RestoreResult
}
