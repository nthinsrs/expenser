package app.expenser.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import app.expenser.data.BackupKey
import app.expenser.data.FileOut
import app.expenser.data.ReadableFile
import app.expenser.data.ReceiptImage
import app.expenser.data.desktopDataFolder
import app.expenser.domain.Jpeg
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Color
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

private suspend fun askForFile(mode: Int, suggestedName: String? = null, pattern: String? = null): File? = withContext(Dispatchers.Main) {
    val dialog = FileDialog(null as Frame?, suggestedName ?: "Expenser", mode)
    // On Windows a pattern in the file name filters the list.
    dialog.file = suggestedName ?: pattern
    dialog.isVisible = true
    val name = dialog.file ?: return@withContext null
    File(dialog.directory, name)
}

/** Adds the extension. The dialog only asked about replacing the name as typed, so an existing file is left alone. */
internal fun freeName(typed: File, extension: String): File =
    generateSequence(1) { it + 1 }
        .map { n -> File(typed.parentFile, if (n == 1) "${typed.name}.$extension" else "${typed.name} ($n).$extension") }
        .first { !it.exists() }

/** Writes next to the target and swaps at the end, so an interrupted save never leaves half a file. */
private suspend fun writeWhole(target: File, write: suspend (FileOut) -> Unit) = withContext(Dispatchers.IO) {
    val part = File(target.parentFile, target.name + ".part")
    try {
        part.outputStream().use { write(it) }
        Files.move(part.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
    } finally {
        part.delete()
    }
    Unit
}

@Composable
actual fun rememberFileAccess(): FileAccess = remember {
    object : FileAccess {
        override suspend fun save(suggestedName: String, mimeType: String, write: suspend (FileOut) -> Unit): SaveResult {
            val extension = suggestedName.substringAfterLast('.')
            val picked = askForFile(FileDialog.SAVE, suggestedName) ?: return SaveResult.CANCELLED
            return try {
                val target = if (picked.extension.isEmpty()) freeName(picked, extension) else picked
                writeWhole(target, write)
                SaveResult.SAVED
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                SaveResult.FAILED
            }
        }

        override suspend fun openBackup(): ReadableFile? =
            askForFile(FileDialog.LOAD, pattern = "*.zip;*.expenser")?.let { file -> ReadableFile { file.inputStream() } }

        override suspend fun writePrivate(name: String, write: suspend (FileOut) -> Unit) = writeWhole(File(desktopDataFolder(), name), write)

        override suspend fun readPrivate(name: String): ReadableFile? = withContext(Dispatchers.IO) {
            File(desktopDataFolder(), name).takeIf { it.exists() }?.let { file -> ReadableFile { file.inputStream() } }
        }

        override suspend fun deletePrivate(name: String) {
            withContext(Dispatchers.IO) { File(desktopDataFolder(), name).delete() }
        }

        // The desktop database is not encrypted.
        override suspend fun setDatabasePassword(key: BackupKey?) = Unit
        override val automatic: AutomaticBackupAccess? = null
    }
}

@Composable
actual fun rememberPhotoPicker(): PhotoPicker = remember {
    object : PhotoPicker {
        override val hasCamera = false
        override suspend fun takePhoto(): PhotoResult = PhotoResult.Cancelled

        override suspend fun choosePhoto(): PhotoResult {
            val file = askForFile(FileDialog.LOAD, pattern = "*.jpg;*.jpeg;*.png;*.webp") ?: return PhotoResult.Cancelled
            return withContext(Dispatchers.IO) {
                runCatching { toReceiptPhoto(file.readBytes()) }.getOrNull()?.let { PhotoResult.Picked(it) } ?: PhotoResult.Failed
            }
        }
    }
}

/** Throws when [data] is not an image. */
internal fun toReceiptPhoto(data: ByteArray): ByteArray {
    val image = Image.makeFromEncoded(data)
    return ReceiptImage.compress(image.width, image.height) { w, h, quality ->
        val surface = Surface.makeRasterN32Premul(w, h)
        // Transparent parts of a screenshot would be unreadable on a dark background.
        surface.canvas.clear(Color.WHITE)
        surface.canvas.drawImageRect(
            image, Rect.makeWH(image.width.toFloat(), image.height.toFloat()), Rect.makeWH(w.toFloat(), h.toFloat()),
            FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR), null, true,
        )
        checkNotNull(surface.makeImageSnapshot().encodeToData(EncodedImageFormat.WEBP, quality)).bytes
    }
}

actual object ReceiptDecoder {
    actual fun size(photo: ByteArray): Pair<Int, Int> = Image.makeFromEncoded(photo).let { it.width to it.height }

    actual fun toJpeg(photo: ByteArray, maxEdge: Int): Jpeg {
        val image = Image.makeFromEncoded(photo)
        val scale = minOf(1.0, maxEdge / maxOf(image.width, image.height).toDouble())
        val w = (image.width * scale).toInt().coerceAtLeast(1)
        val h = (image.height * scale).toInt().coerceAtLeast(1)
        val surface = Surface.makeRasterN32Premul(w, h)
        surface.canvas.drawImageRect(
            image, Rect.makeWH(image.width.toFloat(), image.height.toFloat()), Rect.makeWH(w.toFloat(), h.toFloat()),
            FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR), null, true,
        )
        return Jpeg(checkNotNull(surface.makeImageSnapshot().encodeToData(EncodedImageFormat.JPEG, 75)).bytes, w, h)
    }
}
