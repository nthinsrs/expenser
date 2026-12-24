@file:SuppressLint("ExifInterface") // Good enough for the orientation, and not worth another library.

package app.expenser.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import app.expenser.data.NewReceipt
import app.expenser.data.ReceiptImage
import app.expenser.domain.Jpeg
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** Uses the camera app and the system photo picker, so the app needs no camera or storage permission. */
@Composable
actual fun rememberPhotoPicker(): PhotoPicker {
    val context = LocalContext.current.applicationContext
    val taking = remember { Asking<Uri, Boolean>() }
    val choosing = remember { Asking<PickVisualMediaRequest, Uri?>() }
    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taking.answer(it) }
    val choose = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { choosing.answer(it) }
    return remember(context, take, choose) {
        object : PhotoPicker {
            override val hasCamera = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)

            // The full-size original lives in the cache only until it has been scaled down.
            private fun original(id: String) = File(context.cacheDir, "$CAMERA_FOLDER/$id.jpg")

            override suspend fun takePhoto(id: String, onPicked: () -> Unit): PhotoResult = attempt {
                val file = original(id)
                file.parentFile?.mkdirs()
                val isTaken = taking.ask(take, FileProvider.getUriForFile(context, "${context.packageName}.files", file))
                if (!isTaken) file.delete()
                takenPhoto(id, onPicked)
            }

            override suspend fun takenPhoto(id: String, onPicked: () -> Unit): PhotoResult = attempt {
                val file = original(id)
                try {
                    if (file.length() == 0L) PhotoResult.Cancelled else load(context, id, Uri.fromFile(file), onPicked)
                } finally {
                    file.delete()
                }
            }

            override suspend fun choosePhoto(id: String, onPicked: () -> Unit): PhotoResult = attempt {
                val uri = choosing.ask(choose, PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                if (uri == null) PhotoResult.Cancelled else load(context, id, uri, onPicked)
            }
        }
    }
}

/** In the cache. Where the camera app writes, see file_paths.xml. */
internal const val CAMERA_FOLDER = "camera"

private inline fun attempt(block: () -> PhotoResult): PhotoResult = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    // No camera app, a file that is gone or not an image.
    PhotoResult.Failed
}

/** Also turns the picture upright. */
private fun decode(context: Context, uri: Uri): Bitmap =
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val (w, h) = ReceiptImage.fit(info.size.width, info.size.height)
        decoder.setTargetSize(w, h)
    }

private suspend fun load(context: Context, id: String, uri: Uri, onPicked: () -> Unit): PhotoResult {
    onPicked()
    // Finished even when the form is closed by then: it can be opened again.
    return withContext(NonCancellable) {
        withContext(Dispatchers.IO) {
            val photo = shrink(decode(context, uri))
            // The app can already be in the background, with its state saved.
            UnfinishedPhotos.write(context, NewReceipt(id, photo))
            PhotoResult.Picked(photo)
        }
    }
}

private fun shrink(decoded: Bitmap): ByteArray {
    // Transparent parts of a screenshot would be unreadable on a dark background.
    val opaque = createBitmap(decoded.width, decoded.height)
    Canvas(opaque).apply { drawColor(Color.WHITE); drawBitmap(decoded, 0f, 0f, null) }
    decoded.recycle()
    val photo = ReceiptImage.compress(opaque.width, opaque.height) { w, h, quality ->
        val scaled = if (w == opaque.width) opaque else opaque.scale(w, h)
        ByteArrayOutputStream().also { scaled.compress(Bitmap.CompressFormat.WEBP_LOSSY, quality, it) }.toByteArray()
    }
    opaque.recycle()
    return photo
}

@Composable
actual fun rememberNotificationAccess(): NotificationAccess {
    val context = LocalContext.current.applicationContext
    val asking = remember { Asking<String, Boolean>() }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { asking.answer(it) }
    return remember(context, launcher) {
        object : NotificationAccess {
            override val areAllowed get() = NotificationManagerCompat.from(context).areNotificationsEnabled()

            override suspend fun request(): Boolean {
                val manager = NotificationManagerCompat.from(context)
                if (manager.areNotificationsEnabled()) return true
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
                return asking.ask(launcher, Manifest.permission.POST_NOTIFICATIONS) && manager.areNotificationsEnabled()
            }
        }
    }
}

actual object ReceiptDecoder {
    actual fun size(photo: ByteArray): Pair<Int, Int> {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(photo, 0, photo.size, bounds)
        check(bounds.outWidth > 0 && bounds.outHeight > 0)
        return bounds.outWidth to bounds.outHeight
    }

    actual fun preview(photo: ByteArray, minEdge: Int): ImageBitmap {
        val (width, height) = size(photo)
        val options = BitmapFactory.Options().apply { inSampleSize = (minOf(width, height) / minEdge).coerceAtLeast(1).takeHighestOneBit() }
        return checkNotNull(BitmapFactory.decodeByteArray(photo, 0, photo.size, options)).asImageBitmap()
    }

    actual fun toJpeg(photo: ByteArray, maxEdge: Int): Jpeg {
        val stored = checkNotNull(BitmapFactory.decodeByteArray(photo, 0, photo.size))
        val scale = minOf(1.0, maxEdge / maxOf(stored.width, stored.height).toDouble())
        // Gives back the same picture when the size does not change.
        val bitmap = stored.scale((stored.width * scale).toInt().coerceAtLeast(1), (stored.height * scale).toInt().coerceAtLeast(1))
        val out = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 75, it) }
        return Jpeg(out.toByteArray(), bitmap.width, bitmap.height).also { bitmap.recycle(); stored.recycle() }
    }
}
