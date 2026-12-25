package app.expenser.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.expenser.domain.Category
import app.expenser.domain.Entry
import app.expenser.domain.EntryLabel
import app.expenser.domain.Kind
import app.expenser.resources.Res
import app.expenser.resources.back
import app.expenser.resources.cancel
import app.expenser.resources.close
import app.expenser.resources.expense
import app.expenser.resources.income_kind
import app.expenser.resources.new_category
import app.expenser.resources.receipt
import app.expenser.resources.recurring_entry
import app.expenser.resources.save
import app.expenser.resources.save_failed
import app.expenser.resources.select
import app.expenser.resources.skip
import app.expenser.resources.spent
import app.expenser.resources.split_title
import app.expenser.resources.statement_choose
import app.expenser.resources.step_of
import app.expenser.resources.tag
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

// The building blocks of every screen. New screens use these, so that everything looks and behaves the same.

/** Content never gets wider than this, so that it stays readable on tablets and unfolded phones. */
fun Modifier.contentWidth(): Modifier = widthIn(max = 640.dp).fillMaxWidth()

/** The system bars and the camera cutout, which is at the side when the phone is turned. */
internal val screenInsets: WindowInsets
    @Composable get() = WindowInsets.systemBars.union(WindowInsets.displayCutout)

/**
 * A screen with cards in a list, and a round button when there is something to add.
 * [content] adds nothing until its data is there: that way the list comes back where it was after another screen.
 */
@Composable
fun ListScreen(
    title: String,
    onBack: () -> Unit,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
    addLabel: String = "",
    onAdd: (() -> Unit)? = null,
    snackbar: SnackbarHostState? = null,
    state: LazyListState = rememberLazyListState(),
    /** While something is being selected, the cross ends that. */
    closes: Boolean = false,
    content: LazyListScope.() -> Unit,
) {
    Scaffold(
        Modifier.screenName(title),
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = screenInsets,
        topBar = { BackTopBar(title, onBack, subtitle, closes, actions) },
        floatingActionButton = { if (onAdd != null) AddButton(addLabel, onAdd) },
        snackbarHost = { if (snackbar != null) MessageHost(snackbar) },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().consumeWindowInsets(padding).imePadding(),
            state = state,
            // The same while the button is hidden to select something, or the list would jump.
            contentPadding = cardPadding(padding, bottom = if (addLabel.isEmpty()) 32.dp else 96.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            content = content,
        )
    }
}

/** Screen readers say it when the screen opens. Some have no title until their data is there. */
internal fun Modifier.screenName(title: String): Modifier = if (title.isBlank()) this else semantics { paneTitle = title }

/** The space around the cards of a list, with [bottom] kept free below the last one. */
@Composable
fun cardPadding(insets: PaddingValues, bottom: Dp): PaddingValues {
    val direction = LocalLayoutDirection.current
    return PaddingValues(
        start = insets.calculateStartPadding(direction) + 16.dp,
        top = insets.calculateTopPadding() + 4.dp,
        end = insets.calculateEndPadding(direction) + 16.dp,
        bottom = insets.calculateBottomPadding() + bottom,
    )
}

/**
 * A screen to fill in, with the button to save always in reach at the bottom. [aboveSave] stays in reach too;
 * on a phone held sideways there is no height for that, so it goes beside the form (its argument is true then).
 */
