package app.expenser.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.expenser.data.ExpenserRepository
import app.expenser.data.UpdateState
import app.expenser.data.Updater
import app.expenser.domain.Budgets
import app.expenser.domain.Category
import app.expenser.domain.Entry
import app.expenser.domain.Favourite
import app.expenser.domain.ImportFile
import app.expenser.domain.ImportProblem
import app.expenser.domain.ImportReady
import app.expenser.domain.ImportResult
import app.expenser.domain.Kind
import app.expenser.domain.Money
import app.expenser.domain.MonthKey
import app.expenser.domain.Recurring
import app.expenser.domain.Reminder
import app.expenser.domain.Trends
import app.expenser.resources.Res
import app.expenser.resources.all_spending
import app.expenser.resources.budget_alert_near
import app.expenser.resources.budget_alert_over
import app.expenser.resources.budget_alert_over_private
import app.expenser.resources.change_favourite
import app.expenser.resources.change_next_ones
import app.expenser.resources.changes_not_saved
import app.expenser.resources.due_tomorrow
import app.expenser.resources.entries_changed
import app.expenser.resources.entries_deleted
import app.expenser.resources.entries_imported
import app.expenser.resources.entry_added
import app.expenser.resources.entry_not_saved
import app.expenser.resources.favourite_removed
import app.expenser.resources.favourite_stays
import app.expenser.resources.import_nothing
import app.expenser.resources.keep_editing
import app.expenser.resources.missing_since
import app.expenser.resources.missing_since_hint
import app.expenser.resources.months
import app.expenser.resources.next_ones_stay
import app.expenser.resources.undo
import kotlin.random.Random
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.todayIn
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.getStringArray

sealed interface Screen {
    data object Month : Screen
    data class Edit(
        val entryId: String? = null,
        val presetCategoryId: String? = null,
        val presetKind: Kind = Kind.EXPENSE,
        val copyOfId: String? = null,
        /** Starts with what this favourite holds. */
        val favourite: Favourite? = null,
        /** The day of a new entry; null for today. */
        val date: LocalDate? = null,
    ) : Screen
    data object Trends : Screen
    data object Ask : Screen
    /** [tagId] starts with everything that has this tag. */
    data class Reports(val month: MonthKey, val tagId: String? = null) : Screen
    data class CategoryDetail(val categoryId: String, val month: MonthKey) : Screen
    /** [atData] opens it at the part about backups. */
    data class Settings(val atData: Boolean = false) : Screen
    data object Privacy : Screen
    data object Licences : Screen
    data class LicenceText(val licence: Licence) : Screen
    data object Categories : Screen
    data class CategoryEdit(val categoryId: String?, val kind: Kind, val parentId: String?) : Screen
    data object RecurringList : Screen
    /** [suggestion] fills in the form of a new one. */
    data class RecurringEdit(val recurringId: String?, val suggestion: Recurring? = null) : Screen
    /** The entries behind a fact in Trends. */
    data class Entries(val title: String, val ids: Set<String>) : Screen
    /** [month] starts with the entries of that month. */
    data class AllEntries(val month: MonthKey? = null) : Screen
    data object Tags : Screen
    data class TagDetail(val tagId: String) : Screen
    data object Goals : Screen
    data object Budgets : Screen
    data class GoalDetail(val goalId: String) : Screen
    data class GoalEdit(val goalId: String?) : Screen
    data class Import(val file: ImportFile) : Screen
    /** Only for a new app. */
    data class Setup(val step: SetupStep) : Screen
}

/** Has a button at the bottom. */
private val Screen.isForm: Boolean
    get() = this is Screen.Edit || this is Screen.RecurringEdit || this is Screen.CategoryEdit || this is Screen.GoalEdit || this is Screen.Import || this == Screen.Ask

/**
 * A screen that was opened. Its [id] keeps what was scrolled there while other screens cover it, and [kept] what was typed
 * and chosen. [from] is the id of the screen that opened it, which can be gone when a closed form is opened again.
 */
