package app.expenser.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.expenser.data.ExpenserRepository
import app.expenser.data.UpdateChecker
import app.expenser.data.UpdateResult
import app.expenser.domain.UpdateInfo
import app.expenser.domain.Kind
import app.expenser.domain.MonthKey
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import kotlin.time.Clock

sealed interface Screen {
    data object Month : Screen
    data class Edit(val entryId: String? = null, val presetCategoryId: String? = null) : Screen
    data class CategoryDetail(val rootId: String, val month: MonthKey) : Screen
    data object Settings : Screen
    data object Categories : Screen
    data class CategoryEdit(val categoryId: String?, val kind: Kind, val parentId: String?) : Screen
    data object RecurringList : Screen
    data class RecurringEdit(val recurringId: String?) : Screen
    data object AllEntries : Screen
}

/** A tiny back stack. The month being viewed is kept here so it survives navigation. */
class Navigator {
    private val stack = mutableStateListOf<Screen>(Screen.Month)
    var forward by mutableStateOf(true)
        private set
    var month by mutableStateOf(MonthKey.of(today()))

    val current: Screen get() = stack.last()
    val canGoBack: Boolean get() = stack.size > 1

    fun push(screen: Screen) {
        forward = true
        stack.add(screen)
    }

    fun back(): Boolean {
        if (stack.size <= 1) return false
        forward = false
        stack.removeAt(stack.lastIndex)
        return true
    }
}

fun today(): LocalDate = Clock.System.todayIn(TimeZone.currentSystemDefault())

@Composable
expect fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit)

/** Re-lock after the app has been in the background this long. */
private const val RELOCK_AFTER_MS = 30_000L

@Composable
fun App(
    repository: ExpenserRepository,
    navigator: Navigator = remember { Navigator() },
    appVersion: String = "",
) {
    val lockSetting by repository.settingFlow(ExpenserRepository.LOCK_KEY).collectAsState(initial = LOADING)
    var locked by remember { mutableStateOf<Boolean?>(null) }
    var stoppedAt by remember { mutableStateOf<Long?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var update by remember { mutableStateOf<UpdateInfo?>(null) }
    var updateDismissed by remember { mutableStateOf(false) }

    // Optional update check, once per app start. The only network request the app makes.
    LaunchedEffect(appVersion) {
        if (appVersion.isEmpty() || repository.setting(ExpenserRepository.UPDATE_AUTO_KEY) == "0") return@LaunchedEffect
        (UpdateChecker.check(appVersion) as? UpdateResult.Available)?.let { update = it.info }
    }

    LaunchedEffect(Unit) {
        repository.seedIfNeeded()
        repository.generateRecurring(today())
    }
    // The first known value of the setting decides whether we start locked.
    LaunchedEffect(lockSetting) {
        if (locked == null && lockSetting != LOADING) locked = lockSetting == "1"
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> stoppedAt = nowMs()
                Lifecycle.Event.ON_START -> {
                    val since = stoppedAt?.let { nowMs() - it }
                    if (lockSetting == "1" && since != null && since > RELOCK_AFTER_MS) locked = true
                    stoppedAt = null
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(lifecycle) {
        lifecycle.currentStateFlow.collect { if (it == Lifecycle.State.RESUMED) repository.generateRecurring(today()) }
    }

    ExpenserTheme {
        when (locked) {
            null -> Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {}
            true -> LockScreen(onUnlocked = { locked = false })
            false -> AppContent(
                repository, navigator, appVersion,
                update = update.takeUnless { updateDismissed },
                onUpdateFound = { update = it; updateDismissed = false },
                onDismissUpdate = { updateDismissed = true },
            )
        }
    }
}

private const val LOADING = "\u0000loading"

private fun nowMs(): Long = Clock.System.now().toEpochMilliseconds()

@Composable
private fun AppContent(
    repository: ExpenserRepository,
    navigator: Navigator,
    appVersion: String,
    update: UpdateInfo?,
    onUpdateFound: (UpdateInfo) -> Unit,
    onDismissUpdate: () -> Unit,
) {
    PlatformBackHandler(enabled = navigator.canGoBack) { navigator.back() }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        AnimatedContent(
            targetState = navigator.current,
            transitionSpec = {
                val dir = if (navigator.forward) 1 else -1
                (slideInHorizontally(tween(320)) { w -> dir * w / 5 } + fadeIn(tween(220))) togetherWith
                    (slideOutHorizontally(tween(320)) { w -> -dir * w / 5 } + fadeOut(tween(180)))
            },
            label = "screens",
        ) { screen ->
            val back: () -> Unit = { navigator.back() }
            when (screen) {
                Screen.Month -> MonthScreen(
                    repository = repository,
                    month = navigator.month,
                    onMonthChange = { navigator.month = it },
                    onAdd = { navigator.push(Screen.Edit()) },
                    onOpenCategory = { navigator.push(Screen.CategoryDetail(it, navigator.month)) },
                    onSearch = { navigator.push(Screen.AllEntries) },
                    onSettings = { navigator.push(Screen.Settings) },
                    update = update,
                    onDismissUpdate = onDismissUpdate,
                )
                is Screen.Edit -> EntryScreen(repository, screen.entryId, screen.presetCategoryId, onDone = back)
                is Screen.CategoryDetail -> CategoryScreen(
                    repository = repository,
                    rootId = screen.rootId,
                    month = screen.month,
                    onBack = back,
                    onOpenEntry = { navigator.push(Screen.Edit(entryId = it)) },
                    onAdd = { navigator.push(Screen.Edit(presetCategoryId = screen.rootId)) },
                )
                Screen.Settings -> SettingsScreen(
                    repository = repository,
                    appVersion = appVersion,
                    onBack = back,
                    onCategories = { navigator.push(Screen.Categories) },
                    onRecurring = { navigator.push(Screen.RecurringList) },
                    onUpdateFound = onUpdateFound,
                )
                Screen.Categories -> CategoriesScreen(repository, onBack = back) { id, kind, parent ->
                    navigator.push(Screen.CategoryEdit(id, kind, parent))
                }
                is Screen.CategoryEdit -> CategoryEditScreen(repository, screen.categoryId, screen.kind, screen.parentId, onDone = back)
                Screen.RecurringList -> RecurringListScreen(repository, onBack = back) { navigator.push(Screen.RecurringEdit(it)) }
                is Screen.RecurringEdit -> RecurringEditScreen(repository, screen.recurringId, onDone = back)
                Screen.AllEntries -> AllEntriesScreen(repository, onBack = back) { navigator.push(Screen.Edit(entryId = it)) }
            }
        }
    }
}

/** True while the on-screen text keyboard is shown (always false on desktop). */
@Composable
expect fun imeVisible(): Boolean
