package app.expenser.ui

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.expenser.data.ExpenserRepository
import app.expenser.db.ExpenserDatabase
import app.expenser.domain.Entry
import app.expenser.domain.Kind
import app.expenser.domain.Seed
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

class AskScreenTest {
    private val repository = ExpenserRepository(
        ExpenserDatabase(JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties(), ExpenserDatabase.Schema)), Dispatchers.Unconfined,
    ).also {
        runBlocking {
            it.seedIfNeeded()
            it.saveEntry(Entry("a", 4200, Kind.EXPENSE, Seed.idFor("health"), "Secret clinic", today()))
        }
    }

    /** What goes out follows the switch at once, also while the new text is still being made. */
    @Test fun onlyWhatWasChosenIsShared() {
        val shared = mutableListOf<String>()
        val sharing = object : TextSharing {
            override fun share(text: String) = shared.add(text)
            override fun copy(text: String) = false
        }
        val scene = ImageComposeScene(480, 900) { ExpenserTheme { AskScreen(repository, onClose = {}, sharing) } }
        try {
            var time = 0L
            fun settle(frames: Int) = repeat(frames) { scene.render(time); time += 16_000_000L; Thread.sleep(5) }
            fun tap(y: Float) {
                scene.sendPointerEvent(PointerEventType.Press, Offset(240f, y))
                scene.sendPointerEvent(PointerEventType.Release, Offset(240f, y))
            }
            settle(60)
            // The second one follows at once: on a busy computer a few frames take longer than a double tap.
            repeat(2) { tap(SHARE) }
            settle(5)
            assertEquals(listOf(false), shared.map { "Secret clinic" in it })

            Thread.sleep(DOUBLE_TAP_MS)
            tap(SWITCH)
            settle(60)
            tap(SHARE)
            settle(5)
            assertEquals(listOf(false, true), shared.map { "Secret clinic" in it })

            Thread.sleep(DOUBLE_TAP_MS)
            tap(SWITCH)
            scene.render(time)
            // The button waits for the new text. Either nothing goes out yet, or the right one does.
            repeat(20) { tap(SHARE); settle(1) }
            settle(60)
            assertEquals(false, "Secret clinic" in shared.drop(2).joinToString())
        } finally {
            scene.close()
        }
    }

    private companion object {
        const val SWITCH = 130f
        const val SHARE = 866f
    }
}