class Place(val id: Int, val screen: Screen, internal val kept: HashMap<String, Any> = HashMap(), internal val from: Int? = null) {
    /** A category that was made for this screen on the one over it, until it was taken. */
    internal var newCategoryId by mutableStateOf<String?>(null)
}

/** Takes the category that was made for this form, on a screen that it opened. */
@Composable
internal fun OnNewCategory(onTake: (String) -> Unit) {
    val place = LocalPlace.current ?: return
    LaunchedEffect(place.newCategoryId) {
        onTake(place.newCategoryId ?: return@LaunchedEffect)
        place.newCategoryId = null
    }
}

private val LocalPlace = staticCompositionLocalOf<Place?> { null }

private val LocalIsShown = compositionLocalOf { true }

/** Takes the back key. While the screens change, only the one that comes gets it, not the one that goes or is covered. */
@Composable
internal fun ScreenBackHandler(enabled: Boolean, onBack: () -> Unit) {
    PlatformBackHandler(enabled && LocalIsShown.current, onBack)
}

/** Like remember, but for as long as the screen is open: another screen may cover it, or the app lock. Every [key] is used once on a screen. */
@Composable
fun <T : Any> rememberOnScreen(key: String, init: () -> T): T {
    val place = LocalPlace.current
    @Suppress("UNCHECKED_CAST")
    return remember(place) { (if (place == null) init() else place.kept.getOrPut(key, init)) as T }
}

/** A tiny back stack, with what has to outlive the window: the month being viewed and whether the app is locked. */
class Navigator {
    // Not from zero: the system gives back what was scrolled on screens of an app that it ended, and those are gone.
    private var opened = Random.nextInt(1_000_000_000)
    private val stack = mutableStateListOf(Place(opened, Screen.Month))
    var forward by mutableStateOf(true)
        private set
    var month by mutableStateOf(MonthKey.of(today()))
    private var currentMonth = month

    /** Null while the current month is on screen. */
    internal val chosenMonth: MonthKey? get() = month.takeIf { it != currentMonth }

    /** Null until it is known whether the app starts locked. */
    internal var locked by mutableStateOf<Boolean?>(null)
    internal var leftAt: Long? = null

    /** Goes along to a new month when the one that was current is on screen. */
    fun startDay(day: LocalDate) {
        val now = MonthKey.of(day)
        if (month == currentMonth) month = now
        currentMonth = now
    }

    /** After a long time [away] the current month is on screen again: a new entry goes into the month that is. */
    internal fun cameBack(away: Long) {
        if (away > MONTH_KEPT_MS && !canGoBack) month = currentMonth
    }

    private var lastAdded: Pair<LocalDate, Long>? = null

    /** The day of the entry that was added a moment ago. */
    internal var recentDay: LocalDate?
        get() = lastAdded?.takeIf { (_, at) -> sinceBootMs() - at < RECENT_DAY_MS }?.first
        set(value) { lastAdded = value?.let { it to sinceBootMs() } }

    val place: Place get() = stack.last()
    val current: Screen get() = place.screen

    /** The month that is seen when a form closes: the page of a category can be of another one than the first screen. */
    internal val monthBehind: MonthKey get() = stack.firstNotNullOfOrNull { it.screen as? Screen.CategoryDetail }?.month ?: month

    /** Forgets the state of a screen that was closed. Set by the app. */
    var onClosed: (Place) -> Unit = {}
    val canGoBack: Boolean get() = stack.size > 1

    /** The last one receives the keys that nothing on screen used. During a transition there are two screens. */
    val keys = mutableListOf<(KeyEvent) -> Boolean>()

    fun push(screen: Screen, kept: HashMap<String, Any> = HashMap(), from: Int? = place.id) {
        forward = true
        stack.add(Place(++opened, screen, kept, from))
    }

    /** The forms for entries that are open, also when other screens cover them. */
    internal val entryPlaces: List<Place> get() = stack.filter { it.screen is Screen.Edit }

    fun back(): Boolean {
        if (stack.size <= 1) return false
        forward = false
        onClosed(stack.removeAt(stack.lastIndex))
        return true
    }

