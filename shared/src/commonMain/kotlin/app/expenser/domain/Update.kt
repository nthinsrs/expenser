package app.expenser.domain

/** What the signed update manifest announces. The file is only installed when its [size] and [sha256] are exactly these. */
data class UpdateInfo(
    val version: String,
    val apkUrl: String,
    val size: Long,
    /** Lower case. */
    val sha256: String,
    val notes: String,
    private val notesFr: String = "",
) {
    fun notes(language: String): String = notesFr.takeIf { language == "fr" && it.isNotEmpty() } ?: notes
}

/**
 * The update manifest is a small flat JSON file published with each release, next to a detached
 * ECDSA P-256 / SHA-256 signature (DER, as written by `openssl dgst -sha256 -sign`).
 */
object UpdateManifest {
    private const val RELEASES = "https://github.com/nthinsrs/expenser-releases/releases/"
    const val MANIFEST_URL = RELEASES + "latest/download/expenser-update.json"
    const val SIGNATURE_URL = RELEASES + "latest/download/expenser-update.json.sig"

    private const val MAX_SIZE = 100L * 1024 * 1024
    private val SHA256 = Regex("[0-9a-f]{64}")

    /** Download links must point at this project's own releases. */
    fun isTrustedUrl(url: String): Boolean = url.startsWith(RELEASES) && url.none { it.isWhitespace() }

    fun parse(json: String): UpdateInfo? {
        val version = stringField(json, "version") ?: return null
        val apk = stringField(json, "apk") ?: return null
        val size = stringField(json, "size")?.toLongOrNull() ?: return null
        val sha256 = stringField(json, "sha256") ?: return null
        if (parseVersion(version) == null || size !in 1..MAX_SIZE || !SHA256.matches(sha256)) return null
        return UpdateInfo(version, apk, size, sha256, stringField(json, "notes").orEmpty(), stringField(json, "notes_fr").orEmpty())
    }

    /** True when [candidate] is a strictly higher x.y.z version than [current]. */
    fun isNewer(candidate: String, current: String): Boolean {
        val a = parseVersion(candidate) ?: return false
        val b = parseVersion(current) ?: return true
        for (i in 0 until 3) if (a[i] != b[i]) return a[i] > b[i]
        return false
    }

    internal fun parseVersion(v: String): List<Int>? {
        val parts = v.trim().split('.')
        if (parts.size !in 1..3) return null
        val nums = parts.map { p -> p.toIntOrNull()?.takeIf { it >= 0 } ?: return null }
        return nums + List(3 - nums.size) { 0 }
    }

    private fun stringField(json: String, key: String): String? {
        val match = Regex("\"" + Regex.escape(key) + "\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").find(json) ?: return null
        return unescape(match.groupValues[1])
    }

    private fun unescape(s: String): String = buildString {
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c != '\\' || i + 1 >= s.length) { append(c); i++; continue }
            when (val n = s[i + 1]) {
                'n' -> append('\n')
                't' -> append('\t')
                'r' -> append('\r')
                'u' -> {
                    val hex = s.substring(i + 2, minOf(i + 6, s.length))
                    hex.toIntOrNull(16)?.let { append(it.toChar()) }
                    i += 4
                }
                else -> append(n)
            }
            i += 2
        }
    }
}
