package app.expenser.data

import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class UpdateCheckerTest {
    // A manifest signed with the real update key by `openssl dgst -sha256 -sign`.
    private val manifest = Base64.getDecoder().decode(
        "ewogICJ2ZXJzaW9uIjogIjkuOS45IiwKICAiYXBrIjogImh0dHBzOi8vZ2l0aHViLmNvbS9udGhpbnNycy9leHBlbnNlci1yZWxlYXNlcy9yZWxlYXNlcy9kb3dubG9hZC92OS45LjkvRXhwZW5zZXItOS45LjkuYXBrIiwKICAibXNpIjogImh0dHBzOi8vZ2l0aHViLmNvbS9udGhpbnNycy9leHBlbnNlci1yZWxlYXNlcy9yZWxlYXNlcy9kb3dubG9hZC92OS45LjkvRXhwZW5zZXItOS45LjkubXNpIiwKICAibm90ZXMiOiAiVGVzdCBcImZpeHR1cmVcIiIKfQo=",
    )
    private val signature = Base64.getDecoder().decode(
        "MEQCIDcou+154j7VyUm+Jqz9HvbZHKqlyvLmlPB+jDxfbhzvAiAkJlrSoYeEICoU6e3ReJsmNnIhGIIsr2NdgaHbvVHd+g==",
    )

    @Test fun validSignatureAndNewerVersionIsAvailable() {
        val result = UpdateChecker.evaluate(manifest, signature, "0.2.0")
        assertIs<UpdateResult.Available>(result)
        assertEquals("9.9.9", result.info.version)
        assertEquals("Test \"fixture\"", result.info.notes)
    }

    @Test fun sameVersionIsUpToDate() {
        assertEquals(UpdateResult.UpToDate, UpdateChecker.evaluate(manifest, signature, "9.9.9"))
    }

    @Test fun tamperedManifestIsRejected() {
        val tampered = manifest.decodeToString().replace("9.9.9.apk", "9.9.8.apk").encodeToByteArray()
        assertEquals(UpdateResult.Failed, UpdateChecker.evaluate(tampered, signature, "0.2.0"))
    }

    @Test fun garbageSignatureIsRejected() {
        assertEquals(UpdateResult.Failed, UpdateChecker.evaluate(manifest, ByteArray(70) { 1 }, "0.2.0"))
    }
}
