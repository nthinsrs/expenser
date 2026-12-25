package app.expenser.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.expenser.data.ExpenserRepository
import app.expenser.db.ExpenserDatabase
import app.expenser.domain.Entry
import app.expenser.domain.Kind
import app.expenser.domain.MonthKey
import app.expenser.domain.Seed
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

class MonthOnScreenTest {
    private val repository = ExpenserRepository(
        ExpenserDatabase(JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties(), ExpenserDatabase.Schema)), Dispatchers.Unconfined,
    ).also {
        runBlocking {
            it.seedIfNeeded()
            it.saveEntry(Entry("00000000-0000-4000-9000-000000000001", 500, Kind.EXPENSE, Seed.idFor("other"), "", today()))
        }
    }

    private class Owner : LifecycleOwner {
        override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
    }

    /** Decides whether a message says where a new entry went. */
    @Test fun theMonthBehindAFormIsTheOneOfItsCategoryPage() {
        val now = MonthKey.of(today())
        val navigator = Navigator()
        navigator.push(Screen.Edit())
        assertEquals(now, navigator.monthBehind)
        navigator.back()
        navigator.push(Screen.Trends)
        navigator.push(Screen.CategoryDetail(Seed.idFor("other"), now.plus(-1)))
        navigator.push(Screen.Edit())
        assertEquals(now.plus(-1), navigator.monthBehind)
        navigator.back()
        assertEquals(now.plus(-1), navigator.monthBehind)
    }

    /** The page that is still remembered must not bring the old month back once the app is unlocked. */
    @Test fun theCurrentMonthIsBackAfterALongTimeAway() {
        val now = MonthKey.of(today())
        val navigator = Navigator()
        val owner = Owner()
        val scene = ImageComposeScene(480, 900) {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) { ExpenserTheme { App(repository, navigator) } }
        }
        try {
            var time = 0L
            fun settle() = repeat(40) { scene.render(time); time += 50_000_000L; Thread.sleep(5) }
            settle()
            navigator.month = now.plus(-2)
            settle()
            assertEquals(now.plus(-2), navigator.month)
            navigator.locked = true
            navigator.cameBack(MONTH_KEPT_MS + 1)
            settle()
            navigator.locked = false
            settle()
            assertEquals(now, navigator.month)
        } finally {
            scene.close()
        }
    }
}
