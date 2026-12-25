package app.expenser.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.window.DialogProperties
import app.expenser.data.BackupKey
import app.expenser.data.FileOut
import app.expenser.data.ReadableFile
import app.expenser.domain.Jpeg
import java.io.File
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface

// The desktop target only exists so that the tests, screens included, run in seconds without a phone.
// Whatever needs a phone does nothing here.

@Composable
actual fun platformColorScheme(dark: Boolean): ColorScheme? = null

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) = Unit

@Composable
actual fun imeVisible(): Boolean = false

actual fun sinceBootMs(): Long = System.nanoTime() / 1_000_000

@Composable
actual fun HideInRecents(hidden: Boolean) = Unit

actual val FullScreenDialog = DialogProperties(usePlatformDefaultWidth = false)

@Composable
actual fun rememberAuthenticator(): Authenticator = object : Authenticator {
    override suspend fun isAvailable() = false
    override fun authenticate(title: String, onResult: (Boolean) -> Unit) = onResult(false)
    override fun openSettings() = Unit
}

@Composable
actual fun rememberTextSharing() = object : TextSharing {
    override fun share(text: String) = false
    override fun copy(text: String) = false
}

@Composable
actual fun rememberLicenceReader(): (String) -> String = { File("../licenses", it).readText() }

@Composable
actual fun rememberInstallAccess() = object : InstallAccess {
    override fun isGranted() = false
    override suspend fun request() = false
}

@Composable
actual fun rememberNotificationAccess() = object : NotificationAccess {
    override suspend fun request() = false
    override val areAllowed = true
}

@Composable
actual fun rememberPhotoPicker(): PhotoPicker = object : PhotoPicker {
    override val hasCamera = false
    override suspend fun takePhoto(id: String, onPicked: () -> Unit): PhotoResult = PhotoResult.Cancelled
    override suspend fun choosePhoto(id: String, onPicked: () -> Unit): PhotoResult = PhotoResult.Cancelled
    override suspend fun takenPhoto(id: String, onPicked: () -> Unit): PhotoResult = PhotoResult.Cancelled
}

@Composable
actual fun rememberFileAccess(): FileAccess = object : FileAccess {
    override suspend fun save(suggestedName: String, mimeType: String, onSaved: suspend () -> Unit, write: suspend (FileOut) -> Unit) = SaveResult.CANCELLED
    override suspend fun open(mimeTypes: List<String>): ReadableFile? = null
    override suspend fun writePrivate(name: String, write: suspend (FileOut) -> Unit) = Unit
    override suspend fun readPrivate(name: String): ReadableFile? = null
    override suspend fun deletePrivate(name: String) = Unit
    override suspend fun movePrivate(from: String, to: String) = Unit
    override suspend fun setDatabasePassword(key: BackupKey?) = Unit
    override val automatic: AutomaticBackupAccess get() = error("Needs a phone")
}

actual object ReceiptDecoder {
    actual fun size(photo: ByteArray): Pair<Int, Int> = Image.makeFromEncoded(photo).let { it.width to it.height }

    actual fun preview(photo: ByteArray, minEdge: Int): ImageBitmap = photo.decodeToImageBitmap()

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
