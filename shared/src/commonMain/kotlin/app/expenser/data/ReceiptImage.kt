package app.expenser.data

/**
 * Limits for receipt photos. Photos are re-encoded as JPEG when they are added, which also drops
 * everything the camera wrote into the file, such as the location.
 */
object ReceiptImage {
    const val MAX_EDGE = 2200

    /** Android reads a database row through a 2 MB window, so a photo has to stay well below that. */
    const val MAX_BYTES = 1_000_000

    /** JPEG qualities to try, in order, until the photo fits in [MAX_BYTES]. */
    val QUALITIES = listOf(80, 65, 50, 35)

    fun isJpeg(data: ByteArray): Boolean =
        data.size > 3 && data[0] == 0xFF.toByte() && data[1] == 0xD8.toByte() && data[2] == 0xFF.toByte()

    /** Width and height scaled down, keeping proportions, so that the longest side is at most [MAX_EDGE]. */
    fun fit(width: Int, height: Int): Pair<Int, Int> {
        val longest = maxOf(width, height)
        if (longest <= MAX_EDGE) return width to height
        fun scale(side: Int) = (side.toLong() * MAX_EDGE / longest).toInt().coerceAtLeast(1)
        return scale(width) to scale(height)
    }
}

/** A photo added to an entry but not saved yet. */
class NewReceipt(val id: String, val data: ByteArray)