@Composable
fun FormScreen(
    title: String,
    onClose: () -> Unit,
    canSave: Boolean,
    saver: Saver,
    onSave: () -> Unit,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
    saveLabel: String = stringResource(Res.string.save),
    aboveSave: (@Composable ColumnScope.(beside: Boolean) -> Unit)? = null,
    /** Takes the place of [onClose] while there is something to lose. */
    onUnsaved: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    // Before the fields: what is open in them closes first.
    ScreenBackHandler(enabled = onUnsaved != null) { onUnsaved?.invoke() }
    Scaffold(
        Modifier.screenName(title),
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = screenInsets,
        topBar = { BackTopBar(title, onUnsaved ?: onClose, subtitle, isForm = true, actions = actions) },
    ) { padding ->
        val form by rememberUpdatedState(content)
        // Moves to the other layout with everything in it when the phone is turned, also a photo on its way.
        val fields = remember(saver) {
            movableContentOf<Modifier> { modifier ->
                // A message belongs here: the button below is needed to try again.
                val messages = LocalMessages.current
                Box(modifier, contentAlignment = Alignment.BottomCenter) {
                    Column(
                        Modifier.fillMaxHeight().contentWidth().verticalScroll(rememberFormScroll()).padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) { form() }
                    if (messages != null) MessageHost(messages)
                    MessageHost(saver.snackbar)
                }
            }
        }
        // Measured without the keyboard, so that the form does not jump to another layout when it opens.
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
            val beside = aboveSave != null && maxHeight < 480.dp && maxWidth > maxHeight

            val controls: @Composable (Modifier) -> Unit = {
                Column(it.padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.Bottom) {
                    aboveSave?.invoke(this, beside)
                    if (saver.showsProgress) BusyLine(saver.busy)
                    PrimaryButton(saveLabel, onSave, enabled = canSave && !saver.busy)
                }
            }
            if (beside) {
                // A split screen or the outside of a flip phone is wider than high, too, but not by much.
                val side = minOf(320.dp, maxWidth / 2)
                Row(Modifier.fillMaxSize().imePadding()) {
                    fields(Modifier.weight(1f))
                    controls(Modifier.width(side).fillMaxHeight())
                }
            } else {
                Column(Modifier.fillMaxSize().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                    fields(Modifier.weight(1f))
                    controls(Modifier.contentWidth())
                }
            }
        }
    }
}

/** Where a form was scrolled to before another screen covered it, also when a part of it takes a moment to be there again. */
@Composable
private fun rememberFormScroll(): ScrollState {
    val scroll = rememberScrollState()
    // Read before the form is measured for the first time, which can cut it.
    val before = remember(scroll) { Snapshot.withoutReadObservation { scroll.value } }
    LaunchedEffect(scroll) {
        if (before > 0) withTimeoutOrNull(1.seconds) {
            snapshotFlow { scroll.maxValue }.first { it in before..<Int.MAX_VALUE }
            scroll.scrollTo(before)
        }
    }
    return scroll
}

/** Shown while something takes longer. */
@Composable
fun BusyLine(busy: Boolean) {
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 10.dp))
}

/**
 * Saves a form. Only once, also while the screen closes: a double tap must not add something twice.
 * When it fails, the form stays with everything in it and a message says so.
 */
@Stable
class Saver internal constructor(private val scope: CoroutineScope, internal val showsProgress: Boolean) {
    val snackbar = SnackbarHostState()
    var busy by mutableStateOf(false)
        private set

    fun save(failed: StringResource = Res.string.save_failed, block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                busy = false
                snackbar.showSnackbar(getString(failed))
            }
        }
    }
}

/** [showsProgress] is for what can take a while. */
@Composable
fun rememberSaver(showsProgress: Boolean = false): Saver {
    val scope = rememberCoroutineScope()
    return remember { Saver(scope, showsProgress) }
}

/** The messages of the whole app, for a form to show above its keypad and its button. Null on a form that is closing. */
internal val LocalMessages = compositionLocalOf<SnackbarHostState?> { null }

/** Where messages appear. With large text the button gets its own line. */
@Composable
internal fun MessageHost(state: SnackbarHostState) = SnackbarHost(state, Modifier.widthIn(max = 640.dp)) {
    Snackbar(it, actionOnNewLine = LocalDensity.current.fontScale > 1.3f)
}

/** Whether what a form holds, [values], has changed since it was [loaded]. */
@Composable
fun rememberIsChanged(loaded: Boolean, vararg values: Any?): Boolean {
    var before by rememberOnScreen("before") { mutableStateOf<List<Any?>?>(null) }
    val now = values.asList()
    LaunchedEffect(loaded) { if (loaded && before == null) before = now }
    return before != null && before != now
}

/** Shows a message at the bottom, whatever screen is open by then. */
val LocalMessage = staticCompositionLocalOf<(StringResource) -> Unit> { {} }

/** Starts what stores something outside a form. When that fails, on a full phone, a message says so and the app goes on. */
class Storing internal constructor(private val scope: CoroutineScope, private val say: (StringResource) -> Unit) {
    operator fun invoke(onFailed: () -> Unit = {}, block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                onFailed()
                say(Res.string.save_failed)
            }
        }
    }
}

@Composable
fun rememberStoring(): Storing {
    val scope = rememberCoroutineScope()
    val say = LocalMessage.current
    return remember(say) { Storing(scope, say) }
}

