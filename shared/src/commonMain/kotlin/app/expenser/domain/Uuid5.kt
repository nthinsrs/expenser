package app.expenser.domain

/**
 * Name-based UUID version 5 (RFC 9562): SHA-1 of namespace bytes + UTF-8 name.
 * Used so a recurring rule produces the same entry id for the same date on every device.
 */
object Uuid5 {
    /** Namespace for Expenser recurring occurrences. Never change it: ids derive from it. */
    const val RECURRING_NAMESPACE = "6f1c2b7e-3d5a-4e8f-9b0c-2a4d6e8f1a3c"

    fun from(namespace: String, name: String): String {
        val ns = parse(namespace)
        val hash = Sha1.digest(ns + name.encodeToByteArray())
        val b = hash.copyOf(16)
        b[6] = ((b[6].toInt() and 0x0F) or 0x50).toByte()
        b[8] = ((b[8].toInt() and 0x3F) or 0x80).toByte()
        return format(b)
    }

    /** Id of the entry a recurring rule generates on [date] (YYYY-MM-DD). */
    fun forOccurrence(recurringId: String, date: String): String = from(RECURRING_NAMESPACE, "$recurringId|$date")

    private fun parse(uuid: String): ByteArray {
        val hex = uuid.replace("-", "")
        require(hex.length == 32) { "bad uuid $uuid" }
        return ByteArray(16) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }

    private fun format(b: ByteArray): String {
        val hex = b.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
        return "${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-${hex.substring(16, 20)}-${hex.substring(20)}"
    }
}

/** Minimal SHA-1, enough for UUID v5 in common code. Not used for security. */
internal object Sha1 {
    fun digest(message: ByteArray): ByteArray {
        var h0 = 0x67452301
        var h1 = 0xEFCDAB89.toInt()
        var h2 = 0x98BADCFE.toInt()
        var h3 = 0x10325476
        var h4 = 0xC3D2E1F0.toInt()

        val ml = message.size.toLong() * 8
        val padLen = ((56 - (message.size + 1) % 64) + 64) % 64
        val padded = ByteArray(message.size + 1 + padLen + 8)
        message.copyInto(padded)
        padded[message.size] = 0x80.toByte()
        for (i in 0 until 8) padded[padded.size - 1 - i] = (ml ushr (8 * i)).toByte()

        val w = IntArray(80)
        for (chunk in padded.indices step 64) {
            for (i in 0 until 16) {
                w[i] = ((padded[chunk + 4 * i].toInt() and 0xFF) shl 24) or
                    ((padded[chunk + 4 * i + 1].toInt() and 0xFF) shl 16) or
                    ((padded[chunk + 4 * i + 2].toInt() and 0xFF) shl 8) or
                    (padded[chunk + 4 * i + 3].toInt() and 0xFF)
            }
            for (i in 16 until 80) w[i] = (w[i - 3] xor w[i - 8] xor w[i - 14] xor w[i - 16]).rotateLeft(1)
            var a = h0; var b = h1; var c = h2; var d = h3; var e = h4
            for (i in 0 until 80) {
                val (f, k) = when (i) {
                    in 0..19 -> ((b and c) or (b.inv() and d)) to 0x5A827999
                    in 20..39 -> (b xor c xor d) to 0x6ED9EBA1
                    in 40..59 -> ((b and c) or (b and d) or (c and d)) to 0x8F1BBCDC.toInt()
                    else -> (b xor c xor d) to 0xCA62C1D6.toInt()
                }
                val t = a.rotateLeft(5) + f + e + k + w[i]
                e = d; d = c; c = b.rotateLeft(30); b = a; a = t
            }
            h0 += a; h1 += b; h2 += c; h3 += d; h4 += e
        }
        val out = ByteArray(20)
        intArrayOf(h0, h1, h2, h3, h4).forEachIndexed { i, h ->
            for (j in 0 until 4) out[i * 4 + j] = (h ushr (24 - 8 * j)).toByte()
        }
        return out
    }
}
