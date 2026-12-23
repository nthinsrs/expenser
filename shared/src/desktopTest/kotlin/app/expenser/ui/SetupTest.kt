package app.expenser.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.expenser.data.ExpenserRepository
import app.expenser.db.ExpenserDatabase
import app.expenser.domain.Entry
import app.expenser.domain.Favourite
import app.expenser.domain.Kind
import app.expenser.domain.Seed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals

class SetupTest {
    private val repository = ExpenserRepository(
        ExpenserDatabase(JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties(), ExpenserDatabase.Schema)), Dispatchers.Unconfined,
    )

    private class Owner : LifecycleOwner {
        override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
    }

    /** Opens the app and hands over the screen it shows and a way to tap the button at the bottom. */
    private fun open(use: (current: () -> Screen, tap: (wait: Boolean) -> Unit) -> Unit) {
        val navigator = Navigator()
        val owner = Owner()
        val scene = ImageComposeScene(480, 900) {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) { ExpenserTheme { App(repository, navigator) } }
        }
        try {
            var time = 0L
            fun settle(frames: Int) = repeat(frames) { scene.render(time); time += 50_000_000L; Thread.sleep(10) }
            settle(60)
            use({ navigator.current }) { wait ->
                // Longer than a double tap, and than the way from one step to the next.
                if (wait) settle(50)
                val button = Offset(240f, 866f)
                scene.sendPointerEvent(PointerEventType.Press, button)
                scene.sendPointerEvent(PointerEventType.Release, button)
                settle(3)
            }
        } finally {
            scene.close()
        }
    }

    @Test fun aNewAppIsSetUpOnce() {
        open { current, tap ->
            assertEquals(Screen.Setup(SetupStep.START), current())
            tap(true)
            assertEquals(Screen.Setup(SetupStep.BUDGET), current())
            tap(false)
            assertEquals(Screen.Setup(SetupStep.BUDGET), current(), "a double tap skips no step")
            tap(true)
            assertEquals(Screen.Setup(SetupStep.SAFETY), current())
            tap(true)
            assertEquals(Screen.Month, current())
        }
        open { current, _ -> assertEquals(Screen.Month, current()) }
    }

    @Test fun theStarterCategoriesAreNoSignOfUse() = runBlocking {
        assertEquals(true, repository.isNew())
        repository.seedIfNeeded()
        assertEquals(true, repository.isNew())
        repository.putFavouriteFirst(Favourite("00000000-0000-4000-9000-000000000002", Kind.EXPENSE, Seed.idFor("other"), null, "Bus"))
        assertEquals(false, repository.isNew())
    }

    @Test fun whoHasEntriesNeverSeesIt() {
        runBlocking {
            repository.seedIfNeeded()
            repository.saveEntry(Entry("00000000-0000-4000-9000-000000000001", 500, Kind.EXPENSE, Seed.idFor("other"), "", today()))
        }
        open { current, _ -> assertEquals(Screen.Month, current()) }
    }
}