private const val SECOND_TAP_MS = 400L

/**
 * For buttons that take their own row away. The next row moves up under the finger, and a double tap must not take that one, too.
 * Remembered by the screen, as the row is gone after the first tap.
 */
internal class OneTap {
    private var last: Long? = null

    operator fun invoke(action: () -> Unit) {
        val time = sinceBootMs()
        if (last.let { it != null && time - it < SECOND_TAP_MS }) return
        last = time
        action()
    }
}

/** A screen that is on its way out still lies there for a moment. A second tap meant for the new one must not press anything on it. */
internal fun Modifier.untouchable(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
}

/** One step of several, with the way on always in reach at the bottom. Nothing in it has to be filled in. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StepScreen(
    step: Int,
    count: Int,
    icon: ImageVector,
    title: String,
    body: String,
    nextLabel: String,
    onNext: () -> Unit,
    /** Null on the first step. */
    onBack: (() -> Unit)?,
    /** Leaves all steps. Null on the last one, where that is the same as going on. */
    onSkip: (() -> Unit)?,
    /** False while something runs that leaving would cancel. Going back still works, should it take forever. */
    canLeave: Boolean,
    snackbar: SnackbarHostState,
    content: @Composable ColumnScope.() -> Unit,
) {
    // The button of the next step is in the same place: a double tap must not press that one, too.
    var isReady by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val first = withFrameMillis { it }
        while (withFrameMillis { it } - first < SECOND_TAP_MS) Unit
        isReady = true
    }
    Scaffold(
        Modifier.screenName(title),
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = screenInsets,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(Res.string.step_of, (step + 1).toString(), count.toString()), style = MaterialTheme.typography.titleMedium) },
                navigationIcon = {
                    if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(Res.string.back)) }
                },
                actions = { if (onSkip != null) TextButton(onClick = onSkip, enabled = canLeave) { Text(stringResource(Res.string.skip)) } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        bottomBar = {
            Box(Modifier.fillMaxWidth().windowInsetsPadding(screenInsets.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)), Alignment.Center) {
                PrimaryButton(
                    nextLabel, { if (isReady) onNext() },
                    Modifier.contentWidth().padding(horizontal = 16.dp, vertical = 8.dp), enabled = canLeave,
                )
            }
        },
        snackbarHost = { MessageHost(snackbar) },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Message(icon, title, body)
            Spacer(Modifier.height(24.dp))
            SectionCard(content = content)
        }
    }
}

/** An arrow leads back from a list; a cross closes a form without saving. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BackTopBar(title: String, onBack: () -> Unit, subtitle: String? = null, isForm: Boolean = false, actions: @Composable RowScope.() -> Unit) {
    TopAppBar(
        title = {
            Column {
                Text(title, Modifier.semantics { heading() }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) {
                    Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        navigationIcon = {
            IconButton(onClick = onBack) {
                if (isForm) Icon(Icons.Rounded.Close, stringResource(Res.string.close))
                else Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(Res.string.back))
            }
        },
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
    )
}

@Composable
private fun AddButton(label: String, onClick: () -> Unit) {
    FloatingActionButton(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
    ) { Icon(Icons.Rounded.Add, label) }
}

/** The main action of a screen, over its full width. */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Button(onClick, modifier.fillMaxWidth().heightIn(min = 52.dp), enabled, MaterialTheme.shapes.medium) {
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    OutlinedButton(onClick, modifier.fillMaxWidth().heightIn(min = 52.dp), enabled, MaterialTheme.shapes.medium) {
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

/** A rounded card for one part of a screen. */
@Composable
fun SectionCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = modifier.contentWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(20.dp), content = content)
    }
}

/** The heading of a card. [action] is a way to something that belongs to all of it. */
@Composable
fun SectionTitle(text: String, note: String? = null, action: String? = null, maxLines: Int = 1, onAction: () -> Unit = {}) {
    Row(Modifier.padding(bottom = if (action == null) 8.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            FieldLabel(text, maxLines = maxLines)
            if (note != null) Note(note)
        }
        if (action != null) TextButton(onClick = onAction) { Text(action) }
    }
}

