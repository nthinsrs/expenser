package app.expenser

import android.app.NotificationManager
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.input.key.KeyEvent as ComposeKeyEvent
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import app.expenser.data.AndroidData
import app.expenser.data.AndroidUpdates
import app.expenser.data.AppInFront
import app.expenser.data.ExpenserRepository
import app.expenser.domain.Kind
import app.expenser.ui.App
import app.expenser.ui.DataGate
import app.expenser.ui.DataState
import app.expenser.ui.Navigator
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// FragmentActivity (a ComponentActivity) is required by BiometricPrompt for the app lock.
class MainActivity : FragmentActivity() {
    private val navigator = Navigator()

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // A recreated activity gets its first intent again, which has been dealt with already.
        if (savedInstanceState == null) open(intent)
        ReminderReceiver.schedule(this)
        lifecycleScope.launch {
            AndroidData.open(this@MainActivity)
            // Also after a retry on the screen for data that cannot be opened.
            val repository = AndroidData.state.filterIsInstance<DataState.Ready>().first().repository
            launch {
                repository.settingFlow(ExpenserRepository.AUTO_TARGET_KEY).collect { BackupJob.schedule(this@MainActivity, on = !it.isNullOrEmpty()) }
            }
            launch {
                repository.settingFlow(ExpenserRepository.UPDATE_AUTO_KEY).collect { UpdateJob.schedule(this@MainActivity, on = it != "0") }
            }
            combine(
                repository.allEntries,
                repository.settingFlow(ExpenserRepository.OVERALL_BUDGET_KEY),
                repository.settingFlow(ExpenserRepository.BUDGET_CARRY_KEY),
                repository.settingFlow(ExpenserRepository.LOCK_KEY),
            ) { _, _, _, _ -> }.collect { SpendingWidget.refresh(this@MainActivity) }
        }
        val version = AndroidUpdates.versionName(this)
        val updater = AndroidUpdates.of(this)
        setContent {
            val state by AndroidData.state.collectAsState()
            DataGate(
                state,
                onRetry = { lifecycleScope.launch { AndroidData.open(this@MainActivity) } },
                onPassword = { lifecycleScope.launch { AndroidData.open(this@MainActivity, it) } },
                onStartAgain = { lifecycleScope.launch { AndroidData.startAgain(this@MainActivity) } },
            ) { App(it.repository, navigator, appVersion = version, encrypted = it.encrypted, updater = updater) }
        }
    }

    override fun onResume() {
        super.onResume()
        AppInFront.set(true)
        // Said once in a notification, which is not needed any more.
        getSystemService(NotificationManager::class.java).cancel(ReminderReceiver.UPDATED, 1)
    }

    override fun onPause() {
        AppInFront.set(false)
        super.onPause()
    }

    /** For tablets, Chromebooks and phones with a real keyboard. Text fields get the keys first. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        navigator.keys?.invoke(ComposeKeyEvent(event)) == true || super.onKeyDown(keyCode, event)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        open(intent)
    }

    /** The widget and the app shortcuts open the form for a new entry. The app lock still comes first. */
    private fun open(intent: Intent) {
        // Coming back from the recent apps repeats the intent the task was started with.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        when (intent.action) {
            ACTION_NEW_EXPENSE -> navigator.newEntry(Kind.EXPENSE)
            ACTION_NEW_INCOME -> navigator.newEntry(Kind.INCOME)
        }
    }

    companion object {
        // Also written out in res/xml/shortcuts.xml.
        const val ACTION_NEW_EXPENSE = "app.expenser.action.NEW_EXPENSE"
        const val ACTION_NEW_INCOME = "app.expenser.action.NEW_INCOME"
    }
}
