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
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import app.expenser.data.ReceiptImage
import app.expenser.domain.Jpeg
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream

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

            override suspend fun takePhoto(): PhotoResult = attempt {
                // The full-size original lives in the cache only until it has been scaled down.
                val file = File(context.cacheDir, "camera").apply { mkdirs() }.resolve("photo.jpg")
                try {
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
                    if (taking.ask(take, uri)) load(context, Uri.fromFile(file)) else PhotoResult.Cancelled
                } finally {
                    file.delete()
                }
            }

            override suspend fun choosePhoto(): PhotoResult = attempt {
                val uri = choosing.ask(choose, PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                if (uri == null) PhotoResult.Cancelled else load(context, uri)
            }
        }
    }
}

private inline fun attempt(block: () -> PhotoResult): PhotoResult = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    // No camera app, a file that is gone or not an image.
    PhotoResult.Failed
}

/** Also turns the picture upright. */
@RequiresApi(Build.VERSION_CODES.P)
private fun decode(context: Context, uri: Uri): Bitmap =
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val (w, h) = ReceiptImage.fit(info.size.width, info.size.height)
        decoder.setTargetSize(w, h)
    }

private fun decodeBeforeAndroid9(context: Context, uri: Uri): Bitmap {
    fun <T> read(block: (InputStream) -> T): T = checkNotNull(context.contentResolver.openInputStream(uri)).use(block)
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    read { BitmapFactory.decodeStream(it, null, size) }
    val (w, h) = ReceiptImage.fit(size.outWidth, size.outHeight)
    // Skips whole pixels first, so a large photo does not have to fit in memory.
    val options = BitmapFactory.Options().apply { inSampleSize = Integer.highestOneBit((size.outWidth / w).coerceAtLeast(1)) }
    val raw = checkNotNull(read { BitmapFactory.decodeStream(it, null, options) })
    val upright = Matrix().apply {
        setScale(w / raw.width.toFloat(), h / raw.height.toFloat())
        when (read { ExifInterface(it) }.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
        }
    }
    return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, upright, true)
}

private suspend fun load(context: Context, uri: Uri): PhotoResult = withContext(Dispatchers.IO) {
    val decoded = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) decode(context, uri) else decodeBeforeAndroid9(context, uri)
    // Transparent parts of a screenshot would be unreadable on a dark background.
    val opaque = createBitmap(decoded.width, decoded.height)
    Canvas(opaque).apply { drawColor(Color.WHITE); drawBitmap(decoded, 0f, 0f, null) }
    decoded.recycle()
    @Suppress("DEPRECATION") // Renamed in Android 11; below quality 100 the old one is lossy too.
    val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
    val photo = ReceiptImage.compress(opaque.width, opaque.height) { w, h, quality ->
        val scaled = if (w == opaque.width) opaque else opaque.scale(w, h)
        ByteArrayOutputStream().also { scaled.compress(format, quality, it) }.toByteArray()
    }
    opaque.recycle()
    PhotoResult.Picked(photo)
}

@Composable
actual fun rememberNotificationAccess(): NotificationAccess {
    val context = LocalContext.current.applicationContext
    val asking = remember { Asking<String, Boolean>() }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { asking.answer(it) }
    return remember(context, launcher) {
        object : NotificationAccess {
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

    actual fun toJpeg(photo: ByteArray, maxEdge: Int): Jpeg {
        val stored = checkNotNull(BitmapFactory.decodeByteArray(photo, 0, photo.size))
        val scale = minOf(1.0, maxEdge / maxOf(stored.width, stored.height).toDouble())
        // Gives back the same picture when the size does not change.
        val bitmap = stored.scale((stored.width * scale).toInt().coerceAtLeast(1), (stored.height * scale).toInt().coerceAtLeast(1))
        val out = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 75, it) }
        return Jpeg(out.toByteArray(), bitmap.width, bitmap.height).also { bitmap.recycle(); stored.recycle() }
    }
}
