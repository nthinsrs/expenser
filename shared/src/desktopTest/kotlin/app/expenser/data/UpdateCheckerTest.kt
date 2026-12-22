package app.expenser.data

import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class UpdateCheckerTest {
    private val keys = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private val publicKey = Base64.getEncoder().encodeToString(keys.public.encoded)
    private val manifest = (
        """{"version":"9.9.9","apk":"https://github.com/nthinsrs/expenser-releases/releases/download/v9.9.9/Expenser-9.9.9.apk","size":"5",""" +
            """"sha256":"${"a".repeat(64)}","notes":"Test \"fixture\""}"""
        ).encodeToByteArray()

    private fun sign(data: ByteArray): ByteArray = Signature.getInstance("SHA256withECDSA").run {
        initSign(keys.private)
        update(data)
        sign()
    }

    private fun evaluate(manifest: ByteArray, signature: ByteArray, version: String) = UpdateChecker.evaluate(manifest, signature, version, publicKey)

    @Test fun validSignatureAndNewerVersionIsAvailable() {
        val result = evaluate(manifest, sign(manifest), "0.2.0")
        assertIs<UpdateResult.Available>(result)
        assertEquals("9.9.9", result.info.version)
        assertEquals("Test \"fixture\"", result.info.notes("fr"))
    }

    @Test fun sameVersionIsUpToDate() {
        assertEquals(UpdateResult.UpToDate, evaluate(manifest, sign(manifest), "9.9.9"))
    }

    @Test fun tamperedManifestIsRejected() {
        val tampered = manifest.decodeToString().replace("aaa", "aab").encodeToByteArray()
        assertEquals(UpdateResult.Failed, evaluate(tampered, sign(manifest), "0.2.0"))
    }

    @Test fun otherKeysAndLinksAreRejected() {
        assertEquals(UpdateResult.Failed, UpdateChecker.evaluate(manifest, sign(manifest), "0.2.0"), "not the key built into the app")
        assertEquals(UpdateResult.Failed, evaluate(manifest, ByteArray(70) { 1 }, "0.2.0"))
        val elsewhere = manifest.decodeToString().replace("nthinsrs", "someone").encodeToByteArray()
        assertEquals(UpdateResult.Failed, evaluate(elsewhere, sign(elsewhere), "0.2.0"))
    }

    /** Signed with the real key by `openssl dgst -sha256 -sign`, long before manifests had a checksum. */
    @Test fun theBuiltInKeyMatchesTheRealOne() {
        val old = Base64.getDecoder().decode(
            "ewogICJ2ZXJzaW9uIjogIjkuOS45IiwKICAiYXBrIjogImh0dHBzOi8vZ2l0aHViLmNvbS9udGhpbnNycy9leHBlbnNlci1yZWxlYXNlcy9yZWxlYXNlcy9kb3dubG9hZC92OS45LjkvRXhwZW5zZXItOS45LjkuYXBrIiwKICAibXNpIjogImh0dHBzOi8vZ2l0aHViLmNvbS9udGhpbnNycy9leHBlbnNlci1yZWxlYXNlcy9yZWxlYXNlcy9kb3dubG9hZC92OS45LjkvRXhwZW5zZXItOS45LjkubXNpIiwKICAibm90ZXMiOiAiVGVzdCBcImZpeHR1cmVcIiIKfQo=",
        )
        val signature = Base64.getDecoder().decode(
            "MEQCIDcou+154j7VyUm+Jqz9HvbZHKqlyvLmlPB+jDxfbhzvAiAkJlrSoYeEICoU6e3ReJsmNnIhGIIsr2NdgaHbvVHd+g==",
        )
        assertTrue(verifyUpdateSignature(old, signature, UPDATE_PUBLIC_KEY))
        assertEquals(UpdateResult.Failed, UpdateChecker.evaluate(old, signature, "0.2.0"), "without a checksum nothing is installed")
    }
}
