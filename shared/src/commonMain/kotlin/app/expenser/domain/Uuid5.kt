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
        val hash = digest("SHA-1", ns + name.encodeToByteArray())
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
