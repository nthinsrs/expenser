package app.expenser.ui

import app.expenser.data.ReceiptImage
import app.expenser.domain.Pdf
import org.jetbrains.skia.Color
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue

class ReceiptPhotoTest {
    /** The desktop twin of the Android code: the same limits, another image library. */
    private fun toReceiptPhoto(data: ByteArray): ByteArray {
        val image = Image.makeFromEncoded(data)
        return ReceiptImage.compress(image.width, image.height) { w, h, quality ->
            val surface = Surface.makeRasterN32Premul(w, h)
            surface.canvas.clear(Color.WHITE)
            surface.canvas.drawImageRect(image, Rect.makeWH(w.toFloat(), h.toFloat()))
            surface.makeImageSnapshot().encodeToData(EncodedImageFormat.WEBP, quality)!!.bytes
        }
    }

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

    @Test fun aReportHoldsReceiptPhotosAsJpeg() {
        val photo = toReceiptPhoto(png(1500, 3000))
        assertEquals(1118 to 2236, ReceiptDecoder.size(photo))
        val jpeg = ReceiptDecoder.toJpeg(photo, 1400)
        assertEquals(700 to 1400, jpeg.width to jpeg.height)
        val pdf = Pdf().apply {
            addPage(); text("page", 10.0, 10.0, 9.0)
            image(50.0, 60.0, 100.0, 200.0) { jpeg }
            image(200.0, 60.0, 50.0, 100.0) { jpeg }
        }.build("Photos")
        val text = pdf.toString(Charsets.ISO_8859_1)
        // Byte offsets have to stay right with binary data in the file.
        val xref = text.substringAfterLast("startxref\n").substringBefore("\n").toInt()
        val rows = text.substring(xref).lines().drop(3).takeWhile { it.endsWith(" n ") }
        assertEquals(5 + 2 + 2, rows.size)
        rows.forEachIndexed { i, row -> assertTrue(text.startsWith("${i + 1} 0 obj\n", row.take(10).toInt())) }
        assertTrue("q 100.00 0 0 200.00 50.00 532.00 cm /I1 Do Q" in text)
        assertTrue("/XObject << /I1 8 0 R /I2 9 0 R >>" in text)
        val data = text.substringAfter("/Filter /DCTDecode").substringAfter("stream\n").substringBefore("\nendstream").toByteArray(Charsets.ISO_8859_1)
        assertEquals(700, Image.makeFromEncoded(data).width)
    }
}
