package app.expenser.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.expenser.data.ExpenserRepository
import app.expenser.domain.Calculator
import app.expenser.domain.Category
import app.expenser.domain.Entry
import app.expenser.domain.Favourite
import app.expenser.domain.Keypad
import app.expenser.domain.Kind
import app.expenser.domain.Money
import app.expenser.domain.Recurrence
import app.expenser.domain.Recurring
import app.expenser.domain.Reminder
import app.expenser.resources.Res
import app.expenser.resources.back
import app.expenser.resources.backspace
import app.expenser.resources.category
import app.expenser.resources.clear
import app.expenser.resources.delete
import app.expenser.resources.description
import app.expenser.resources.description_hint
import app.expenser.resources.duplicate
import app.expenser.resources.edit_entry
import app.expenser.resources.favourite
import app.expenser.resources.favourite_hint
import app.expenser.resources.general
import app.expenser.resources.new_category
import app.expenser.resources.new_entry
import app.expenser.resources.photo_failed
import app.expenser.resources.show_subcategories
import app.expenser.resources.split
import app.expenser.resources.sum_preview
import app.expenser.resources.today
import app.expenser.resources.yesterday
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EntryScreen(
    repository: ExpenserRepository,
    entryId: String?,
    presetCategoryId: String?,
    onDone: () -> Unit,
    presetKind: Kind = Kind.EXPENSE,
    /** Starts a new entry with everything but the date and the photos of this one. */
    copyOfId: String? = null,
    /** Starts a new entry with what this favourite holds. */
    favourite: Favourite? = null,
    /** The day of a new entry; null for today. */
    presetDate: LocalDate? = null,
    /** The day of the entry that was added just before this one. */
    recentDay: LocalDate? = null,
    /** Going back without saving what was typed. */
    onUnsaved: () -> Unit = onDone,
    onDuplicate: (String) -> Unit = {},
    onDeleted: (String) -> Unit = {},
    /** Opens the recurring entry that this one belongs to. */
    onOpenRecurring: (String) -> Unit = {},
    onNewCategory: (Kind, parentId: String?) -> Unit = { _, _ -> },
    onSaved: (SavedEntry) -> Unit = {},
    keyHandlers: MutableList<(KeyEvent) -> Boolean> = mutableListOf(),
) {
    val scope = rememberCoroutineScope()
    val store = rememberStoring()
    val once = remember { OneTap() }
    val categories by repository.categories.collectAsState(initial = emptyList())

    val day = LocalDay.current
    val form = rememberOnScreen(ENTRY_FORM) {
        EntryForm(
            entryId, favourite?.amountCents, favourite?.kind ?: presetKind, favourite?.categoryId ?: presetCategoryId, favourite?.description.orEmpty(), presetDate,
            loaded = entryId == null && copyOfId == null,
        ).also { if (it.loaded) it.before = it.filledIn(day) }
    }
    var expression by form::expression
    var kind by form::kind
    var categoryId by form::categoryId
    var description by form::description
    var openParentId by form::openParentId
    var tagIds by form::tagIds
    val parts = form.parts
    val receipts = form.receipts
    val date = form.picked ?: day
    var showDatePicker by remember { mutableStateOf(false) }
    val saver = rememberSaver()
    var partSheet by remember { mutableStateOf<PartEdit?>(null) }
    val favourites by repository.favourites.collectAsState(initial = emptyList())
    val rules by repository.recurring.collectAsState(initial = null)
    val tags by repository.tags.collectAsState(initial = emptyList())
    // On a trip, the next entry probably gets the same tag.
    var recentTags by remember { mutableStateOf(emptyList<String>()) }
    var tagging by remember { mutableStateOf(false) }
    val nextDay = remember { BringIntoViewRequester() }
    LaunchedEffect(Unit) { recentTags = repository.recentTagIds(today().minus(RECENT_TAG_DAYS, DateTimeUnit.DAY)) }

    LaunchedEffect(entryId, copyOfId) {
        val sourceId = entryId ?: copyOfId ?: return@LaunchedEffect
        if (form.loaded) return@LaunchedEffect
        val purchase = repository.purchase(sourceId)
        purchase.firstOrNull()?.let { e ->
            expression = Keypad.fromCents(purchase.sumOf { it.amountCents })
            form.isGiven = true
            kind = e.kind
            categoryId = e.categoryId
            description = e.description
            tagIds = e.tagIds
            purchase.drop(1).forEach { parts += SplitPart(if (entryId != null) it.id else ExpenserRepository.newId(), it.categoryId, it.amountCents) }
            if (entryId != null) {
                form.mainId = e.id
                form.picked = e.date
                form.recurringId = e.recurringId
                receipts.load(repository.receiptIds(e.id))
            }
        }
        form.before = form.filledIn(day)
        form.loaded = true
    }
    // Preset or loaded category decides the kind and which sub-category level is open.
    LaunchedEffect(categories, categoryId, form.loaded) {
        val c = categories.firstOrNull { it.id == categoryId } ?: return@LaunchedEffect
        kind = c.kind
        if (c.parentId != null) openParentId = c.parentId

        else if (categories.any { it.parentId == c.id } && openParentId == null && entryId == null) openParentId = c.id
    }

    // It can have moved along with its recurring entry, on the screen that was open over this one.
    LaunchedEffect(Unit) {
        val before = form.before?.takeIf { entryId != null && form.recurringId != null && it.date == (form.picked ?: day) } ?: return@LaunchedEffect
        val moved = repository.entry(form.mainId)?.date?.takeIf { it != before.date } ?: return@LaunchedEffect
        form.picked = moved
        form.before = before.copy(date = moved)
    }

    fun press(key: Char) {
        expression = Keypad.press(if (form.isGiven && key.isDigit()) "" else expression, key)
        form.isGiven = false
    }
    fun backspace() {
        expression = Keypad.backspace(expression)
        form.isGiven = false
    }
    fun pickDate(d: LocalDate) {
        form.picked = d.takeIf { it != day }
    }

    val amount = Calculator.evaluate(expression)
    // What the main category gets: everything the other parts do not take.
    val rest = amount?.let { it - parts.sumOf { p -> p.cents } }
    val canSave = form.loaded && receipts.coming.isEmpty() && rest != null && rest in 1..Money.MAX_CENTS && categoryId != null
    val isFavourite = favourites.firstOrNull {
        it.kind == kind && it.categoryId == categoryId && it.amountCents == amount?.takeIf { a -> a > 0 } &&
            it.description.equals(description.trim(), ignoreCase = true)
    }

    fun toggleFavourite() = store {
        if (isFavourite != null) repository.deleteFavourite(isFavourite.id)
        else repository.putFavouriteFirst(
            Favourite(ExpenserRepository.newId(), kind, categoryId ?: return@store, amount?.takeIf { it > 0 }, description.trim()),
        )
    }

    fun save() {
        val cents = rest ?: return
        val cat = categoryId ?: return
        if (!canSave) return
        saver.save {
            val main = Entry(
                id = form.mainId,
                amountCents = cents,
                kind = kind,
                categoryId = cat,
                description = description.trim(),
                date = date,
                recurringId = form.recurringId,
                tagIds = tagIds,
            )
            val crossed = repository.budgetsCrossedBy {
                repository.saveEntry(
                    main,
                    addReceipts = receipts.added,
                    removeReceipts = receipts.removed,
                    parts = parts.map { main.copy(id = it.id, amountCents = it.cents, categoryId = it.categoryId, recurringId = null) },
                    repeat = form.repeat,
                    repeatId = form.repeatId,
                    today = day,
                )
            }
            // A price that went up: the next ones would go on with the old one.
            val rule = form.recurringId?.takeIf { entryId != null && parts.isEmpty() && cents.toString() != form.before?.amount }
                ?.let { repository.recurringById(it) }?.takeIf { it.amountCents != cents && !it.paused && repository.isLastOf(it.id, date) }
                ?.takeIf { Recurrence.nextOccurrence(it, maxOf(day, date.plus(1, DateTimeUnit.DAY))) != null }
            // As it is now: it can have been removed here.
            val old = favourites.firstOrNull { it.id == favourite?.id }?.takeIf {
                isFavourite == null && it.amountCents != null && it.amountCents != cents && parts.isEmpty() && it.categoryId == cat && it.description == main.description
            }
            onSaved(SavedEntry(cents, crossed, rule, old, added = main.copy(amountCents = amount ?: cents).takeIf { entryId == null }))
            onDone()
        }
    }

    val hasPhotos = receipts.ids.isNotEmpty() || receipts.coming.isNotEmpty()
    val isChanged = form.before != null && (form.filledIn(day) != form.before || receipts.coming.isNotEmpty())
    // A category or a day alone is quickly chosen again.
    val isUnsaved = isChanged && !saver.busy &&
        (entryId != null || expression.isNotEmpty() || description.isNotBlank() || tagIds.isNotEmpty() || hasPhotos)

    // Unless a text field has the focus.
    val keys by rememberUpdatedState { event: KeyEvent ->
        if (showDatePicker || partSheet != null || tagging || receipts.viewing != null) false
        else onKeypad(event, ::press, ::backspace, onClear = { expression = "" }, onEnter = { canSave.also { save() } })
    }
    DisposableEffect(Unit) {
        val own = { event: KeyEvent -> keys(event) }
        keyHandlers += own
        onDispose { keyHandlers -= own }
    }

    FormScreen(
        title = stringResource(if (entryId == null) Res.string.new_entry else Res.string.edit_entry),
        onClose = onDone,
        onUnsaved = onUnsaved.takeIf { isUnsaved },
        canSave = canSave,
        saver = saver,
        onSave = ::save,
        // The row with the day can be out of sight.
        subtitle = if (date == day) null else formatDate(date, withYear = date.year != day.year),
        actions = {
            if (entryId != null) {
                // The copy is made of what is stored.
                IconButton(onClick = { onDuplicate(entryId) }, enabled = form.loaded && !isChanged) {
                    Icon(Icons.Rounded.ContentCopy, stringResource(Res.string.duplicate))
                }
                // No question first: the message that follows offers an undo.
                IconButton(onClick = {
                    store {
                        repository.deleteEntry(entryId)
                        onDeleted(entryId)
                        onDone()
                    }
                }) { Icon(Icons.Rounded.DeleteOutline, stringResource(Res.string.delete)) }
            }
        },
        aboveSave = { beside ->
            // The calculator keypad steps aside while the text keyboard is up.
            AnimatedVisibility(!imeVisible(), if (beside) Modifier.weight(1f) else Modifier) {
                CalculatorKeypad(
                    onKey = ::press,
                    onBackspace = ::backspace,
                    onClear = { expression = "" },
                    modifier = Modifier.padding(bottom = 8.dp),
                    fill = beside,
                )
            }
        },
    ) {
        KindChoice(kind) { kind = it; categoryId = null; openParentId = null; parts.clear() }
        AmountDisplay(
            expression, amount, kind,
            favourite = (isFavourite != null).takeIf { categoryId != null && parts.isEmpty() },
            onToggleFavourite = ::toggleFavourite,
        )
        if (parts.isNotEmpty()) {
            SplitCard(
                main = categories.firstOrNull { it.id == categoryId },
                restCents = rest,
                parts = parts,
                categories = categories,
                onEdit = { partSheet = PartEdit(it) },
                onRemove = { part -> once { parts -= part } },
                onAdd = { partSheet = PartEdit(null) },
            )
        }

        CategoryPicker(
            categories = pickableCategories(categories, kind),
            selectedId = categoryId,
            openParentId = openParentId,
            onOpenParent = { openParentId = it },
            onSelect = { categoryId = it },
            onNew = { onNewCategory(kind, it) },
        )

        DescriptionField(repository, categoryId, description) { description = it }

        DateRow(date, remember { recentDay }, onPick = ::pickDate, onOpenPicker = { showDatePicker = true })
        // An entry stays marked when what it came from is deleted; then it can be repeated again.
        val rule = rules?.firstOrNull { it.id == form.recurringId }
        ReceiptStrip(repository, receipts, onFailed = { scope.launch { saver.snackbar.showSnackbar(getString(Res.string.photo_failed)) } }) {
            // What repeats is one amount in one category.
            if (parts.isEmpty() && form.repeat == null) {
                AssistChip(
                    onClick = { partSheet = PartEdit(null) },
                    enabled = categoryId != null && rest != null && rest > 1,
                    label = { Text(stringResource(Res.string.split)) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.CallSplit, null, Modifier.size(AssistChipDefaults.IconSize)) },
                )
            }
            if (rule != null) RepeatChip(rule.rule) { onOpenRecurring(rule.id) }
            else if (parts.isEmpty() && rules != null) RepeatMenu(form.repeat) {
                form.repeat = it
                // The day it goes on from appears below what is in sight.
                if (it != null) scope.launch { repeat(2) { withFrameNanos {} }; nextDay.bringIntoView() }
            }
            TagChips(tags, tagIds, recentTags, onAdd = { tagIds = tagIds + it }) { tagging = true }
        }
        form.repeat?.let {
            Note(nextLabel(it, date, null, paused = false, from = maxOf(day, date.plus(1, DateTimeUnit.DAY))), Modifier.bringIntoViewRequester(nextDay))
        }
    }

    if (tagging) TagDialog(repository, tags, tagIds, onDismiss = { tagging = false }) { tagIds = it; tagging = false }

    if (showDatePicker) PickDateDialog(date, onPick = ::pickDate) { showDatePicker = false }
    partSheet?.let { edit ->
        PartSheet(
            part = edit.part,
            availableCents = (rest ?: 0) + (edit.part?.cents ?: 0),
            kind = kind,
            categories = pickableCategories(categories, kind),
            onDismiss = { partSheet = null },
        ) { category, cents ->
            val index = parts.indexOf(edit.part)
            if (index >= 0) parts[index] = parts[index].copy(categoryId = category, cents = cents)
            else parts += SplitPart(ExpenserRepository.newId(), category, cents)
            partSheet = null
        }
    }
}

