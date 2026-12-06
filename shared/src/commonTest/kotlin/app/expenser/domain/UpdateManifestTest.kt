package app.expenser.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UpdateManifestTest {
    @Test fun parsesFlatManifest() {
        val info = UpdateManifest.parse(
            """{"version":"0.3.0","apk":"https://github.com/nthinsrs/expenser-releases/releases/download/v0.3.0/Expenser-0.3.0.apk",""" +
                """"msi":"https://github.com/nthinsrs/expenser-releases/releases/download/v0.3.0/Expenser-0.3.0.msi","notes":"Line 1\nCafé"}""",
        )!!
        assertEquals("0.3.0", info.version)
        assertEquals("Line 1\nCafé", info.notes)
    }

    @Test fun rejectsMissingFieldsOrBadVersion() {
        assertNull(UpdateManifest.parse("""{"version":"0.3.0"}"""))
        assertNull(UpdateManifest.parse("""{"version":"latest","apk":"x","msi":"y"}"""))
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
