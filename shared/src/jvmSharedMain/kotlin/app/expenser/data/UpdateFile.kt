package app.expenser.data

import app.expenser.domain.UpdateInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.DigestInputStream
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

private object Nowhere : OutputStream() {
    override fun write(b: Int) = Unit
    override fun write(b: ByteArray, off: Int, len: Int) = Unit
}

/** The downloaded file of a new version, in a private folder of its own. */
class UpdateFile(private val folder: File) {
    fun of(info: UpdateInfo) = File(folder, "${info.sha256}.apk")

    /** Checks the content every time: it is about to be installed. */
    suspend fun has(info: UpdateInfo): Boolean = withContext(Dispatchers.IO) {
        val file = of(info)
        file.length() == info.size && runCatching { copy(info, Nowhere) }.getOrDefault(false)
    }

    /** Hands the file on. False when what was written is not what [info] announces; then it must not be used. */
    fun copy(info: UpdateInfo, out: OutputStream): Boolean {
        val digest = MessageDigest.getInstance("SHA-256")
        DigestInputStream(of(info).inputStream(), digest).use { it.copyTo(out, 64 * 1024) }
        return digest.digest().toHexString() == info.sha256
    }

    suspend fun download(info: UpdateInfo, onProgress: (Int) -> Unit): Boolean = withContext(Dispatchers.IO) {
        try {
            val conn = URL(info.apkUrl).openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = 15_000
                conn.readTimeout = 30_000
                conn.useCaches = false
                conn.responseCode == 200 && conn.url.protocol.equals("https", ignoreCase = true) &&
                    conn.inputStream.use { store(info, it, onProgress) }
            } finally {
                conn.disconnect()
            }
        } catch (_: java.io.IOException) {
            false
        }
    }

    /** Keeps [input] only when it has the announced size and content. */
    internal suspend fun store(info: UpdateInfo, input: InputStream, onProgress: (Int) -> Unit): Boolean {
        clear()
        folder.mkdirs()
        val part = File(folder, "part")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            var shown = -1
            part.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    coroutineContext.ensureActive()
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    if (total > info.size) return false
                    out.write(buffer, 0, n)
                    digest.update(buffer, 0, n)
                    val percent = (total * 100 / info.size).toInt()
                    if (percent != shown) onProgress(percent)
                    shown = percent
                }
            }
            return total == info.size && digest.digest().toHexString() == info.sha256 && part.renameTo(of(info))
        } finally {
            part.delete()
        }
    }

    fun clear() {
        folder.listFiles()?.forEach { it.delete() }
    }
}