/** What there may be to say about an entry that was saved, with its amount in [cents]. */
class SavedEntry(
    val cents: Long,
    /** Pushed over 80% or over the limit by this entry. */
    val budgets: List<Reminder.Budget>,
    /** Goes on with another amount than its last entry has now. */
    val rule: Recurring?,
    /** What the entry was made from, with another amount. */
    val favourite: Favourite?,
    /** The new entry with its whole amount; null when one was changed. */
    val added: Entry?,
)

/** Tags used in the last days are offered with one tap. */
private const val RECENT_TAG_DAYS = 7

/** The open sheet for one part of a split purchase; null adds a new one. */
private class PartEdit(val part: SplitPart?)

@Composable
internal fun AmountDisplay(
    expression: String,
    amount: Long?,
    kind: Kind,
    /** Whether this entry is a favourite, or null when it cannot be one. */
    favourite: Boolean? = null,
    onToggleFavourite: () -> Unit = {},
) {
    val hasOperator = Calculator.hasOperator(expression)
    val accent = if (kind == Kind.INCOME) LocalStatusColors.current.positive else MaterialTheme.colorScheme.onSurface
    val typed = if (currentLanguage() == "fr") expression.replace('.', ',') else expression
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val shown = when {
            expression.isEmpty() -> money(0)
            hasOperator -> typed
            else -> amount?.let { if (expression.endsWith(".")) null else money(it) } ?: typed
        }
        // As high as the star, which is only there once a category is chosen.
        Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), Alignment.Center) {
            FitText(
                shown,
                MaterialTheme.typography.displaySmall.merge(Tabular),
                Modifier.padding(horizontal = 52.dp).semantics { liveRegion = LiveRegionMode.Polite },
                if (expression.isEmpty()) MaterialTheme.colorScheme.outline else accent,
            )
            if (favourite != null) {
                IconToggleButton(favourite, { onToggleFavourite() }, Modifier.align(Alignment.CenterEnd)) {
                    Icon(if (favourite) Icons.Rounded.Star else Icons.Rounded.StarOutline, stringResource(Res.string.favourite))
                }
            }
        }
        AnimatedVisibility(hasOperator) {
            Text(
                stringResource(Res.string.sum_preview, amount?.let { money(it) } ?: "…"),
                style = MaterialTheme.typography.titleMedium.merge(Tabular),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        AnimatedVisibility(favourite == true) { Note(stringResource(Res.string.favourite_hint)) }
    }
}

