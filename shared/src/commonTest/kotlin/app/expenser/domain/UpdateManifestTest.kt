package app.expenser.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val SHA = "e3e3c2b1192dc5a970b05c5f888748607730dc2bb42711be5ccd168b8daa9b79"

class UpdateManifestTest {
    @Test fun parsesFlatManifest() {
        val info = UpdateManifest.parse(
            """{"version":"0.3.0","apk":"https://github.com/nthinsrs/expenser-releases/releases/download/v0.3.0/Expenser-0.3.0.apk",""" +
                """"msi":"https://github.com/nthinsrs/expenser-releases/releases/download/v0.3.0/Expenser-0.3.0.msi","size":"7182895","sha256":"$SHA","notes":"Line 1\nCafé","notes_fr":"Ligne 1"}""",
        )!!
        assertEquals("0.3.0", info.version)
        assertEquals("Line 1\nCafé", info.notes("en"))
        assertEquals("Ligne 1", info.notes("fr"))
        assertEquals(7182895, info.size)
        assertEquals(SHA, info.sha256)
    }

    @Test fun rejectsMissingFieldsOrBadVersion() {
        assertNull(UpdateManifest.parse("""{"version":"0.3.0"}"""))
        fun manifest(version: String = "0.3.0", size: String = "5", sha: String = SHA) = UpdateManifest.parse("""{"version":"$version","apk":"x","size":"$size","sha256":"$sha"}""")
        assertEquals("0.3.0", manifest()?.version)
        assertNull(manifest(version = "latest"))
        assertNull(manifest(size = "0"))
        assertNull(manifest(size = "999999999999"))
        assertNull(manifest(sha = "abc"))
        assertNull(UpdateManifest.parse("""{"version":"0.3.0","apk":"x"}"""), "without a checksum nothing can be installed")
    }

    @Test fun comparesVersionsNumerically() {
        assertTrue(UpdateManifest.isNewer("0.10.0", "0.9.9"))
        assertTrue(UpdateManifest.isNewer("1.0", "0.9.9"))
        assertFalse(UpdateManifest.isNewer("0.2.0", "0.2.0"))
        assertFalse(UpdateManifest.isNewer("0.1.9", "0.2.0"))
        assertTrue(UpdateManifest.isNewer("0.2.1", ""))
    }

    @Test fun onlyTrustsOwnReleaseLinks() {
        assertTrue(UpdateManifest.isTrustedUrl("https://github.com/nthinsrs/expenser-releases/releases/download/v1/Expenser.apk"))
        assertFalse(UpdateManifest.isTrustedUrl("https://github.com/someone/else/releases/download/v1/x.apk"))
        assertFalse(UpdateManifest.isTrustedUrl("http://github.com/nthinsrs/expenser-releases/releases/x"))
        assertFalse(UpdateManifest.isTrustedUrl("https://github.com/nthinsrs/expenser-releases-evil/releases/x"))
    }
}
