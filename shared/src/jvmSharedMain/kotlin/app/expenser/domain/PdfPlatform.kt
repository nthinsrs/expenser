package app.expenser.domain

import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.DataFormatException
import java.util.zip.Inflater
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

internal actual fun inflate(data: ByteArray, from: Int, length: Int, max: Int): ByteArray {
    // Without the two bytes in front, which would ask for the checksum at the end. Other readers do not look at that either.
    val start = if (length > 2 && data[from].toInt() and 0x0F == 8 && ((data[from].toInt() and 0xFF) * 256 + (data[from + 1].toInt() and 0xFF)) % 31 == 0) 2 else 0
    val inflater = Inflater(true)
    try {
        inflater.setInput(data, from + start, length - start)
        val out = ByteArrayOutputStream(minOf(length.toLong() * 3, max.toLong()).toInt() + 64)
        // Small, because damage takes what is in it.
        val buffer = ByteArray(1024)
        while (!inflater.finished()) {
            val n = try { inflater.inflate(buffer) } catch (_: DataFormatException) { break }
            if (n == 0) break
            out.write(buffer, 0, n)
            if (out.size() > max) throw PdfTooLargeException()
        }
        return out.toByteArray()
    } finally {
        inflater.end()
    }
}

internal actual fun digest(algorithm: String, data: ByteArray): ByteArray = MessageDigest.getInstance(algorithm).digest(data)

internal actual fun aes(key: ByteArray, iv: ByteArray, data: ByteArray, from: Int, length: Int, isEncrypting: Boolean): ByteArray {
    val cipher = Cipher.getInstance("AES/CBC/NoPadding")
    cipher.init(if (isEncrypting) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
    return cipher.doFinal(data, from, length)
}
