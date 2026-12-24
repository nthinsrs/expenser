package app.expenser.ui

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.expenser.data.ExpenserRepository
import app.expenser.db.ExpenserDatabase
import app.expenser.domain.Entry
import app.expenser.domain.Favourite
import app.expenser.domain.Kind
import app.expenser.domain.MonthKey
import app.expenser.domain.Seed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(InternalComposeUiApi::class)
class KeyboardEntryTest {
    private val groceries = Seed.idFor("groceries")
    private val repository = ExpenserRepository(
        ExpenserDatabase(JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties(), ExpenserDatabase.Schema)), Dispatchers.Unconfined,
    ).also { runBlocking { it.seedIfNeeded() } }

    /** Opens the form, types [text] and saves with Enter. */
    private fun fillIn(entryId: String?, favourite: Favourite? = null, text: String = "") {
        val keys = mutableListOf<(KeyEvent) -> Boolean>()
        var done = false
        val scene = ImageComposeScene(480, 900) {
            ExpenserTheme {
                EntryScreen(repository, entryId, groceries, onDone = { done = true }, favourite = favourite, keyHandlers = keys)
            }
        }
        try {
            var time = 0L
            fun settle(until: () -> Boolean) {
                repeat(100) {
                    scene.render(time)
                    time += 50_000_000L
                    if (until()) return
                    Thread.sleep(10)
                }
            }
            // Like the window: what the screen does not use goes to the form.
            fun press(key: Key, char: Char = '\u0000') {
                val event = KeyEvent(key, KeyEventType.KeyDown, char.code)
                if (!scene.sendKeyEvent(event)) keys.last()(event)
                settle { true }
            }
            settle { keys.isNotEmpty() && time > 1_000_000_000L }
            text.forEach { c ->
                when (c) {
                    '<' -> press(Key.Backspace, '\b')
                    ',' -> press(Key.Comma, c)
                    else -> press(Key(Key.Zero.keyCode + (c - '0')), c)
                }
            }
            press(Key.Enter, '\n')
            settle { done }
        } finally {
            scene.close()
        }
        assertEquals(true, done, "the form was saved")
    }

    @Test fun anExpenseCanBeTypedAndSavedWithEnter() {
        fillIn(null, text = "123<,5")
        val saved = runBlocking { repository.allEntriesOnce() }
        assertEquals(listOf(1250L to groceries), saved.map { it.amountCents to it.categoryId })
    }

    @Test fun openingAPartOfASplitPurchaseOpensAllOfIt() {
        fun id(n: Int) = "00000000-0000-4000-9000-00000000000$n"
        val main = Entry(id(1), 5000, Kind.EXPENSE, groceries, "Costco", LocalDate(2026, 12, 10))
        val part = main.copy(id = id(2), amountCents = 3000, categoryId = Seed.idFor("health"))
        runBlocking { repository.saveEntry(main, parts = listOf(part)) }
        // The first digit starts a new total. The part keeps its amount and the main category gets the rest.
        fillIn(id(2), text = "800")
        val saved = runBlocking { repository.purchase(id(2)) }
        assertEquals(listOf(id(1) to 77000L, id(2) to 3000L), saved.map { it.id to it.amountCents })
        assertEquals(listOf(main.date), saved.map { it.date }.distinct())
        assertEquals(2, runBlocking { repository.allEntriesOnce() }.size)
    }

    @Test fun anAmountCanBeCorrectedOrReplaced() {
        val id = "00000000-0000-4000-9000-000000000001"
        fun amountAfter(text: String): Long {
            runBlocking { repository.saveEntry(Entry(id, 1250, Kind.EXPENSE, groceries, "", LocalDate(2026, 12, 10))) }
            fillIn(id, text = text)
            return runBlocking { repository.allEntriesOnce() }.single().amountCents
        }
        assertEquals(900, amountAfter("9"))
        assertEquals(1290, amountAfter("<9"), "what is deleted from is not replaced")
        assertEquals(1200, amountAfter("<<"))
    }

    @Test fun aFormThatWasClosedOpensAsItWas() {
        val navigator = Navigator()
        navigator.push(Screen.Edit(presetCategoryId = groceries, date = LocalDate(2026, 11, 30)))
        val closed = navigator.place
        val kept = closed.kept.getOrPut("something") { "typed" }
        navigator.back()
        assertEquals(Screen.Month, navigator.current)
        navigator.reopen(closed)
        assertEquals(closed.screen to kept, navigator.current to navigator.place.kept["something"])
    }

    @Test fun anEntryIsAddedInTheMonthOnScreen() {
        val today = LocalDate(2026, 12, 23)
        assertEquals(listOf(LocalDate(2026, 11, 30), null, LocalDate(2027, 1, 1)), listOf(11, 12, 13).map { dayIn(MonthKey(2026, 1).plus(it - 1), today) })
    }

    @Test fun aFavouriteWithoutAnAmountOnlyNeedsTheAmount() {
        fillIn(null, Favourite("f", Kind.EXPENSE, Seed.idFor("restaurants"), null, "Lunch"), text = "18")
        val saved = runBlocking { repository.allEntriesOnce() }.single()
        assertEquals(Triple(1800L, "Lunch", Seed.idFor("restaurants")), Triple(saved.amountCents, saved.description, saved.categoryId))
    }
}