/** The heading of a day, with what was [spent] that day. Screen readers say it as one line. */
@Composable
private fun DayTitle(date: String, spent: String?) {
    val said = listOfNotNull(date, spent?.let { "${stringResource(Res.string.spent)} $it" }).joinToString(", ")
    Row(
        Modifier.padding(bottom = 8.dp).clearAndSetSemantics { heading(); contentDescription = said },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Large text needs a second line: without its end, a date is another date.
        FieldLabel(date, Modifier.weight(1f), maxLines = 2)
        if (spent != null) {
            Spacer(Modifier.width(12.dp))
            Text(spent, style = MaterialTheme.typography.titleMedium.merge(Tabular), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The heading of a part of a form. */
@Composable
fun FieldLabel(text: String, modifier: Modifier = Modifier, maxLines: Int = 1) {
    Text(
        text,
        modifier.semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

/** A small explanation. */
@Composable
fun Note(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.bodySmall.merge(Tabular), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Stands where the content of a card would be. */
@Composable
fun EmptyText(text: String) {
    Text(text, Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun Divider() = HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

/** The size of what stands at the start of a row. */
val RowIcon = 40.dp

/** An icon at the start of a settings row. */
@Composable
fun SettingIcon(icon: ImageVector) {
    Box(
        Modifier.size(RowIcon).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(22.dp)) }
}

/** A row that leads somewhere or does something. */
@Composable
fun NavRow(
    title: String,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: @Composable () -> Unit = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null) },
    onClick: () -> Unit,
) = ListRow(Modifier.clickable(onClick = onClick), title, subtitle, leading, trailing)

/** A row that switches something on or off. */
@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    subtitle: String? = null,
    enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
    onChange: (Boolean) -> Unit,
) = ListRow(Modifier.toggleable(checked, enabled, Role.Switch, onValueChange = onChange), title, subtitle, leading) {
    Switch(checked = checked, enabled = enabled, onCheckedChange = null)
}

/** A row to tick. */
@Composable
fun CheckRow(title: String, checked: Boolean, subtitle: String? = null, onChange: (Boolean) -> Unit) =
    ListRow(Modifier.toggleable(checked, role = Role.Checkbox, onValueChange = onChange), title, subtitle, null) { Checkbox(checked, onCheckedChange = null) }

@Composable
private fun ListRow(
    modifier: Modifier,
    title: String,
    subtitle: String?,
    leading: (@Composable () -> Unit)?,
    trailing: @Composable () -> Unit,
) {
    Row(modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium)
            if (subtitle != null) Note(subtitle)
        }
        Spacer(Modifier.width(12.dp))
        trailing()
    }
}

/** An amount in a list. Income has a plus and is green. */
@Composable
fun AmountText(cents: Long, kind: Kind) {
    val income = kind == Kind.INCOME
    Text(
        (if (income) "+" else "") + money(cents),
        style = MaterialTheme.typography.titleMedium.merge(Tabular),
        color = if (income) LocalStatusColors.current.positive else MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
    )
}

/** One entry in a list, with small icons before the amount for a tag, a split purchase and a receipt. */
@Composable
fun EntryRow(
    entry: Entry,
    category: Category?,
    title: String,
    subtitle: String?,
    hasReceipt: Boolean,
    /** Null while nothing is being selected. */
    selected: Boolean? = null,
    onHold: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val tap = when {
        selected != null -> Modifier.toggleable(selected, role = Role.Checkbox) { onClick() }
        onHold != null -> Modifier.combinedClickable(onLongClickLabel = stringResource(Res.string.select), onLongClick = onHold, onClick = onClick)
        else -> Modifier.clickable(onClick = onClick)
    }
    Row(Modifier.fillMaxWidth().then(tap).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (selected == true) SelectedBadge() else if (category != null) CategoryBadge(category)
        if (selected == true || category != null) Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Note(subtitle)
        }
        Spacer(Modifier.width(12.dp))
        if (entry.recurringId != null) RowMark(Icons.Rounded.Repeat, stringResource(Res.string.recurring_entry))
        if (entry.tagIds.isNotEmpty()) RowMark(Icons.AutoMirrored.Outlined.Label, stringResource(Res.string.tag))
        if (entry.splitId != null) RowMark(Icons.AutoMirrored.Rounded.CallSplit, stringResource(Res.string.split_title))
        if (hasReceipt) RowMark(Icons.AutoMirrored.Rounded.ReceiptLong, stringResource(Res.string.receipt))
        AmountText(entry.amountCents, entry.kind)
    }
}

@Composable
private fun SelectedBadge() = Box(Modifier.size(RowIcon).background(MaterialTheme.colorScheme.primary, CircleShape), Alignment.Center) {
    Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.onPrimary)
}

/** The entries of one day in a list. With a [selection], holding one selects it. */
@Composable
fun DayCard(
    date: LocalDate,
    entries: List<Entry>,
    byId: Map<String, Category>,
    withReceipt: Set<String>,
    onOpenEntry: (String) -> Unit,
    selection: EntrySelection? = null,
) {
    val selected = selection?.ids
    val spent = entries.filter { it.kind == Kind.EXPENSE }
    SectionCard {
        DayTitle(formatDate(date), if (spent.size > 1) money(spent.sumOf { it.amountCents }) else null)
        entries.forEachIndexed { i, e ->
            if (i > 0) Divider()
            val category = byId[e.categoryId]
            val label = EntryLabel.of(e.description, category?.displayName(), category?.parentId?.let(byId::get)?.displayName())
            EntryRow(
                e, category, label.title, label.subtitle, hasReceipt = e.id in withReceipt,
                selected = selected?.contains(e.id),
                onHold = selection?.let { { it.start(e.id) } },
            ) { if (selected != null) selection.toggle(e.id) else onOpenEntry(e.id) }
        }
    }
}

@Composable
private fun RowMark(icon: ImageVector, description: String) =
    Icon(icon, description, Modifier.padding(end = 8.dp).size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)

/** A figure with its name, for the few numbers that matter most. */
@Composable
fun StatPill(
    label: String,
    amount: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurface,
    emphasised: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    Surface(
        modifier = modifier.clip(MaterialTheme.shapes.medium)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier.semantics(mergeDescendants = true) {}),
        shape = MaterialTheme.shapes.medium,
        color = if (emphasised) color.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            FitText(label, MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FitText(amount, MaterialTheme.typography.titleLarge.merge(Tabular), color = color)
        }
    }
}

