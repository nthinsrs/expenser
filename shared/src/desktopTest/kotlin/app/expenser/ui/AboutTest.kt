package app.expenser.ui

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.expenser.data.ExpenserRepository
import app.expenser.data.connect
import app.expenser.db.ExpenserDatabase
import java.io.File
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

class AboutTest {
    @Test fun linesOfALicenceFlow() {
        assertEquals(
            listOf("Title of it", "One paragraph over two lines:", "* a point that goes on", "* another", "The end"),
            paragraphs("  Title\n  of it\n\nOne paragraph\r\nover two lines:\n    * a point\n      that goes on\n    * another\n\n\nThe end\n"),
        )
        assertEquals(emptyList(), paragraphs("\n \n"))
    }

    private fun Licence.read() = paragraphs(File("../licenses", file).readText())

    @Test fun everyLicenceIsComplete() {
        val apache = Licence.APACHE.read()
        assertEquals("Apache License Version 2.0, January 2004 http://www.apache.org/licenses/", apache.first())
        assertTrue(apache.any { it.startsWith("9. Accepting Warranty or Additional Liability.") })
        val sqlCipher = Licence.SQLCIPHER.read()
        assertTrue(sqlCipher.first().startsWith("Copyright (c) 2025, ZETETIC LLC"))
        assertEquals(3, sqlCipher.count { it.startsWith("* ") })
        assertTrue(sqlCipher.last().endsWith("EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE."))
    }

    @Test fun theScreensOpenAndClose() {
        val repository = ExpenserRepository(
            ExpenserDatabase(JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties(), ExpenserDatabase.Schema)), Dispatchers.Unconfined,
        ).also { runBlocking { it.putSetting(ExpenserRepository.SETUP_KEY, "1") } }
        val navigator = Navigator()
        AppScene(navigator) { repository }.use { app ->
            app.run(5)
            val screens = listOf(Screen.Settings(), Screen.Privacy, Screen.Licences) + Licence.entries.map { Screen.LicenceText(it) }
            screens.forEach { navigator.push(it); app.run(30) }
            repeat(screens.size) { navigator.back(); app.run(30) }
            assertEquals(Screen.Month, navigator.current)
        }
    }

    @Test fun gitHubDoesNotLearnTheModelOfThePhone() {
        assertEquals("Expenser", connect("https://github.com").getRequestProperty("User-Agent"))
    }
}
