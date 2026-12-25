package app.expenser.ui

import androidx.compose.ui.ImageComposeScene
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.expenser.data.ExpenserRepository
import app.expenser.data.InstallResult
import app.expenser.data.UpdatePackages
import app.expenser.data.UpdateResult
import app.expenser.data.UpdateState
import app.expenser.data.Updater
import app.expenser.db.ExpenserDatabase
import app.expenser.domain.UpdateInfo
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

class UpdateOfferTest {
    private val repository = ExpenserRepository(
        ExpenserDatabase(JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties(), ExpenserDatabase.Schema)), Dispatchers.Unconfined,
    )

    private object Nothing : UpdatePackages {
        override val isUnmetered = false
        override suspend fun has(info: UpdateInfo) = false
        override suspend fun download(info: UpdateInfo, onProgress: (Int) -> Unit) = false
        override suspend fun isInFront() = true
        override suspend fun install(info: UpdateInfo) = InstallResult.Cancelled
        override suspend fun clear() = Unit
    }

    private fun found(version: String) = UpdateResult.Available(UpdateInfo(version, "", 1, "", ""))

    @Test fun aCheckThatFailedIsRepeatedWhenTheAppIsOpenedAgain() {
        var checks = 0
        var result: UpdateResult = UpdateResult.Failed
        val updater = Updater("1", Nothing) { checks++; result }
        AppScene(Navigator(), updater = updater) { repository }.use { app ->
            app.run(5)
            assertEquals(1, checks)
            result = found("2")
            app.leaveAndReturn()
            app.run(5)
            assertEquals(2, checks)
            assertTrue(updater.state.value is UpdateState.Available)
            app.leaveAndReturn()
            app.run(5)
            assertEquals(2, checks, "once a day is enough")
        }
    }

    /** Every scene is a new start, as after the app lock. */
    private fun withControl(updater: Updater, day: LocalDate, use: (UpdateControl) -> Unit) {
        lateinit var control: UpdateControl
        val scene = ImageComposeScene(100, 100, coroutineContext = Dispatchers.Unconfined) { control = rememberUpdateControl(updater, repository, "1", day) }
        try {
            repeat(3) { scene.render(it * 16_000_000L) }
            use(control)
        } finally {
            scene.close()
        }
    }

    @Test fun laterLastsUntilTheNextDayOrTheNextVersion() {
        var version = "2"
        val updater = Updater("1", Nothing) { found(version) }
        val today = LocalDate(2026, 12, 25)
        runBlocking { updater.check(fetch = false) }
        withControl(updater, today) { assertTrue(it.hasNews); it.hide() }
        withControl(updater, today) { assertFalse(it.hasNews, "put off") }
        withControl(updater, today.plus(1, DateTimeUnit.DAY)) { assertTrue(it.hasNews, "the next day") }
        version = "3"
        runBlocking { updater.check(fetch = false) }
        withControl(updater, today) { assertTrue(it.hasNews, "another version") }
    }
}