@Composable
internal fun CategoryPicker(
    categories: List<Category>,
    selectedId: String?,
    openParentId: String?,
    onOpenParent: (String?) -> Unit,
    onSelect: (String) -> Unit,
    /** Makes a new one, in the category whose sub-categories are shown. */
    onNew: ((parentId: String?) -> Unit)? = null,
) {
    val parent = categories.firstOrNull { it.id == openParentId }
    var made by remember { mutableStateOf<String?>(null) }
    // It can be on another level than the one that is open.
    OnNewCategory { onOpenParent(null); onSelect(it); made = it }
    // Going back closes a level that was just opened. An entry that was opened with its level is left at once.
    var tapped by remember { mutableStateOf(false) }
    ScreenBackHandler(enabled = tapped && parent != null) { tapped = false; onOpenParent(null) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(40.dp)) {
            if (parent != null) {
                IconButton(onClick = { tapped = false; onOpenParent(null) }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(Res.string.back))
                }
                FieldLabel(parent.displayName(), Modifier.weight(1f))
            } else {
                FieldLabel(stringResource(Res.string.category), Modifier.weight(1f))
            }
            if (onNew != null) {
                IconButton(onClick = { onNew(parent?.id) }) { Icon(Icons.Rounded.Add, stringResource(Res.string.new_category)) }
            }
        }
        Spacer(Modifier.height(8.dp))
        AnimatedContent(
            targetState = parent?.id,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "categoryLevel",
        ) { levelParentId ->
            val items: List<Pair<Category, String?>> = if (levelParentId == null) {
                categories.filter { it.parentId == null }.map { it to null }
            } else {
                // Gone while this level fades out, when the kind was changed.
                listOfNotNull(categories.firstOrNull { it.id == levelParentId }?.let { it to stringResource(Res.string.general) }) +
                    categories.filter { it.parentId == levelParentId }.map { it to null }
            }
            BoxWithConstraints {
                // As many tiles in a row as fit, larger text counted; every row uses the same width.
                val tile = 76.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.5f)
                val columns = gridColumns(maxWidth, tile, 8.dp).coerceIn(3, 8)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items.chunked(columns).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { (c, labelOverride) ->
                                val hasChildren = levelParentId == null && categories.any { it.parentId == c.id }
                                val selectedChild = categories.firstOrNull { it.id == selectedId }?.parentId == c.id
                                val here = remember { BringIntoViewRequester() }
                                // Once the keyboard has gone and the keypad is back in its place.
                                if (c.id == made && !imeVisible()) LaunchedEffect(Unit) { delay(500); here.bringIntoView(); made = null }
                                CategoryTile(
                                    category = c,
                                    label = labelOverride ?: c.displayName(),
                                    selected = c.id == selectedId || (levelParentId == null && selectedChild),
                                    showMore = hasChildren,
                                    modifier = Modifier.weight(1f).bringIntoViewRequester(here),
                                ) {
                                    tapped = hasChildren
                                    if (hasChildren) onOpenParent(c.id)
                                    // The category itself is enough; its sub-categories are there for who wants them.
                                    if (!selectedChild) onSelect(c.id)
                                }
                            }
                            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

/** Longer names get two lines, if no word is too long for that. */
private const val ONE_LINE = 14
private const val LONGEST_WORD = 11

@Composable
private fun CategoryTile(
    category: Category,
    label: String,
    selected: Boolean,
    showMore: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val density = LocalDensity.current
    // Large text grows more than the tile does: fewer letters fit on a line, and smaller ones are needed for a long word.
    val growth = density.fontScale.coerceIn(1f, 1.5f)
    fun fitting(size: Int) = with(density) { minOf((size.dp * growth).toSp().value, size.toFloat()).sp }
    val twoLines = ' ' in label && label.length > ONE_LINE / growth && label.split(' ').all { it.length <= LONGEST_WORD }
    val opens = stringResource(Res.string.show_subcategories)
    Surface(
        selected = selected,
        onClick = onClick,
        modifier = modifier.height(80.dp * density.fontScale.coerceIn(1f, 1.3f)).semantics {
            role = Role.RadioButton
            if (showMore) onClick(opens, null)
        },
        shape = MaterialTheme.shapes.medium,
        color = if (selected) category.color.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainerLow,
        border = if (selected) BorderStroke(2.dp, category.color) else null,
    ) {
        Column(
            Modifier.padding(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box {
                CategoryBadge(category, size = 36.dp, selected = selected)
                if (showMore) {
                    Box(
                        Modifier.align(Alignment.BottomEnd).size(12.dp)
                            .padding(1.dp),
                    ) {
                        Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.primary, modifier = Modifier.fillMaxSize()) {}
                    }
                }
            }
            Spacer(Modifier.height(if (twoLines) 3.dp else 6.dp))
            BasicText(
                label,
                style = MaterialTheme.typography.labelMedium.copy(
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    lineHeight = if (twoLines) 1.15.em else MaterialTheme.typography.labelMedium.lineHeight,
                    // A long word needs the room.
                    letterSpacing = 0.sp,
                ),
                maxLines = if (twoLines) 2 else 1,
                overflow = TextOverflow.Ellipsis,
                autoSize = TextAutoSize.StepBased(minFontSize = fitting(9), maxFontSize = if (twoLines) fitting(11) else 12.sp),
            )
        }
    }
}

@Composable
private fun DescriptionField(
    repository: ExpenserRepository,
    categoryId: String?,
    value: String,
    onChange: (String) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    var suggestions by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(categoryId, value) {
        if (categoryId == null) {
            suggestions = emptyList()
            return@LaunchedEffect
        }
        delay(120)
        suggestions = repository.descriptionSuggestions(categoryId, value)
            .filter { !it.equals(value.trim(), ignoreCase = true) }
    }
    Column {
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(Res.string.description)) },
            placeholder = { Text(stringResource(Res.string.description_hint)) },
            singleLine = true,
            shape = MaterialTheme.shapes.medium,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
        )
        AnimatedVisibility(suggestions.isNotEmpty()) {
            LazyRow(
                Modifier.padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(suggestions) { s ->
                    SuggestionChip(onClick = { onChange(s) }, label = { Text(s, maxLines = 1) })
                }
            }
        }
    }
}

