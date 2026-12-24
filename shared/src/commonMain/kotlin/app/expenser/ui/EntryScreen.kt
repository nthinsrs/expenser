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
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.automirrored.rounded.CallSplit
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
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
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
    /** Going back without saving what was typed. */
    onUnsaved: () -> Unit = onDone,
    onDuplicate: (String) -> Unit = {},
    onDeleted: (String) -> Unit = {},
    /** Budgets that this entry pushed over 80% or over the limit. */
    onBudgetsCrossed: (List<Reminder.Budget>) -> Unit = {},
    keyHandlers: MutableList<(KeyEvent) -> Boolean> = mutableListOf(),
) {
    val scope = rememberCoroutineScope()
    val categories by repository.categories.collectAsState(initial = emptyList())

    var loaded by rememberOnScreen("loaded") { mutableStateOf(entryId == null && copyOfId == null) }
    var expression by rememberOnScreen("expression") { mutableStateOf(favourite?.amountCents?.let(Keypad::fromCents).orEmpty()) }
    // An amount that was there already: the first digit starts a new one.
    var isGiven by rememberOnScreen("isGiven") { mutableStateOf(favourite?.amountCents != null) }
    var kind by rememberOnScreen("kind") { mutableStateOf(favourite?.kind ?: presetKind) }
    var categoryId by rememberOnScreen("categoryId") { mutableStateOf(favourite?.categoryId ?: presetCategoryId) }
    var description by rememberOnScreen("description") { mutableStateOf(favourite?.description.orEmpty()) }
    val day = LocalDay.current
    // Null stands for today, also when that changes while the form is open.
    var picked by rememberOnScreen<MutableState<LocalDate?>>("picked") { mutableStateOf(presetDate) }
    val date = picked ?: day
    var openParentId by rememberOnScreen("openParentId") { mutableStateOf<String?>(null) }
    var showDatePicker by remember { mutableStateOf(false) }
    var recurringId by rememberOnScreen("recurringId") { mutableStateOf<String?>(null) }
    val saver = rememberSaver()
    // For a split purchase, the id of its main entry, whichever part was opened.
    var mainId by rememberOnScreen("mainId") { mutableStateOf(entryId ?: ExpenserRepository.newId()) }
    val parts = rememberOnScreen("parts") { mutableStateListOf<SplitPart>() }
    var partSheet by remember { mutableStateOf<PartEdit?>(null) }
    val favourites by repository.favourites.collectAsState(initial = emptyList())
    val receipts = rememberOnScreen("receipts") { ReceiptDraft() }
    val tags by repository.tags.collectAsState(initial = emptyList())
    var tagIds by rememberOnScreen("tagIds") { mutableStateOf(emptyList<String>()) }
    // On a trip, the next entry probably gets the same tag.
    var recentTags by remember { mutableStateOf(emptyList<String>()) }
    var tagging by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { recentTags = repository.recentTagIds(today().minus(RECENT_TAG_DAYS, DateTimeUnit.DAY)) }

    fun filledIn() = FilledIn(
        Calculator.evaluate(expression)?.toString() ?: expression, categoryId, description.trim(), picked ?: day, parts.toList(), tagIds.toSet(), receipts.ids,
    )
    // What was there before anything was changed.
    var before by rememberOnScreen<MutableState<FilledIn?>>("before") { mutableStateOf(if (loaded) filledIn() else null) }

    LaunchedEffect(entryId, copyOfId) {
        val sourceId = entryId ?: copyOfId ?: return@LaunchedEffect
        if (loaded) return@LaunchedEffect
        val purchase = repository.purchase(sourceId)
        purchase.firstOrNull()?.let { e ->
            expression = Keypad.fromCents(purchase.sumOf { it.amountCents })
            isGiven = true
            kind = e.kind
            categoryId = e.categoryId
            description = e.description
            tagIds = e.tagIds
            purchase.drop(1).forEach { parts += SplitPart(if (entryId != null) it.id else ExpenserRepository.newId(), it.categoryId, it.amountCents) }
            if (entryId != null) {
                mainId = e.id
                picked = e.date
                recurringId = e.recurringId
                receipts.load(repository.receiptIds(e.id))
            }
        }
        before = filledIn()
        loaded = true
    }
    // Preset or loaded category decides the kind and which sub-category level is open.
    LaunchedEffect(categories, categoryId, loaded) {
        val c = categories.firstOrNull { it.id == categoryId } ?: return@LaunchedEffect
        kind = c.kind
        if (c.parentId != null) openParentId = c.parentId
        else if (categories.any { it.parentId == c.id } && openParentId == null && entryId == null) openParentId = c.id
    }

    fun press(key: Char) {
        expression = Keypad.press(if (isGiven && key.isDigit()) "" else expression, key)
        isGiven = false
    }
    fun backspace() {
        expression = Keypad.backspace(expression)
        isGiven = false
    }

    val amount = Calculator.evaluate(expression)
    // What the main category gets: everything the other parts do not take.
    val rest = amount?.let { it - parts.sumOf { p -> p.cents } }
    val canSave = loaded && receipts.coming == 0 && rest != null && rest in 1..Money.MAX_CENTS && categoryId != null
    val isFavourite = favourites.firstOrNull {
        it.kind == kind && it.categoryId == categoryId && it.amountCents == amount?.takeIf { a -> a > 0 } &&
            it.description.equals(description.trim(), ignoreCase = true)
    }

    fun toggleFavourite() = scope.launch {
        if (isFavourite != null) repository.deleteFavourite(isFavourite.id)
        else repository.putFavouriteFirst(
            Favourite(ExpenserRepository.newId(), kind, categoryId ?: return@launch, amount?.takeIf { it > 0 }, description.trim()),
        )
    }

    fun save() {
        val cents = rest ?: return
        val cat = categoryId ?: return
        if (!canSave) return
        saver.save {
            val main = Entry(
                id = mainId,
                amountCents = cents,
                kind = kind,
                categoryId = cat,
                description = description.trim(),
                date = date,
                recurringId = recurringId,
                tagIds = tagIds,
            )
            val crossed = repository.budgetsCrossedBy {
                repository.saveEntry(
                    main,
                    addReceipts = receipts.added,
                    removeReceipts = receipts.removed,
                    parts = parts.map { main.copy(id = it.id, amountCents = it.cents, categoryId = it.categoryId, recurringId = null) },
                )
            }
            onBudgetsCrossed(crossed)
            onDone()
        }
    }

    val hasPhotos = receipts.ids.isNotEmpty() || receipts.coming > 0
    val isChanged = before != null && (filledIn() != before || receipts.coming > 0)
    // A category or a day alone is quickly chosen again.
    val isUnsaved = isChanged && !saver.busy &&
        (entryId != null || expression.isNotEmpty() || description.isNotBlank() || tagIds.isNotEmpty() || hasPhotos)
    PlatformBackHandler(enabled = isUnsaved, onUnsaved)

    // Typing on a real keyboard works like the keypad, unless a text field has the focus.
    val keys by rememberUpdatedState { event: KeyEvent ->
        val char = event.utf16CodePoint.toChar()
        when {
            event.type != KeyEventType.KeyDown || event.isCtrlPressed || event.isAltPressed || event.isMetaPressed -> false
            showDatePicker || partSheet != null || tagging || receipts.viewing != null -> false
            event.key == Key.Enter || event.key == Key.NumPadEnter -> canSave.also { save() }
            event.key == Key.Backspace -> { backspace(); true }
            event.key == Key.Delete -> { expression = ""; true }
            else -> Keypad.keyFor(char)?.let(::press) != null
        }
    }
    DisposableEffect(Unit) {
        val own = { event: KeyEvent -> keys(event) }
        keyHandlers += own
        onDispose { keyHandlers -= own }
    }

    FormScreen(
        title = stringResource(if (entryId == null) Res.string.new_entry else Res.string.edit_entry),
        onClose = if (isUnsaved) onUnsaved else onDone,
        canSave = canSave,
        saver = saver,
        onSave = ::save,
        // The row with the day can be out of sight.
        subtitle = if (date == day) null else formatDate(date, withYear = date.year != day.year),
        actions = {
            if (entryId != null) {
                // The copy is made of what is stored.
                IconButton(onClick = { onDuplicate(entryId) }, enabled = loaded && !isChanged) {
                    Icon(Icons.Rounded.ContentCopy, stringResource(Res.string.duplicate))
                }
                // No question first: the message that follows offers an undo.
                IconButton(onClick = {
                    scope.launch {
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
                onRemove = { parts -= it },
                onAdd = { partSheet = PartEdit(null) },
            )
        }

        CategoryPicker(
            categories = pickableCategories(categories, kind),
            selectedId = categoryId,
            openParentId = openParentId,
            onOpenParent = { openParentId = it },
            onSelect = { categoryId = it },
        )

        DescriptionField(repository, categoryId, description) { description = it }

        DateRow(date, onPick = { picked = it.takeIf { d -> d != day } }, onOpenPicker = { showDatePicker = true })
        ReceiptStrip(repository, receipts, onFailed = { scope.launch { saver.snackbar.showSnackbar(getString(Res.string.photo_failed)) } }) {
            if (parts.isEmpty()) {
                AssistChip(
                    onClick = { partSheet = PartEdit(null) },
                    enabled = categoryId != null && rest != null && rest > 1,
                    label = { Text(stringResource(Res.string.split)) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.CallSplit, null, Modifier.size(AssistChipDefaults.IconSize)) },
                )
            }
            TagChips(tags, tagIds, recentTags, onAdd = { tagIds = tagIds + it }) { tagging = true }
        }
    }

    if (tagging) TagDialog(repository, tags, tagIds, onDismiss = { tagging = false }) { tagIds = it; tagging = false }

    if (showDatePicker) PickDateDialog(date, onPick = { picked = it.takeIf { d -> d != day } }) { showDatePicker = false }
    partSheet?.let { edit ->
        PartSheet(
            part = edit.part,
            availableCents = (rest ?: 0) + (edit.part?.cents ?: 0),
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

/** What a form holds, to know whether anything was changed. */
private data class FilledIn(
    val amount: String,
    val categoryId: String?,
    val description: String,
    val date: LocalDate,
    val parts: List<SplitPart>,
    val tagIds: Set<String>,
    val receipts: List<String>,
)

/** Tags used in the last days are offered with one tap. */
private const val RECENT_TAG_DAYS = 7

/** The open sheet for one part of a split purchase; null adds a new one. */
private class PartEdit(val part: SplitPart?)

@Composable
private fun AmountDisplay(
    expression: String,
    amount: Long?,
    kind: Kind,
    /** Whether this entry is a favourite, or null when it cannot be one. */
    favourite: Boolean?,
    onToggleFavourite: () -> Unit,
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
) {
    val parent = categories.firstOrNull { it.id == openParentId }
    // Going back closes a level that was just opened. An entry that was opened with its level is left at once.
    var tapped by remember { mutableStateOf(false) }
    PlatformBackHandler(enabled = tapped && parent != null) { tapped = false; onOpenParent(null) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(40.dp)) {
            if (parent != null) {
                IconButton(onClick = { tapped = false; onOpenParent(null) }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(Res.string.back))
                }
                FieldLabel(parent.displayName())
            } else {
                FieldLabel(stringResource(Res.string.category))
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
                                CategoryTile(
                                    category = c,
                                    label = labelOverride ?: c.displayName(),
                                    selected = c.id == selectedId || (levelParentId == null && selectedChild),
                                    showMore = hasChildren,
                                    modifier = Modifier.weight(1f),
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
    val twoLines = label.length > ONE_LINE && label.split(' ').all { it.length <= LONGEST_WORD }
    val opens = stringResource(Res.string.show_subcategories)
    Surface(
        selected = selected,
        onClick = onClick,
        modifier = modifier.height(80.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.3f)).semantics {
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
                ),
                maxLines = if (twoLines) 2 else 1,
                overflow = TextOverflow.Ellipsis,
                autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = if (twoLines) 11.sp else 12.sp),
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
private fun DateRow(date: LocalDate, onPick: (LocalDate) -> Unit, onOpenPicker: () -> Unit) {
    val todayDate = LocalDay.current
    val yesterday = todayDate.minus(1, DateTimeUnit.DAY)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = date == todayDate, onClick = { onPick(todayDate) }, label = { Text(stringResource(Res.string.today)) })
        FilterChip(selected = date == yesterday, onClick = { onPick(yesterday) }, label = { Text(stringResource(Res.string.yesterday)) })
        AssistChip(
            onClick = onOpenPicker,
            label = { Text(formatDate(date, withYear = date.year != todayDate.year), maxLines = 1) },
            leadingIcon = { Icon(Icons.Rounded.CalendarMonth, null, Modifier.size(AssistChipDefaults.IconSize)) },
        )
    }
}

@Composable
private fun CalculatorKeypad(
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
