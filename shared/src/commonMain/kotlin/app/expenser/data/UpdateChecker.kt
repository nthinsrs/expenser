package app.expenser.data

import app.expenser.domain.UpdateInfo
import app.expenser.domain.UpdateManifest

sealed interface UpdateResult {
    data class Available(val info: UpdateInfo) : UpdateResult
    data object UpToDate : UpdateResult
    data object Failed : UpdateResult
}

/**
 * Public half of the update-signing key (SubjectPublicKeyInfo, DER, base64).
 * Only manifests signed with the matching private key are trusted.
 */
internal const val UPDATE_PUBLIC_KEY =
    "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEp98CwHDCLMix1pG/5PSZiXL4Xkck" +
        "3jeJdbzdHIaZzvfLUqvLDxJrUJyjG73BEPh5I6K4xxicR0qoYdyriZv8DQ=="

/** HTTPS GET; null on any failure or if the body is larger than [maxBytes]. The only network use in the app. */
internal expect suspend fun httpsGet(url: String, maxBytes: Int): ByteArray?

/** Verifies a DER ECDSA P-256 / SHA-256 signature against [UPDATE_PUBLIC_KEY]. */
internal expect fun verifyUpdateSignature(data: ByteArray, signature: ByteArray): Boolean

object UpdateChecker {
    suspend fun check(currentVersion: String): UpdateResult {
        val manifest = httpsGet(UpdateManifest.MANIFEST_URL, 64 * 1024) ?: return UpdateResult.Failed
        val signature = httpsGet(UpdateManifest.SIGNATURE_URL, 1024) ?: return UpdateResult.Failed
        return evaluate(manifest, signature, currentVersion)
    }

    internal fun evaluate(manifest: ByteArray, signature: ByteArray, currentVersion: String): UpdateResult {
        if (!verifyUpdateSignature(manifest, signature)) return UpdateResult.Failed
        val info = UpdateManifest.parse(manifest.decodeToString()) ?: return UpdateResult.Failed
        if (!UpdateManifest.isTrustedUrl(info.apkUrl) || info.msiUrl?.let(UpdateManifest::isTrustedUrl) == false) return UpdateResult.Failed
        return if (UpdateManifest.isNewer(info.version, currentVersion)) UpdateResult.Available(info) else UpdateResult.UpToDate
    }
}