/** One line that gets smaller rather than cut off, on a narrow phone or with large text: a shortened amount would be a wrong amount. */
@Composable
fun FitText(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface) {
    BasicText(
        text, modifier,
        style = style.copy(color = color),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = style.fontSize),
    )
}

/** A name to type. [error] says why it cannot be used. */
@Composable
fun NameField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, error: String? = null) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.take(40)) },
        label = { Text(label) },
        singleLine = true,
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
    )
}

/** How much of something is done, from 0 to 1. */
@Composable
fun ProgressLine(fraction: Float, color: Color) {
    val animated by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(700, easing = FastOutSlowInEasing))
    LinearProgressIndicator(
        progress = { animated },
        modifier = Modifier.fillMaxWidth().height(8.dp),
        color = color,
        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        strokeCap = StrokeCap.Round,
        gapSize = 0.dp,
        drawStopIndicator = {},
    )
}

/** Two or three options side by side. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> Choice(options: List<Pair<T, StringResource>>, selected: T, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(modifier.contentWidth()) {
        options.forEachIndexed { i, (option, label) ->
            SegmentedButton(
                selected = option == selected,
                onClick = { if (option != selected) onSelect(option) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
            ) { Text(stringResource(label), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable
fun KindChoice(selected: Kind, onSelect: (Kind) -> Unit) =
    Choice(listOf(Kind.EXPENSE to Res.string.expense, Kind.INCOME to Res.string.income_kind), selected, onSelect = onSelect)

/** Categories in a menu, each followed by its sub-categories, after [noneLabel] for no choice. */
@Composable
fun CategoryMenu(
    open: Boolean,
    onDismiss: () -> Unit,
    noneLabel: String,
    categories: List<Category>,
    onNew: (() -> Unit)? = null,
    onLines: (() -> Unit)? = null,
    onSelect: (String?) -> Unit,
) {
    DropdownMenu(expanded = open, onDismissRequest = onDismiss) {
        MenuItem(noneLabel) { onDismiss(); onSelect(null) }
        if (onLines != null) MenuItem(stringResource(Res.string.statement_choose)) { onDismiss(); onLines() }
        if (onNew != null) MenuItem(stringResource(Res.string.new_category), { Box(Modifier.size(28.dp), Alignment.Center) { Icon(Icons.Rounded.Add, null) } }) { onDismiss(); onNew() }
        val below = categories.groupBy { it.parentId }
        below[null].orEmpty().forEach { top ->
            (listOf(top) + below[top.id].orEmpty()).forEach { c ->
                MenuItem(c.displayName(), { Box(Modifier.padding(start = if (c === top) 0.dp else 16.dp)) { CategoryBadge(c, size = 28.dp) } }) { onDismiss(); onSelect(c.id) }
            }
        }
    }
}

