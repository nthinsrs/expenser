package app.expenser.data

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PushbackInputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.text.Normalizer
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * An encrypted file: a header, then chunks of 64 KB, each encrypted with AES-256-GCM.
 *
 * Header: "EXPNSR", a zero byte, the version (1), the PBKDF2 iterations (4 bytes), the password salt (16) and a
 * random file salt (16). Every file gets its own key, HMAC-SHA256(key, file salt), so counting the chunks is
 * enough to never use a nonce twice. The nonce also says which chunk is the last one: a file that was cut
 * short, reordered or changed in any way is refused.
 */
object Sealed {
    private val MAGIC = "EXPNSR".encodeToByteArray() + byteArrayOf(0, 1)
    private const val HEADER = 8 + 4 + BackupKey.SALT_BYTES + BackupKey.SALT_BYTES
    private const val CHUNK = 64 * 1024
    private const val TAG = 16

    /** More than any version wrote; stops a crafted file from keeping the phone busy for hours. */
    private const val MAX_ITERATIONS = 10_000_000

    fun random(size: Int): ByteArray = ByteArray(size).also { SecureRandom().nextBytes(it) }

    fun keyFrom(
        password: String,
        salt: ByteArray = random(BackupKey.SALT_BYTES),
        iterations: Int = BackupKey.ITERATIONS,
    ): BackupKey {
        // Keyboards differ in how they write accented letters.
        val chars = Normalizer.normalize(password, Normalizer.Form.NFC).toCharArray()
        val spec = PBEKeySpec(chars, salt, iterations, BackupKey.KEY_BYTES * 8)
        return BackupKey(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, salt, iterations)
    }

    /** Closing the result writes the last chunk and closes [out]. */
    fun writer(out: OutputStream, key: BackupKey): OutputStream {
        val header = ByteBuffer.allocate(HEADER).put(MAGIC).putInt(key.iterations).put(key.salt).put(random(BackupKey.SALT_BYTES)).array()
        out.write(header)
        return Writer(out, Chunks(Cipher.ENCRYPT_MODE, key.key, header))
    }

    /** Whether [input] starts like an encrypted file. The bytes read stay available. */
    fun isSealed(input: PushbackInputStream): Boolean {
        val start = input.readUpTo(MAGIC.size)
        input.unread(start)
        // The version is left out: a later one should be reported as such.
        return start.size == MAGIC.size && (0 until MAGIC.size - 1).all { start[it] == MAGIC[it] }
    }

    /**
     * Reads what [writer] wrote. [keyFor] gets the salt and the iterations of the file.
     * Throws [BackupException] with WRONG_PASSWORD when not even the first chunk can be opened.
     */
    fun reader(input: InputStream, keyFor: (salt: ByteArray, iterations: Int) -> BackupKey): InputStream {
        val header = input.readUpTo(HEADER)
        if (header.size < HEADER) throw BackupException(BackupProblem.UNREADABLE)
        if (header[MAGIC.size - 1] > MAGIC.last()) throw BackupException(BackupProblem.NEWER_VERSION)
        val iterations = ByteBuffer.wrap(header, MAGIC.size, 4).getInt()
        if (iterations !in 0..MAX_ITERATIONS) throw BackupException(BackupProblem.UNREADABLE)
        val key = keyFor(header.copyOfRange(12, 12 + BackupKey.SALT_BYTES), iterations)
        val reader = Reader(PushbackInputStream(input, 1), Chunks(Cipher.DECRYPT_MODE, key.key, header))
        try {
            reader.fill()
        } catch (_: IOException) {
            throw BackupException(BackupProblem.WRONG_PASSWORD)
        }
        return reader
    }

    private class Chunks(private val mode: Int, key: ByteArray, private val header: ByteArray) {
        private val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        private val fileKey = Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(key, "HmacSHA256"))
            update("expenser file".encodeToByteArray())
            SecretKeySpec(doFinal(header.copyOfRange(HEADER - BackupKey.SALT_BYTES, HEADER)), "AES")
        }
        private var count = 0L

        fun next(data: ByteArray, size: Int, last: Boolean): ByteArray {
            val nonce = ByteBuffer.allocate(12).put(byteArrayOf(0, 0, 0)).putLong(count++).put(if (last) 1 else 0).array()
            cipher.init(mode, fileKey, GCMParameterSpec(TAG * 8, nonce))
            cipher.updateAAD(header)
            return cipher.doFinal(data, 0, size)
        }
    }

    private class Writer(private val out: OutputStream, private val chunks: Chunks) : OutputStream() {
        private val buffer = ByteArray(CHUNK)
        private var size = 0
        private var closed = false

        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        override fun write(b: ByteArray, off: Int, len: Int) {
            var from = off
            while (from < off + len) {
                // A full chunk waits until more data shows that it is not the last one.
                if (size == CHUNK) emit(last = false)
                val n = minOf(CHUNK - size, off + len - from)
                b.copyInto(buffer, size, from, from + n)
                size += n
                from += n
            }
        }

        private fun emit(last: Boolean) {
            out.write(chunks.next(buffer, size, last))
            size = 0
        }

        override fun close() {
            if (closed) return
            closed = true
            out.use { emit(last = true) }
        }
    }

    private class Reader(private val input: PushbackInputStream, private val chunks: Chunks) : InputStream() {
        private var data = ByteArray(0)
        private var at = 0
        private var ended = false

        fun fill() {
            val sealed = input.readUpTo(CHUNK + TAG)
            val next = input.read()
            if (next >= 0) input.unread(next)
            ended = next < 0
            data = try {
                chunks.next(sealed, sealed.size, ended)
            } catch (e: GeneralSecurityException) {
                throw IOException(e)
            }
            at = 0
        }

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            while (at == data.size) {
                if (ended) return -1
                fill()
            }
            val n = minOf(len, data.size - at)
            data.copyInto(b, off, at, at + n)
            at += n
            return n
        }

        override fun close() = input.close()
    }

    private fun InputStream.readUpTo(size: Int): ByteArray {
        val out = ByteArrayOutputStream(size)
        val buffer = ByteArray(minOf(size, 16 * 1024))
        while (out.size() < size) {
            val n = read(buffer, 0, minOf(buffer.size, size - out.size()))
            if (n < 0) break
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }
}
