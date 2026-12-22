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
import kotlin.test.assertNotNull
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

    @Test fun aLargePhotoIsScaledDownToASmallJpeg() {
        val jpeg = assertNotNull(toReceiptJpeg(png(3000, 4400, noise = true)))
        assertTrue(ReceiptImage.isJpeg(jpeg))
        assertTrue(jpeg.size <= ReceiptImage.MAX_BYTES)
        val image = Image.makeFromEncoded(jpeg)
        assertEquals(1500 to 2200, image.width to image.height)
    }

    @Test fun aTransparentPictureGetsAWhiteBackground() {
        val image = Image.makeFromEncoded(assertNotNull(toReceiptJpeg(png(20, 20))))
        val pixels = org.jetbrains.skia.Bitmap.makeFromImage(image)
        assertEquals(0xFFFFFFFF.toInt(), pixels.getColor(10, 10))
    }

    @Test fun aFileThatIsNotAPictureIsRefused() {
        assertFails { toReceiptJpeg("not a picture".encodeToByteArray()) }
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
