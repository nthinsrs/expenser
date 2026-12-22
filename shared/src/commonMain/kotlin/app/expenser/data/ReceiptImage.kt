package app.expenser.data

import kotlin.math.sqrt

/**
 * How receipt photos are stored. They are re-encoded as WebP when they are added, which also drops
 * everything the camera wrote into the file, such as the location. A photo of a receipt ends up at
 * roughly 100 KB, a third of what JPEG needs for the same sharpness.
 */
object ReceiptImage {
    /** Limits the area and not the sides, so the small print of a long and narrow receipt stays readable. */
    const val MAX_PIXELS = 2_500_000

    /** Graphics chips draw pictures up to this size. */
    const val MAX_EDGE = 4096

    /** Android reads a database row through a 2 MB window, so a photo has to stay well below that. */
    const val MAX_BYTES = 500_000

    private val QUALITIES = listOf(80, 70, 60)

    fun isWebp(data: ByteArray): Boolean =
        data.size > 12 && data.decodeToString(0, 4) == "RIFF" && data.decodeToString(8, 12) == "WEBP"

    /** The size to store a picture at: never larger than it is, with the same proportions. */
    fun fit(width: Int, height: Int, maxPixels: Int = MAX_PIXELS): Pair<Int, Int> {
        val scale = minOf(1.0, sqrt(maxPixels / (width.toDouble() * height)), MAX_EDGE / maxOf(width, height).toDouble())
        fun scaled(side: Int) = (side * scale).toInt().coerceAtLeast(1)
        return scaled(width) to scaled(height)
    }

    /**
     * Calls [encode] with a size and a quality until the result fits in [MAX_BYTES]: first with less
     * quality, then with fewer pixels, so that no photo is ever refused for being too detailed.
     */
    fun compress(width: Int, height: Int, encode: (width: Int, height: Int, quality: Int) -> ByteArray): ByteArray {
        var pixels = MAX_PIXELS
        while (true) {
            val (w, h) = fit(width, height, pixels)
            for (quality in QUALITIES) {
                val data = encode(w, h, quality)
                if (data.size <= MAX_BYTES) return data
            }
            pixels /= 2
        }
    }
}

/** A photo added to an entry but not saved yet. */
class NewReceipt(val id: String, val data: ByteArray)
