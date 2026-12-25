package app.expenser.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/** Android would name the model of the phone. */
internal fun connect(url: String): HttpURLConnection =
    (URL(url).openConnection() as HttpURLConnection).apply { setRequestProperty("User-Agent", "Expenser") }

internal actual suspend fun httpsGet(url: String, maxBytes: Int): ByteArray? = withContext(Dispatchers.IO) {
    runCatching {
        require(url.startsWith("https://"))
        val conn = connect(url)
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 10_000
            conn.instanceFollowRedirects = true
            conn.useCaches = false
            if (conn.responseCode != 200 || !conn.url.protocol.equals("https", ignoreCase = true)) return@runCatching null
            conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > maxBytes) return@runCatching null
                }
                out.toByteArray()
            }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()
}

internal actual fun verifyUpdateSignature(data: ByteArray, signature: ByteArray, publicKey: String): Boolean = runCatching {
    val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(publicKey)))
    Signature.getInstance("SHA256withECDSA").run {
        initVerify(key)
        update(data)
        verify(signature)
    }
}.getOrDefault(false)
