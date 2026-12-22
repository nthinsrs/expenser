package app.expenser.ui

import app.expenser.data.ReceiptImage
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Surface
import java.io.File
import java.nio.file.Files
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue

class DesktopFilesTest {
    private fun png(width: Int, height: Int, noise: Boolean = false): ByteArray {
        val surface = Surface.makeRasterN32Premul(width, height)
        if (noise) {
            val bitmap = org.jetbrains.skia.Bitmap().apply { allocN32Pixels(width, height, true) }
            bitmap.installPixels(Random(1).nextBytes(width * height * 4))
            surface.writePixels(bitmap, 0, 0)
        }
        return surface.makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)!!.bytes
    }

    @Test fun aLargePhotoIsScaledDownAndCompressed() {
        val photo = toReceiptPhoto(png(3000, 4400))
        assertTrue(ReceiptImage.isWebp(photo))
        val image = Image.makeFromEncoded(photo)
        assertTrue(image.width * image.height in 2_400_000..ReceiptImage.MAX_PIXELS)
    }

    @Test fun theMostDetailedPhotoStillFits() {
        // Random noise is the worst case for any compression.
        val photo = toReceiptPhoto(png(2000, 3000, noise = true))
        assertTrue(photo.size <= ReceiptImage.MAX_BYTES)
    }

    @Test fun aLongReceiptKeepsItsWidth() {
        assertEquals(790 to 3162, ReceiptImage.fit(1200, 4800))
        assertEquals(600 to 800, ReceiptImage.fit(600, 800))
        assertEquals(ReceiptImage.MAX_EDGE, ReceiptImage.fit(100, 9000).second)
    }

    @Test fun aTransparentPictureGetsAWhiteBackground() {
        val image = Image.makeFromEncoded(toReceiptPhoto(png(20, 20)))
        val pixels = org.jetbrains.skia.Bitmap.makeFromImage(image)
        assertEquals(0xFFFFFFFF.toInt(), pixels.getColor(10, 10))
    }

    @Test fun aFileThatIsNotAPictureIsRefused() {
        assertFails { toReceiptPhoto("not a picture".encodeToByteArray()) }
    }

    @Test fun anExistingFileIsNotReplacedWithoutTheUserKnowing() {
        val folder = Files.createTempDirectory("expenser").toFile()
        try {
            val typed = File(folder, "report")
            assertEquals("report.pdf", freeName(typed, "pdf").name)
            File(folder, "report.pdf").writeText("old")
            assertEquals("report (2).pdf", freeName(typed, "pdf").name)
        } finally {
            folder.deleteRecursively()
        }
    }
}
