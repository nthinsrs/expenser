package app.expenser.data

import kotlin.io.encoding.Base64

/**
 * The key a password turned into, with what is needed to get the same key from the password again.
 * It is remembered in the encrypted database, so that backups can be made without typing the password.
 */
class BackupKey(val key: ByteArray, val salt: ByteArray, val iterations: Int) {
    fun encode(): String = listOf(Base64.encode(key), Base64.encode(salt), iterations.toString()).joinToString(" ")

    companion object {
        const val KEY_BYTES = 32
        const val SALT_BYTES = 16

        /** The OWASP recommendation for PBKDF2 with HMAC-SHA256. */
        const val ITERATIONS = 600_000

        fun decode(text: String?): BackupKey? {
            val parts = text?.split(' ')?.takeIf { it.size == 3 } ?: return null
            return runCatching { BackupKey(Base64.decode(parts[0]), Base64.decode(parts[1]), parts[2].toInt()) }.getOrNull()
        }
    }
}
