package app.expenser.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PushbackInputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

actual typealias FileOut = OutputStream
actual typealias FileIn = InputStream

actual fun FileOut.writeAll(data: ByteArray) = write(data)

actual fun ReadableFile.readStart(size: Int): ByteArray = open().use { input ->
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    while (out.size() < size) {
        val n = input.read(buffer, 0, minOf(buffer.size, size - out.size()))
        if (n < 0) break
        out.write(buffer, 0, n)
    }
    out.toByteArray()
}

actual object BackupFile {
    private const val LEDGER = "ledger.json"
    private const val MAX_LEDGER_BYTES = 128 * 1024 * 1024
    private val receiptName = Regex("receipts/([0-9a-f-]{36})\\.webp")

    actual suspend fun write(repository: ExpenserRepository, out: FileOut, key: BackupKey?) = withContext(Dispatchers.IO) {
        if (key == null) writeZip(repository, out) else Sealed.writer(out, key).use { writeZip(repository, it) }
    }

    actual suspend fun keyFrom(password: String): BackupKey = withContext(Dispatchers.Default) { Sealed.keyFrom(password) }

    actual suspend fun unlock(file: ReadableFile, remembered: BackupKey?, password: String?): ReadableFile = withContext(Dispatchers.IO) {
        reading {
            if (!file.open().use { Sealed.isSealed(PushbackInputStream(it, 8)) }) return@withContext file
            lateinit var key: BackupKey
            file.open().use { input ->
                Sealed.reader(input) { salt, iterations ->
                    key = if (password != null) Sealed.keyFrom(password, salt, iterations)
                    else remembered?.takeIf { it.iterations == iterations && it.salt.contentEquals(salt) }
                        ?: throw BackupException(BackupProblem.WRONG_PASSWORD)
                    key
                }
            }
            ReadableFile { Sealed.reader(file.open()) { _, _ -> key } }
        }
    }

    private suspend fun writeZip(repository: ExpenserRepository, out: OutputStream) {
        val ledger = repository.exportLedger()
        val zip = ZipOutputStream(out.buffered())
        zip.putNextEntry(ZipEntry(LEDGER))
        zip.write(ledger.encode().encodeToByteArray())
        zip.closeEntry()
        // Photos are already compressed.
        zip.setLevel(Deflater.NO_COMPRESSION)
        ledger.receipts.filter { !it.deleted }.forEach { receipt ->
            val data = repository.receiptData(receipt.id) ?: return@forEach
            zip.putNextEntry(ZipEntry("receipts/${receipt.id}.webp"))
            zip.write(data)
            zip.closeEntry()
        }
        zip.finish()
        zip.flush()
    }

    actual suspend fun inspect(file: ReadableFile): Ledger = withContext(Dispatchers.IO) {
        reading { file.open().use { readLedger(ZipInputStream(it.buffered())) } }
    }

    actual suspend fun restore(repository: ExpenserRepository, file: ReadableFile, mode: RestoreMode): RestoreResult =
        withContext(Dispatchers.IO) {
            reading {
                file.open().use { input ->
                    val zip = ZipInputStream(input.buffered())
                    val ledger = readLedger(zip)
                    repository.importLedger(ledger, mode) { nextReceipt(zip) }
                }
            }
        }

    /** A file that is not a zip, or a cut-off one, is reported as unreadable. */
    private inline fun <T> reading(block: () -> T): T = try {
        block()
    } catch (_: IOException) {
        throw BackupException(BackupProblem.UNREADABLE)
    } catch (_: IllegalArgumentException) {
        // ZipInputStream reports badly encoded names this way.
        throw BackupException(BackupProblem.UNREADABLE)
    } catch (_: OutOfMemoryError) {
        // A small file can unpack to more than this phone holds.
        throw BackupException(BackupProblem.UNREADABLE)
    }

    private fun readLedger(zip: ZipInputStream): Ledger {
        val first = zip.nextEntry
        if (first?.name != LEDGER) throw BackupException(BackupProblem.UNREADABLE)
        return Ledger.decode(zip.readAtMost(MAX_LEDGER_BYTES).decodeToString())
    }

    private fun nextReceipt(zip: ZipInputStream): Pair<String, ByteArray>? {
        while (true) {
            val entry = zip.nextEntry ?: return null
            val id = receiptName.matchEntire(entry.name)?.groupValues?.get(1) ?: continue
            val data = zip.readAtMost(ReceiptImage.MAX_BYTES)
            if (!ReceiptImage.isWebp(data)) throw BackupException(BackupProblem.UNREADABLE)
            return id to data
        }
    }

    /** Stops at [limit], so a tiny file that unpacks to gigabytes cannot fill the memory. */
    private fun InputStream.readAtMost(limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = read(buffer)
            if (n < 0) return out.toByteArray()
            if (out.size() + n > limit) throw BackupException(BackupProblem.UNREADABLE)
            out.write(buffer, 0, n)
        }
    }
}
