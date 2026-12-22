package app.expenser.ui

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.expenser.data.ExpenserRepository
import app.expenser.db.ExpenserDatabase
import app.expenser.domain.Seed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(InternalComposeUiApi::class)
class KeyboardEntryTest {
    @Test fun anExpenseCanBeTypedAndSavedWithEnter() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties(), ExpenserDatabase.Schema)
        val repository = ExpenserRepository(ExpenserDatabase(driver), Dispatchers.Unconfined)
        runBlocking { repository.seedIfNeeded() }
        val groceries = Seed.idFor("groceries")
        var keys: ((KeyEvent) -> Boolean)? = null
        var done = false

        val scene = ImageComposeScene(480, 900) {
            ExpenserTheme { EntryScreen(repository, null, groceries, onDone = { done = true }, onKeys = { keys = it }) }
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
                if (!scene.sendKeyEvent(event)) keys?.invoke(event)
                settle { true }
            }
            settle { keys != null && time > 1_000_000_000L }
            press(Key.One, '1')
            press(Key.Two, '2')
            press(Key.Three, '3')
            press(Key.Backspace, '\b')
            press(Key.Comma, ',')
            press(Key.Five, '5')
            press(Key.Enter, '\n')
            settle { done }
        } finally {
            scene.close()
        }

        val saved = runBlocking { repository.allEntriesOnce() }
        assertEquals(listOf(1250L to groceries), saved.map { it.amountCents to it.categoryId })
    }
}