@Composable
fun MenuItem(text: String, icon: (@Composable () -> Unit)? = null, onClick: () -> Unit) =
    DropdownMenuItem(text = { Text(text) }, leadingIcon = icon, onClick = onClick)

/** Asks before doing something. [danger] is for what cannot be undone. */
@Composable
fun ConfirmDialog(title: String, body: String, confirm: String, onDismiss: () -> Unit, danger: Boolean = false, onConfirm: () -> Unit) {
    // Some stay while the screen behind them closes: a second tap would close one more.
    var confirmed by remember { mutableStateOf(false) }
    FormDialog(title, confirm, onDismiss, canConfirm = !confirmed, danger = danger, onConfirm = { confirmed = true; onConfirm() }) { Text(body) }
}

/** A dialog with something to fill in, choose or read. [confirm] is null when tapping the content is enough, [dismiss] when there is nothing to cancel. */
@Composable
fun FormDialog(
    title: String,
    confirm: String?,
    onDismiss: () -> Unit,
    canConfirm: Boolean = true,
    danger: Boolean = false,
    onConfirm: () -> Unit = {},
    dismiss: String? = stringResource(Res.string.cancel),
    /** False when [content] is a list that scrolls by itself. */
    scrolls: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Column(if (scrolls) Modifier.verticalScroll(rememberScrollState()) else Modifier, content = content) },
        confirmButton = {
            if (confirm != null) {
                val colors = if (danger) ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error) else ButtonDefaults.textButtonColors()
                TextButton(onClick = onConfirm, enabled = canConfirm, colors = colors) { Text(confirm) }
            }
        },
        dismissButton = dismiss?.let { { TextButton(onClick = onDismiss) { Text(it) } } },
    )
}

/**
 * A form that slides up over another one, for something that is part of it.
 * [aboveSave] stays in reach like on a [FormScreen], also beside the form on a phone held sideways.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FormSheet(
    title: String,
    onDismiss: () -> Unit,
    canSave: Boolean,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
    aboveSave: (@Composable ColumnScope.(beside: Boolean) -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surface) {
        BoxWithConstraints(modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)) {
            val beside = aboveSave != null && maxHeight < 480.dp && maxWidth > maxHeight
            val fields: @Composable ColumnScope.() -> Unit = {
                Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(16.dp), content = content)
            }
            val controls: @Composable ColumnScope.() -> Unit = {
                aboveSave?.invoke(this, beside)
                PrimaryButton(stringResource(Res.string.save), onSave, enabled = canSave)
            }
            if (beside) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(Modifier.weight(1f), Arrangement.spacedBy(16.dp), content = fields)
                    Column(Modifier.width(minOf(320.dp, this@BoxWithConstraints.maxWidth / 2)).fillMaxHeight(), Arrangement.spacedBy(8.dp), content = controls)
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) { fields(); controls() }
            }
        }
    }
}

/** An amount with its name at the start of the line. */
@Composable
fun TotalLine(label: String, amount: String, strong: Boolean = false) {
    val style = if (strong) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics(mergeDescendants = true) {}) {
        Text(label, style = style, color = if (strong) Color.Unspecified else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Text(amount, style = (if (strong) style else MaterialTheme.typography.titleMedium).merge(Tabular))
    }
}

/** A full-screen message with an icon, used before the app itself can be shown. */
@Composable
fun MessageScreen(icon: ImageVector, title: String, body: String? = null, actions: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(32.dp),
            Arrangement.Center,
            Alignment.CenterHorizontally,
        ) {
            Message(icon, title, body)
            Spacer(Modifier.height(32.dp))
            Column(Modifier.widthIn(max = 360.dp), Arrangement.spacedBy(8.dp), content = actions)
        }
    }
}

/** A large icon with a title and what it is about, in the middle of a screen. */
@Composable
private fun Message(icon: ImageVector, title: String, body: String?) {
    Box(Modifier.size(88.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), Alignment.Center) {
        Icon(icon, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
    }
    Spacer(Modifier.height(24.dp))
    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
    if (body != null) {
        Spacer(Modifier.height(12.dp))
        Text(
            body,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 480.dp),
        )
    }
}
