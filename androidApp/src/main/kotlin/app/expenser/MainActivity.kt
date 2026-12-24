package app.expenser

import android.app.Application
import android.app.NotificationManager
import android.content.ContentResolver
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.os.LocaleList
import android.view.KeyEvent
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.input.key.KeyEvent as ComposeKeyEvent
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.lifecycleScope
import app.expenser.data.AndroidData
import app.expenser.data.AndroidUpdates
import app.expenser.data.AppInFront
import app.expenser.data.ExpenserRepository
import app.expenser.data.ReadableFile
import app.expenser.domain.ImportProblem
import app.expenser.domain.Kind
import app.expenser.ui.App
import app.expenser.ui.DataGate
import app.expenser.ui.DataState
import app.expenser.ui.Navigator
import app.expenser.ui.UnfinishedPhotos
import app.expenser.ui.readImport
import app.expenser.ui.resume
import app.expenser.ui.unfinished
import java.io.FileNotFoundException
import java.io.InputStream
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The open screens and what was typed there. Android makes the window again for a new wallpaper colour, for example.
 * When it ends the whole app in the background, the entry being typed comes back from [state].
 */
class OpenScreens(app: Application, state: SavedStateHandle) : AndroidViewModel(app) {
    val navigator = Navigator()

    init {
        state.get<Bundle>(UNFINISHED)?.let { kept ->
            kept.getString(PHOTO_KEY)?.let { UnfinishedPhotos.key = it }
            navigator.resume(kept.getString(UNFINISHED).orEmpty()) { UnfinishedPhotos.read(app, it) }
        }
        UnfinishedPhotos.keepOnly(app, navigator.unfinished())
        state.setSavedStateProvider(UNFINISHED) {
            val open = navigator.unfinished()
            UnfinishedPhotos.keepOnly(app, open)
            Bundle().apply {
                putString(UNFINISHED, open.text)
                putString(PHOTO_KEY, UnfinishedPhotos.key)
            }
        }
    }

    private companion object {
        const val UNFINISHED = "unfinished"
        const val PHOTO_KEY = "photo_key"
    }
}

// FragmentActivity (a ComponentActivity) is required by BiometricPrompt for the app lock.
class MainActivity : FragmentActivity() {
    private val navigator get() = screens.navigator
    private val screens by viewModels<OpenScreens>()

    override fun onCreate(savedInstanceState: Bundle?) {
        // Extras count as saved state when there is none, and any app can send some.
        intent.replaceExtras(null as Bundle?)
        installSplashScreen()
        enableEdgeToEdge()
        useOwnLanguage()
        super.onCreate(savedInstanceState)
        // Opened from the launcher while the camera or a file picker lies over the app, which was started from the widget: go back there.
        if (savedInstanceState == null && !isTaskRoot && intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_LAUNCHER)) {
            finish()
            return
        }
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
                repository.entriesChanged,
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

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        useOwnLanguage()
        // The language can be new.
        lifecycleScope.launch { SpendingWidget.refresh(this@MainActivity) }
    }

    /**
     * The texts follow the language of the process, which can change a moment later than that of the activity. Only the
     * activity's own list starts with the language that the app has; [Configuration] in a change is the plain list of the phone.
     */
    private fun useOwnLanguage() = LocaleList.setDefault(resources.configuration.locales)

    override fun onResume() {
        super.onResume()
        AppInFront.set(true)
        // Notifications that are not needed any more.
        getSystemService(NotificationManager::class.java).run {
            cancel(ReminderReceiver.UPDATED, 1)
            cancel(ReminderReceiver.MISSING, 1)
        }
    }

    override fun onPause() {
        AppInFront.set(false)
        super.onPause()
    }

    /** For tablets, Chromebooks and phones with a real keyboard. Text fields get the keys first. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        navigator.keys.lastOrNull()?.invoke(ComposeKeyEvent(event)) == true || super.onKeyDown(keyCode, event)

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
            ACTION_IMPORT -> import(intent.data)
        }
    }

    private var importing: Job? = null

    /** A shared file is only read here. What it adds is up to the user, on the screen that shows what is in it. */
    private fun import(uri: Uri?) {
        // Only the last file counts, also when an earlier one takes longer to arrive.
        importing?.cancel()
        if (uri == null) return navigator.receive(ImportProblem.NO_FILE)
        importing = lifecycleScope.launch { navigator.receive(ReadableFile { openShared(uri) }.readImport()) }
    }

    private fun openShared(uri: Uri): InputStream {
        // Another app can name any address, also one of this app's own files. A user number can stand before the name.
        val authority = uri.authority.orEmpty().substringAfterLast('@')
        if (uri.scheme != ContentResolver.SCHEME_CONTENT || authority.isEmpty() || authority.startsWith(packageName)) throw FileNotFoundException()
        // With the usual way of opening, Android also ends this app when the app that shares the file crashes.
        val app = contentResolver.acquireUnstableContentProviderClient(authority) ?: throw FileNotFoundException()
        return app.use { it.openTypedAssetFileDescriptor(uri, "*/*", null)?.createInputStream() } ?: throw FileNotFoundException()
    }

    companion object {
        // Also written out in res/xml/shortcuts.xml.
        const val ACTION_NEW_EXPENSE = "app.expenser.action.NEW_EXPENSE"
        const val ACTION_NEW_INCOME = "app.expenser.action.NEW_INCOME"

        // Only used inside the app.
        const val ACTION_IMPORT = "app.expenser.action.IMPORT"
    }
}
