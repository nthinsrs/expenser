package app.expenser

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import app.expenser.data.AndroidData
import app.expenser.data.ExpenserRepository
import app.expenser.domain.Kind
import app.expenser.ui.App
import app.expenser.ui.Navigator
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

// FragmentActivity (a ComponentActivity) is required by BiometricPrompt for the app lock.
class MainActivity : FragmentActivity() {
    private val navigator = Navigator()

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val repository = AndroidData.repository(this)
        // A recreated activity gets its first intent again, which has been dealt with already.
        if (savedInstanceState == null) open(intent)
        ReminderReceiver.schedule(this)
        lifecycleScope.launch {
            combine(
                repository.allEntries,
                repository.settingFlow(ExpenserRepository.OVERALL_BUDGET_KEY),
                repository.settingFlow(ExpenserRepository.LOCK_KEY),
            ) { _, _, _ -> }.collect { SpendingWidget.refresh(this@MainActivity) }
        }
        val version = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
        setContent { App(repository, navigator, appVersion = version) }
    }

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
