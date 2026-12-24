package app.expenser.ui

import android.content.Context
import app.expenser.data.BackupKey
import app.expenser.data.NewReceipt
import app.expenser.data.Sealed
import java.io.File

/**
 * The new photos of an entry that is not saved yet, for when Android ends the app meanwhile. They are encrypted with a key that
 * is only in what Android keeps of the open screens: once that is gone, nobody can read what is left here.
 */
object UnfinishedPhotos {
    private var current = BackupKey(Sealed.random(BackupKey.KEY_BYTES), ByteArray(BackupKey.SALT_BYTES), iterations = 0)

    var key: String
        get() = current.encode()
        set(text) { BackupKey.decode(text)?.let { current = it } }

    private fun folder(context: Context) = File(context.cacheDir, "unfinished")

    @Synchronized
    fun write(context: Context, photo: NewReceipt) {
        val file = File(folder(context), photo.id)
        if (file.exists()) return
        file.parentFile?.mkdirs()
        // On a full phone only the photos are missing later.
        runCatching { Sealed.writer(file.outputStream(), current).use { it.write(photo.data) } }.onFailure { file.delete() }
    }

    @Synchronized
    fun read(context: Context, id: String): ByteArray? =
        runCatching { Sealed.reader(File(folder(context), id).inputStream()) { _, _ -> current }.use { it.readBytes() } }.getOrNull()

    /** Keeps the photos of the entry that is [open] and nothing else. */
    @Synchronized
    fun keepOnly(context: Context, open: Unfinished?) {
        val photos = open?.photos.orEmpty()
        val coming = open?.coming.orEmpty()
        val ids = photos.mapTo(HashSet(coming)) { it.id }
        folder(context).listFiles().orEmpty().forEach { if (it.name !in ids) it.delete() }
        File(context.cacheDir, CAMERA_FOLDER).listFiles().orEmpty().forEach { if (it.nameWithoutExtension !in coming) it.delete() }
        photos.forEach { write(context, it) }
    }
}
