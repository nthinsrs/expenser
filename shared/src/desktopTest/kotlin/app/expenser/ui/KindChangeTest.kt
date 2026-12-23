package app.expenser.ui

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.expenser.data.ExpenserRepository
import app.expenser.db.ExpenserDatabase
import app.expenser.domain.Seed
import java.util.Properties
import kotlin.test.Test
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

class KindChangeTest {
    private val repository = ExpenserRepository(
        ExpenserDatabase(JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties(), ExpenserDatabase.Schema)), Dispatchers.Unconfined,
    ).also { runBlocking { it.seedIfNeeded() } }

    /** The sub-categories are still fading out while the other kind has none of them. */
    @Test fun theKindCanBeChangedWhileSubCategoriesAreShown() {
        // The scene keeps an error in its content to itself.
        var error: Throwable? = null
        val scene = ImageComposeScene(480, 900, coroutineContext = Dispatchers.Unconfined + CoroutineExceptionHandler { _, e -> error = e }) { ExpenserTheme { EntryScreen(repository, null, Seed.idFor("transport"), onDone = {}) } }
        try {
            var time = 0L
            fun settle(frames: Int) = repeat(frames) { scene.render(time); time += 16_000_000L; Thread.sleep(2) }
            settle(80)
            // The two buttons are next to each other below the title.
            repeat(2) { i ->
                val button = Offset(if (i == 0) 360f else 120f, 96f)
                scene.sendPointerEvent(PointerEventType.Press, button)
                scene.sendPointerEvent(PointerEventType.Release, button)
                settle(40)
                error?.let { throw it }
            }
        } finally {
            scene.close()
        }
    }
}
