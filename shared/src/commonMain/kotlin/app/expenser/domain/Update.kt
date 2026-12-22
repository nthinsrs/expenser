package app.expenser.domain

/** What the signed update manifest announces. */
data class UpdateInfo(
    val version: String,
    val apkUrl: String,
    /** Null since the Windows app is no longer released. */
    val msiUrl: String?,
    val notes: String,
)

/**
 * The update manifest is a small flat JSON file published with each release, next to a detached
 * ECDSA P-256 / SHA-256 signature (DER, as written by `openssl dgst -sha256 -sign`).
 */
object UpdateManifest {
    private const val RELEASES = "https://github.com/nthinsrs/expenser-releases/releases/"
    const val MANIFEST_URL = RELEASES + "latest/download/expenser-update.json"
    const val SIGNATURE_URL = RELEASES + "latest/download/expenser-update.json.sig"

    /** Download links must point at this project's own releases. */
    fun isTrustedUrl(url: String): Boolean = url.startsWith(RELEASES) && url.none { it.isWhitespace() }

    fun parse(json: String): UpdateInfo? {
        val version = stringField(json, "version") ?: return null
        val apk = stringField(json, "apk") ?: return null
        val msi = stringField(json, "msi")
        if (parseVersion(version) == null) return null
        return UpdateInfo(version, apk, msi, stringField(json, "notes").orEmpty())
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