    /** Opens a screen that was closed with everything that was typed and chosen there. */
    fun reopen(closed: Place) = push(closed.screen, closed.kept, closed.from)

    /** Closes the form of a new category and hands the category to the form that asked for it, if that is still there. */
    internal fun made(categoryId: String) {
        val from = place.from
        back()
        if (place.id == from) place.newCategoryId = categoryId
    }

    /** Closes the form of a goal that was deleted, if it is still open, and the goal's own page. */
    internal fun goalDeleted(id: String) {
        while (current == Screen.GoalEdit(id) || current == Screen.GoalDetail(id)) back()
    }

    /** Shows [screen] instead of the current one; going back skips the current one. */
    fun replace(screen: Screen) {
        forward = true
        val closed = place
        stack[stack.lastIndex] = Place(++opened, screen)
        onClosed(closed)
    }

    /** Puts the first step of the setup in front of the month, but behind what was opened from outside the app. */
    fun startSetup() {
        if (stack.none { it.screen is Screen.Setup }) stack.add(1, Place(++opened, Screen.Setup(SetupStep.entries.first())))
    }

    /** Leaves the setup from any of its steps. */
    fun endSetup() {
        forward = true
        stack.filter { it.screen is Screen.Setup }.forEach { stack.remove(it); onClosed(it) }
    }

    /** What went wrong outside the app, until it was said. */
    internal var notice by mutableStateOf<StringResource?>(null)

    /** Shows what is in a file that another app shared. */
    fun receive(result: ImportResult) = when (result) {
        is ImportReady -> if (current is Screen.Import) replace(Screen.Import(result.file)) else push(Screen.Import(result.file))
        is ImportProblem -> notice = result.message
    }

    /** Opens the form for a new entry, unless one is open already and may have been filled in. */
    fun newEntry(kind: Kind = Kind.EXPENSE) {
        val open = current as? Screen.Edit
        if (open == null || open.entryId != null) push(Screen.Edit(presetKind = kind))
    }
}

fun today(): LocalDate = Clock.System.todayIn(TimeZone.currentSystemDefault())

/** The day of an entry that is added while [month] is on screen: the one closest to [today]. Null for today itself. */
internal fun dayIn(month: MonthKey, today: LocalDate): LocalDate? =
    if (month.contains(today)) null else today.coerceIn(month.firstDay, month.lastDay)

/** The current day. When it changes, everything on screen is drawn again. */
val LocalDay = staticCompositionLocalOf { today() }

/** Also right after midnight, and when the app was in memory for days. */
@Composable
private fun currentDay(lifecycle: Lifecycle): State<LocalDate> {
    val day = remember { mutableStateOf(today()) }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                day.value = today()
                val zone = TimeZone.currentSystemDefault()
                delay(day.value.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone) - Clock.System.now() + 1.seconds)
            }
        }
    }
    return day
}

@Composable
expect fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit)

/** Re-lock after the app has been in the background this long. */
private const val RELOCK_AFTER_MS = 30_000L

/** Another month than the current one stays on screen for this long while the app is in the background. */
internal const val MONTH_KEPT_MS = 60 * 60_000L

/** And the day of the last new entry is offered for this long. */
private const val RECENT_DAY_MS = 10 * 60_000L

/** Two taps within this time are one. */
internal const val DOUBLE_TAP_MS = 700L

/** The same while the user is in the camera or a file picker that the app opened. */
private const val RELOCK_AFTER_PICKER_MS = 5 * 60_000L