@Composable
private fun DateRow(date: LocalDate, recentDay: LocalDate?, onPick: (LocalDate) -> Unit, onOpenPicker: () -> Unit) {
    val todayDate = LocalDay.current
    val yesterday = todayDate.minus(1, DateTimeUnit.DAY)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = date == todayDate, onClick = { onPick(todayDate) }, label = { Text(stringResource(Res.string.today)) })
        FilterChip(selected = date == yesterday, onClick = { onPick(yesterday) }, label = { Text(stringResource(Res.string.yesterday)) })
        // Several entries of a past day are often added one after the other.
        if (recentDay != null && recentDay != todayDate && recentDay != yesterday) {
            FilterChip(selected = date == recentDay, onClick = { onPick(recentDay) }, label = { Text(formatDate(recentDay, withYear = recentDay.year != todayDate.year)) })
        }
        AssistChip(
            onClick = onOpenPicker,
            label = { Text(formatDate(date, withYear = date.year != todayDate.year), maxLines = 1) },
            leadingIcon = { Icon(Icons.Rounded.CalendarMonth, null, Modifier.size(AssistChipDefaults.IconSize)) },
        )
    }
}

/** Typing on a real keyboard works like the keypad. */
internal fun onKeypad(event: KeyEvent, onKey: (Char) -> Unit, onBackspace: () -> Unit, onClear: () -> Unit, onEnter: () -> Boolean): Boolean = when {
    event.type != KeyEventType.KeyDown || event.isCtrlPressed || event.isAltPressed || event.isMetaPressed -> false
    event.key == Key.Enter || event.key == Key.NumPadEnter -> onEnter()
    event.key == Key.Backspace -> { onBackspace(); true }
    event.key == Key.Delete -> { onClear(); true }
    else -> Keypad.keyFor(event.utf16CodePoint.toChar())?.let(onKey) != null
}

