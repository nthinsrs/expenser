package app.expenser.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The random key of the database, kept in two forms:
 * - encrypted with a key that lives in the Android Keystore and cannot be taken out of the phone. This one is
 *   used every day, and never leaves the phone;
 * - encrypted with the owner's password, if one is set. This one moves to a new phone along with the database,
 *   and also helps when the Keystore loses its key.
 */
internal class DatabaseKey(context: Context) {
    private val file = File(context.noBackupFilesDir, "database.key")
    private val recovery = File(context.filesDir, "database.recovery")

    val canRecover: Boolean get() = recovery.exists()

    /** Throws when the key cannot be decrypted, for example because the Keystore lost its part. */
    fun load(): ByteArray {
        val stored = file.readBytes()
        val cipher = Cipher.getInstance(CIPHER)
        val key = checkNotNull(keystoreKey()) { "No key in the Keystore" }
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, stored, 0, NONCE))
        return cipher.doFinal(stored, NONCE, stored.size - NONCE)
    }

    fun create(): ByteArray = Sealed.random(BackupKey.KEY_BYTES).also(::store)

    /** Locks [secret] to this phone. */
    fun store(secret: ByteArray) {
        val cipher = Cipher.getInstance(CIPHER)
        // A key that is there but does not work any more is replaced.
        runCatching { cipher.init(Cipher.ENCRYPT_MODE, checkNotNull(keystoreKey())) }
            .onFailure { cipher.init(Cipher.ENCRYPT_MODE, newKeystoreKey()) }
        write(file, cipher.iv + cipher.doFinal(secret))
        // Only a key that can be read back is good enough to encrypt anything with.
        check(load().contentEquals(secret))
    }

    /** The key as it was locked with the password. Throws [BackupException] when the password is wrong. */
    fun recover(password: String): ByteArray = recover { salt, iterations -> Sealed.keyFrom(password, salt, iterations) }

    private fun recover(key: (ByteArray, Int) -> BackupKey): ByteArray =
        recovery.inputStream().use { Sealed.reader(it, key).readBytes() }

    /** Makes the copy that a password can open match [password]. Null removes it. */
    fun setRecovery(secret: ByteArray, password: BackupKey?) {
        if (password == null) {
            recovery.delete()
        } else if (!runCatching { recover { _, _ -> password }.contentEquals(secret) }.getOrDefault(false)) {
            val sealed = ByteArrayOutputStream()
            Sealed.writer(sealed, password).use { it.write(secret) }
            write(recovery, sealed.toByteArray())
        }
    }

    fun setAside(stamp: String) = listOf(file, recovery).forEach {
        if (it.exists()) check(it.renameTo(File(it.path + "." + stamp)))
    }

    /** Swaps the file only once it is complete and on the disk: without it, the database is lost. */
    private fun write(target: File, bytes: ByteArray) {
        val part = File(target.path + ".part")
        FileOutputStream(part).use {
            it.write(bytes)
            it.fd.sync()
        }
        check(part.renameTo(target))
    }

    private fun keystoreKey(): SecretKey? = KeyStore.getInstance(KEYSTORE).run {
        load(null)
        getKey(ALIAS, null) as SecretKey?
    }

    private fun newKeystoreKey(): SecretKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).run {
        init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "expenser.database"
        const val CIPHER = "AES/GCM/NoPadding"
        const val NONCE = 12
    }
}