@Composable
fun App(
    repository: ExpenserRepository,
    navigator: Navigator = remember { Navigator() },
    appVersion: String = "",
    /** Whether the database is encrypted; null where it never is. */
    encrypted: Boolean? = null,
    updater: Updater? = null,
) {
    val lockSetting by repository.settingFlow(ExpenserRepository.LOCK_KEY).collectAsState(initial = LOADING)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val day by currentDay(lifecycle)

    // Optional, when the app is opened, but once a day is enough. The only thing the app uses the network for.
    LaunchedEffect(updater, day) {
        if (updater == null) return@LaunchedEffect
        // Without a connection it is tried again the next time the app is opened.
        lifecycle.currentStateFlow.map { it.isAtLeast(Lifecycle.State.STARTED) }.distinctUntilChanged().first { shown ->
            if (shown && repository.setting(ExpenserRepository.UPDATE_AUTO_KEY) != "0") updater.check(fetch = true)
            shown && updater.state.value != UpdateState.CheckFailed
        }
    }

    var started by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (repository.isNew()) navigator.startSetup()
        // Together with the first screen. A moment later would be one more empty picture.
        if (navigator.locked == null) navigator.locked = repository.setting(ExpenserRepository.LOCK_KEY) == "1"
        started = true
        snapshotFlow { day }.collect { repository.startDay(it) }
    }
    LaunchedEffect(day) { navigator.startDay(day) }
    // Also when Android made the window again after a long time away, which is when ON_START forgets the answer.
    LaunchedEffect(lockSetting) {
        if (navigator.locked == null && lockSetting != LOADING) navigator.locked = lockSetting == "1"
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> navigator.leftAt = sinceBootMs()
                Lifecycle.Event.ON_START -> {
                    val since = navigator.leftAt?.let { sinceBootMs() - it }
                    val allowed = if (OwnPicker.isOpen) RELOCK_AFTER_PICKER_MS else RELOCK_AFTER_MS
                    if (since != null && since > allowed) {
                        // The setting is not known yet when Android made the window again; the first value decides then.
                        if (lockSetting == "1") navigator.locked = true else if (lockSetting == LOADING) navigator.locked = null
                    }
                    if (since != null) navigator.cameBack(since)
                    navigator.leftAt = null
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    // Kept here, so that the app lock leaves every screen as it was.
    val states = key(navigator) { rememberSaveableStateHolder() }

    HideInRecents(hidden = lockSetting == "1")

    ExpenserTheme {
        when (navigator.locked.takeIf { started }) {
            null -> Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {}
            true -> LockScreen(onUnlocked = { navigator.locked = false })
            false -> CompositionLocalProvider(LocalDay provides day) {
                AppContent(repository, navigator, states, appVersion, encrypted, rememberUpdateControl(updater, repository, appVersion, day))
            }
        }
    }
}

internal const val LOADING = "\u0000loading"

@Composable
private fun AppContent(
    repository: ExpenserRepository,
    navigator: Navigator,
    states: SaveableStateHolder,
    appVersion: String,
    encrypted: Boolean?,
    updates: UpdateControl,
) {
    PlatformBackHandler(enabled = navigator.canGoBack) { navigator.back() }
    // Messages about something done on a screen that has closed since.
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val nameOf = categoryNameResolver()
    val language = currentLanguage()
    val day = LocalDay.current
    val advice by remember(repository, day) { repository.backupAdvice(day) }.collectAsState(initial = null)

    suspend fun offer(message: String, action: StringResource, onAction: suspend () -> Unit) {
        snackbar.currentSnackbarData?.dismiss()
        val answer = snackbar.showSnackbar(message, getString(action), duration = SnackbarDuration.Long)
        if (answer == SnackbarResult.ActionPerformed) onAction()
    }

    suspend fun offerUndo(message: String, undo: suspend () -> Unit) = offer(message, Res.string.undo, undo)

    suspend fun offerUndoOfDelete(ids: List<String>) =
        offerUndo(getPluralString(Res.plurals.entries_deleted, ids.size, ids.size.toString())) { repository.restoreEntries(ids) }

    /** Leaves a form that was filled in, with a way back to it. */
    fun leaveUnsaved(form: Place, message: StringResource) {
        if (form != navigator.place) return
        navigator.back()
        scope.launch { offer(getString(message), Res.string.keep_editing) { navigator.reopen(form) } }
    }

    // The screens can be gone by the time that something fails.
    val say: (StringResource) -> Unit = remember {
        { text ->
            scope.launch {
                snackbar.currentSnackbarData?.dismiss()
                snackbar.showSnackbar(getString(text), duration = SnackbarDuration.Long)
            }
        }
    }
    val store = remember { Storing(scope, say) }

    fun changeEntries(before: List<Entry>, after: List<Entry>) = store {
        repository.changeEntries(after)
        offerUndo(getPluralString(Res.plurals.entries_changed, after.size, after.size.toString())) { repository.changeEntries(before) }
    }

    fun deleteEntries(ids: List<String>) = store { offerUndoOfDelete(repository.deleteEntries(ids)) }

    /** "Added: Rent, $800.00", and the day when it is not where one would look. */
    suspend fun addedText(entry: Entry, withDay: Boolean = false): String {
        val name = entry.description.ifBlank { repository.categories.first().firstOrNull { it.id == entry.categoryId }?.let(nameOf).orEmpty() }
        val date = if (withDay) ", " + DateWords(getStringArray(Res.array.months), language).date(entry.date, withYear = entry.date.year != day.year) else ""
        return getString(Res.string.entry_added, name, Money.format(entry.amountCents, language) + date)
    }

    /** The budgets that an entry crossed, whether an amount that goes on should change with it, and where it went when that is out of sight. */
    fun afterSaving(saved: SavedEntry) = store {
        val added = saved.added
        if (added != null) navigator.recentDay = added.date
        // Shown here, so tomorrow's notification does not have to repeat it.
        if (saved.budgets.isNotEmpty()) repository.markReminded(saved.budgets)
        val elsewhere = added?.takeIf { MonthKey.of(it.date) != navigator.monthBehind }
        val lines = listOfNotNull(elsewhere?.let { addedText(it, withDay = true) }) + saved.budgets.map { budgetText(it, language, nameOf) }
        val rule = saved.rule
        val favourite = saved.favourite
        if (rule != null) {
            offer((lines + getString(Res.string.next_ones_stay, Money.format(rule.amountCents, language))).joinToString("\n"), Res.string.change_next_ones) {
                repository.recurringById(rule.id)?.let { repository.saveRecurring(it.copy(amountCents = saved.cents), today()) }
            }
        } else if (favourite?.amountCents != null) {
            offer((lines + getString(Res.string.favourite_stays, Money.format(favourite.amountCents, language))).joinToString("\n"), Res.string.change_favourite) {
                repository.saveFavourite(favourite.copy(amountCents = saved.cents))
            }
        } else if (lines.isNotEmpty()) {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(lines.joinToString("\n"), duration = SnackbarDuration.Long)
        }
    }

    fun removeFavourite(f: Favourite) = store {
        repository.deleteFavourite(f.id)
        offerUndo(getString(Res.string.favourite_removed)) { repository.saveFavourite(f) }
    }

    var lastAdded by remember { mutableStateOf(0L) }

    fun addFavourite(f: Favourite) {
        val cents = f.amountCents ?: return navigator.push(Screen.Edit(favourite = f))
        // A double tap is not two purchases.
        val time = sinceBootMs()
        if (time - lastAdded < DOUBLE_TAP_MS) return
        lastAdded = time
        store {
            val entry = Entry(ExpenserRepository.newId(), cents, f.kind, f.categoryId, f.description, today())
            val crossed = repository.budgetsCrossedBy { repository.saveEntry(entry) }
            if (crossed.isNotEmpty()) repository.markReminded(crossed)
            val lines = listOf(addedText(entry)) + crossed.map { budgetText(it, language, nameOf) }
            offerUndo(lines.joinToString("\n")) { repository.deleteEntry(entry.id) }
        }
    }

    LaunchedEffect(navigator.notice) {
        val text = navigator.notice ?: return@LaunchedEffect
        snackbar.currentSnackbarData?.dismiss()
        snackbar.showSnackbar(getString(text), duration = SnackbarDuration.Long)
        navigator.notice = null
    }

    SideEffect {
        navigator.onClosed = {
            states.removeState(it.id)
            // Going back from the first step is a way to say no, too.
            if (it.screen == Screen.Setup(SetupStep.entries.first())) store { repository.putSetting(ExpenserRepository.SETUP_KEY, "1") }
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        AnimatedContent(
            targetState = navigator.place,
            transitionSpec = {
                val dir = if (navigator.forward) 1 else -1
                (slideInHorizontally(tween(320)) { w -> dir * w / 5 } + fadeIn(tween(220))) togetherWith
                    (slideOutHorizontally(tween(320)) { w -> -dir * w / 5 } + fadeOut(tween(180)))
            },
            label = "screens",
        ) { place ->
            val isShown = place == navigator.place
            // Something that a second tap started, or that took a while, must not close the screen behind this one, too.
            fun close(how: () -> Unit) { if (place == navigator.place) how() }
            val back = { close { navigator.back() } }
            CompositionLocalProvider(
                LocalPlace provides place, LocalIsShown provides isShown, LocalMessage provides say, LocalMessages provides snackbar.takeIf { isShown },
            ) { states.SaveableStateProvider(place.id) { Box(if (isShown) Modifier else Modifier.untouchable()) { when (val screen = place.screen) {
                Screen.Month -> MonthScreen(
                    repository = repository,
                    month = navigator.month,
                    onMonthChange = { navigator.month = it },
                    onAdd = { navigator.push(Screen.Edit(date = dayIn(navigator.month, day))) },
                    onOpenCategory = { navigator.push(Screen.CategoryDetail(it, navigator.month)) },
                    onOpenGoal = { navigator.push(Screen.GoalDetail(it)) },
                    onAddFavourite = ::addFavourite,
                    onChangeFavourite = { navigator.push(Screen.Edit(favourite = it)) },
                    onMoveFavourite = { store { repository.putFavouriteFirst(it) } },
                    onRemoveFavourite = ::removeFavourite,
                    onSearch = { navigator.push(Screen.AllEntries()) },
                    onOpenMonth = { navigator.push(Screen.AllEntries(navigator.month)) },
                    onTrends = { navigator.push(Screen.Trends) },
                    onBudgets = { navigator.push(Screen.Budgets) },
                    onSettings = { navigator.push(Screen.Settings()) },
                    onBackups = { navigator.push(Screen.Settings(atData = true)) },
                    updates = updates,
                    advice = advice,
                    onDismissAdvice = { store { repository.putSetting(ExpenserRepository.BACKUP_ADVICE_KEY, day.toString()) } },
                )
                is Screen.Edit -> EntryScreen(
                    repository, screen.entryId, screen.presetCategoryId,
                    onDone = back,
                    presetKind = screen.presetKind,
                    copyOfId = screen.copyOfId,
                    favourite = screen.favourite,
                    presetDate = screen.date,
                    recentDay = navigator.recentDay.takeIf { screen.entryId == null },
                    onUnsaved = { leaveUnsaved(place, if (screen.entryId == null) Res.string.entry_not_saved else Res.string.changes_not_saved) },
                    onDuplicate = { navigator.replace(Screen.Edit(copyOfId = it)) },
                    onDeleted = { store { offerUndoOfDelete(listOf(it)) } },
                    onOpenRecurring = { navigator.push(Screen.RecurringEdit(it)) },
                    onNewCategory = { kind, parent -> navigator.push(Screen.CategoryEdit(null, kind, parent)) },
                    onSaved = ::afterSaving,
                    keyHandlers = navigator.keys,
                )
                Screen.Trends -> TrendsScreen(
                    repository,
                    onBack = back,
                    onReports = { navigator.push(Screen.Reports(navigator.month)) },
                    onOpenCategory = { id, month -> navigator.push(Screen.CategoryDetail(id, month)) },
                    onOpenEntries = { title, entries -> navigator.push(Screen.Entries(title, entries.mapTo(HashSet()) { it.id })) },
                    onRecurring = { navigator.push(Screen.RecurringEdit(null, it)) },
                    onAsk = { navigator.push(Screen.Ask) },
                )
                Screen.Ask -> AskScreen(repository, onClose = back)
                is Screen.Reports -> ReportsScreen(repository, screen.month, onBack = back, initialTagId = screen.tagId)
                is Screen.CategoryDetail -> CategoryScreen(
                    repository = repository,
                    categoryId = screen.categoryId,
                    month = screen.month,
                    onBack = back,
                    onOpenEntry = { navigator.push(Screen.Edit(entryId = it)) },
                    onOpenCategory = { navigator.push(Screen.CategoryDetail(it, screen.month)) },
                    onAdd = { navigator.push(Screen.Edit(presetCategoryId = screen.categoryId, date = dayIn(screen.month, day))) },
                    onChange = ::changeEntries,
                    onDelete = ::deleteEntries,
                )
                is Screen.Settings -> SettingsScreen(
                    repository = repository,
                    atData = screen.atData,
                    appVersion = appVersion,
                    encrypted = encrypted,
                    onBack = back,
                    onCategories = { navigator.push(Screen.Categories) },
                    onBudgets = { navigator.push(Screen.Budgets) },
                    onRecurring = { navigator.push(Screen.RecurringList) },
                    onGoals = { navigator.push(Screen.Goals) },
                    onTags = { navigator.push(Screen.Tags) },
                    onImport = { navigator.push(Screen.Import(it)) },
                    onReports = { navigator.push(Screen.Reports(navigator.month)) },
                    onPrivacy = { navigator.push(Screen.Privacy) },
                    onLicences = { navigator.push(Screen.Licences) },
                    updates = updates,
                )
                Screen.Privacy -> PrivacyScreen(encrypted, onBack = back)
                Screen.Licences -> LicencesScreen(onBack = back) { navigator.push(Screen.LicenceText(it)) }
                is Screen.LicenceText -> LicenceScreen(screen.licence, onBack = back)
                Screen.Budgets -> BudgetsScreen(repository, onBack = back) { navigator.push(Screen.CategoryEdit(null, Kind.EXPENSE, null)) }
                Screen.Categories -> CategoriesScreen(repository, onBack = back) { id, kind, parent ->
                    navigator.push(Screen.CategoryEdit(id, kind, parent))
                }
                is Screen.CategoryEdit -> CategoryEditScreen(
                    repository, screen.categoryId, screen.kind, screen.parentId, onDone = back,
                    onUnsaved = { leaveUnsaved(place, Res.string.changes_not_saved) },
                    onSaved = { close { navigator.made(it) } },
                )
                Screen.RecurringList -> RecurringListScreen(repository, onBack = back) { navigator.push(Screen.RecurringEdit(it)) }
                is Screen.RecurringEdit -> RecurringEditScreen(
                    repository, screen.recurringId, onDone = back, suggestion = screen.suggestion,
                    onUnsaved = { leaveUnsaved(place, Res.string.changes_not_saved) },
                ) { kind, parent -> navigator.push(Screen.CategoryEdit(null, kind, parent)) }
                is Screen.Entries -> EntriesScreen(
                    repository, screen.title, screen.ids, onBack = back,
                    onOpenEntry = { navigator.push(Screen.Edit(entryId = it)) },
                    onChange = ::changeEntries,
                    onDelete = ::deleteEntries,
                )
                is Screen.AllEntries -> AllEntriesScreen(
                    repository, screen.month, onBack = back,
                    onOpenEntry = { navigator.push(Screen.Edit(entryId = it)) },
                    onChange = ::changeEntries,
                    onDelete = ::deleteEntries,
                )
                Screen.Tags -> TagsScreen(repository, onBack = back) { navigator.push(Screen.TagDetail(it)) }
                is Screen.TagDetail -> TagScreen(
                    repository, screen.tagId, onBack = back,
                    onOpenEntry = { navigator.push(Screen.Edit(entryId = it)) },
                    onReport = { navigator.push(Screen.Reports(navigator.month, screen.tagId)) },
                    onChange = ::changeEntries,
                    onDelete = ::deleteEntries,
                )
                Screen.Goals -> GoalsScreen(repository, onBack = back, onAdd = { navigator.push(Screen.GoalEdit(null)) }) { navigator.push(Screen.GoalDetail(it)) }
                is Screen.GoalDetail -> GoalScreen(repository, screen.goalId, onBack = back) { navigator.push(Screen.GoalEdit(screen.goalId)) }
                is Screen.GoalEdit -> GoalEditScreen(
                    repository, screen.goalId, onDone = back, onUnsaved = { leaveUnsaved(place, Res.string.changes_not_saved) },
                ) { screen.goalId?.let(navigator::goalDeleted) }
                is Screen.Setup -> SetupScreen(
                    repository, screen.step,
                    onStep = { navigator.push(Screen.Setup(it)) },
                    onBack = back,
                    onDone = navigator::endSetup,
                    onImport = { navigator.push(Screen.Import(it)) },
                    onBudgets = { navigator.push(Screen.Budgets) },
                )
                is Screen.Import -> ImportScreen(
                    repository, screen.file, onDone = back,
                    onUnsaved = { leaveUnsaved(place, Res.string.changes_not_saved) },
                    onNewCategory = { navigator.push(Screen.CategoryEdit(null, it, null)) },
                ) { count ->
                    scope.launch {
                        snackbar.currentSnackbarData?.dismiss()
                        snackbar.showSnackbar(
                            if (count == 0) getString(Res.string.import_nothing) else getPluralString(Res.plurals.entries_imported, count, count.toString()),
                            duration = SnackbarDuration.Long,
                        )
                    }
                }
            } } } }
        }
        // Above the round button of the screens that have one.
        val isForm = navigator.current.isForm
        // A message about something else would lie over the keypad.
        LaunchedEffect(navigator.place) { if (isForm && navigator.forward) snackbar.currentSnackbarData?.dismiss() }
        val clear = when (navigator.current) {
            Screen.Month -> 120.dp
            is Screen.CategoryDetail, is Screen.Setup, Screen.Budgets, Screen.Goals, Screen.Tags, Screen.Categories, Screen.RecurringList -> 80.dp
            else -> 0.dp
        }
        // A form shows it itself.
        if (!isForm) Box(Modifier.fillMaxSize().safeDrawingPadding().padding(bottom = clear), contentAlignment = Alignment.BottomCenter) { MessageHost(snackbar) }
    }
}

/** "Tomorrow: Rent" and the amount, or null instead of the amount when it has to stay hidden. */
suspend fun upcomingText(reminder: Reminder.Upcoming, language: String, categories: List<Category>, hideAmounts: Boolean): Pair<String, String?> {
    val r = reminder.recurring
    val name = r.description.ifBlank { categories.firstOrNull { it.id == r.categoryId }?.let(loadCategoryNames()).orEmpty() }
    val amount = (if (r.kind == Kind.INCOME) "+" else "") + Money.format(r.amountCents, language)
    return getString(Res.string.due_tomorrow, name) to amount.takeUnless { hideAmounts }
}

/** "Nothing added since December 20" and what to do about it. */
suspend fun missingText(reminder: Reminder.Missing, language: String): Pair<String, String> =
    getString(Res.string.missing_since, DateWords(getStringArray(Res.array.months), language).date(reminder.since, withYear = false)) to
        getString(Res.string.missing_since_hint)

/** "Groceries: 85% of the budget used" or "Groceries: $12 over budget". */
suspend fun budgetText(reminder: Reminder.Budget, language: String, nameOf: (Category) -> String, hideAmounts: Boolean = false): String {
    val name = reminder.category?.let(nameOf) ?: getString(Res.string.all_spending)
    val status = reminder.status
    return when {
        !reminder.exceeded -> getString(Res.string.budget_alert_near, name, Money.percent(status.spentCents, status.budgetCents).toString())
        hideAmounts -> getString(Res.string.budget_alert_over_private, name)
        else -> getString(Res.string.budget_alert_over, name, Money.formatCompact(-status.remainingCents, language))
    }
}

/** True while the on-screen text keyboard is shown. */
@Composable
expect fun imeVisible(): Boolean