@Composable
internal fun CalculatorKeypad(
    onKey: (Char) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    /** Shares the height there is among the rows. */
    fill: Boolean = false,
) {
    val decimal = if (currentLanguage() == "fr") "," else "."
    val rows = listOf(
        listOf("7", "8", "9", Calculator.DIVIDE.toString()),
        listOf("4", "5", "6", Calculator.TIMES.toString()),
        listOf("1", "2", "3", Calculator.MINUS.toString()),
        listOf(decimal, "0", "⌫", Calculator.PLUS.toString()),
    )
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { row ->
            Row(if (fill) Modifier.weight(1f) else Modifier.height(48.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { key ->
                    val isOperator = key.length == 1 && key[0] in Calculator.operators
                    KeypadKey(
                        modifier = Modifier.weight(1f),
                        container = if (isOperator) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                        onClick = {
                            when (key) {
                                "⌫" -> onBackspace()
                                decimal -> onKey('.')
                                else -> onKey(key[0])
                            }
                        },
                        onLongClick = if (key == "⌫") onClear else null,
                    ) {
                        if (key == "⌫") {
                            Icon(Icons.AutoMirrored.Rounded.Backspace, stringResource(Res.string.backspace))
                        } else {
                            Text(key, style = MaterialTheme.typography.titleLarge.merge(Tabular))
                        }
                    }
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun KeypadKey(
    modifier: Modifier,
    container: Color,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    content: @Composable () -> Unit,
) {
    Surface(modifier = modifier.fillMaxHeight(), shape = MaterialTheme.shapes.medium, color = container) {
        Box(
            Modifier.fillMaxSize().combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = onLongClick?.let { stringResource(Res.string.clear) }),
            contentAlignment = Alignment.Center,
        ) { content() }
    }
}
