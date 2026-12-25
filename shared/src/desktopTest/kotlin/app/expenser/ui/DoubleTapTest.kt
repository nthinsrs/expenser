package app.expenser.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.expenser.data.ExpenserRepository
import app.expenser.db.ExpenserDatabase
import app.expenser.domain.Entry
import app.expenser.domain.Kind
import app.expenser.domain.Seed
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/** The second tap of a double tap lands on what is on the screen by then. */
class DoubleTapTest {
    private val entry = Entry("00000000-0000-4000-9000-000000000001", 500, Kind.EXPENSE, Seed.idFor("other"), "", today())

    /** Opens the app with the list of all entries on screen. */
    private fun onAllEntries(databaseFrames: Int, test: AppScene.(Navigator, ExpenserRepository) -> Unit) {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties(), ExpenserDatabase.Schema)
        val database = ExpenserDatabase(driver)
        val now = ExpenserRepository(database, Dispatchers.Unconfined)
        runBlocking {
            now.seedIfNeeded()
            now.saveEntry(entry)
        }
        val navigator = Navigator()
        AppScene(navigator, databaseFrames) { ExpenserRepository(database, it) }.use {
            it.run(80)
            navigator.push(Screen.AllEntries())
            it.run(80)
            it.test(navigator, now)
        }
    }

    /** The left edge of the list is not covered yet while the form slides in. */
    @Test fun aRowOpensOneForm() = onAllEntries(databaseFrames = 1) { navigator, _ ->
        val list = navigator.place
        navigator.push(Screen.Edit(entryId = entry.id))
        val form = navigator.place
        run(4)
        (0 until 900 step 30).forEach { y -> tap(Offset(60f, y.toFloat())) }
        assertEquals(form, navigator.place)
        navigator.back()
        assertEquals(list, navigator.place)
    }

    @Test fun theBinClosesOnlyTheForm() {
        for (databaseFrames in listOf(1, 2, 5)) for (gap in listOf(2, 4, 6, 8, 10)) onAllEntries(databaseFrames) { navigator, repository ->
            val list = navigator.place
            navigator.push(Screen.Edit(entryId = entry.id))
            run(80)
            val bin = Offset(BIN_X, 32f)
            tap(bin)
            run(gap)
            tap(bin)
            run(80)
            assertNull(runBlocking { repository.entry(entry.id) }, "the tap did not hit the bin")
            assertEquals(list, navigator.place, "$databaseFrames pictures for the database, $gap between the taps")
        }
    }

    /** Its form was closed with the cross meanwhile. */
    @Test fun aSlowSaveLeavesTheFormBelowOpen() = onAllEntries(databaseFrames = 10) { navigator, repository ->
        navigator.push(Screen.Edit())
        val form = navigator.place
        run(80)
        navigator.push(Screen.CategoryEdit(null, Kind.EXPENSE, null), hashMapOf("name" to mutableStateOf("Pets")))
        run(80)
        tap(Offset(240f, SAVE_Y))
        run(3)
        navigator.back()
        run(80)
        assertEquals(1, runBlocking { repository.categories.first() }.count { it.name == "Pets" }, "the tap did not hit the button")
        assertEquals(form, navigator.place)
    }

    @Test fun aButtonThatRemovesItsRowTakesOneTap() {
        val once = OneTap()
        var taps = 0
        repeat(2) { once { taps++ } }
        assertEquals(1, taps)
    }

    private companion object {
        const val BIN_X = 452f
        const val SAVE_Y = 866f
    }
}
