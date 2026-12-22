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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.expenser.data.ExpenserRepository
import app.expenser.domain.Calculator
import app.expenser.domain.Category
import app.expenser.domain.Entry
import app.expenser.domain.Keypad
import app.expenser.domain.Kind
import app.expenser.domain.MonthKey
import app.expenser.domain.Reminder
import app.expenser.domain.Reminders
import app.expenser.resources.Res
import app.expenser.resources.back
import app.expenser.resources.category
import app.expenser.resources.close
import app.expenser.resources.delete
import app.expenser.resources.description
import app.expenser.resources.description_hint
import app.expenser.resources.duplicate
import app.expenser.resources.edit_entry
import app.expenser.resources.expense
import app.expenser.resources.general
import app.expenser.resources.income_kind
import app.expenser.resources.new_entry
import app.expenser.resources.photo_failed
import app.expenser.resources.save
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EntryScreen(
    repository: ExpenserRepository,
    entryId: String?,
    presetCategoryId: String?,
    onDone: () -> Unit,
    presetKind: Kind = Kind.EXPENSE,
    /** Starts a new entry with everything but the date and the photos of this one. */
    copyOfId: String? = null,
    onDuplicate: (String) -> Unit = {},
    onDeleted: (String) -> Unit = {},
    /** Budgets that this entry pushed over 80% or over the limit. */
    onBudgetsCrossed: (List<Reminder.Budget>) -> Unit = {},
    onKeys: (((KeyEvent) -> Boolean)?) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val categories by repository.categories.collectAsState(initial = emptyList())

    var loaded by remember { mutableStateOf(entryId == null && copyOfId == null) }
    var expression by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(presetKind) }
    var categoryId by remember { mutableStateOf(presetCategoryId) }
    var description by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(today()) }
    var openParentId by remember { mutableStateOf<String?>(null) }
    var showDatePicker by remember { mutableStateOf(false) }
    var recurringId by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val receipts = remember { ReceiptDraft() }
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(entryId, copyOfId) {
        val sourceId = entryId ?: copyOfId ?: return@LaunchedEffect
        repository.entry(sourceId)?.let { e ->
            expression = Keypad.fromCents(e.amountCents)
            kind = e.kind
            categoryId = e.categoryId
            description = e.description
            if (entryId != null) {
                date = e.date
                recurringId = e.recurringId
                receipts.load(repository.receiptIds(entryId))
            }
        }
        loaded = true
    }
    // Preset or loaded category decides the kind and which sub-category level is open.
    LaunchedEffect(categories, categoryId, loaded) {
        val c = categories.firstOrNull { it.id == categoryId } ?: return@LaunchedEffect
        kind = c.kind
        if (c.parentId != null) openParentId = c.parentId
        else if (categories.any { it.parentId == c.id } && openParentId == null && entryId == null) openParentId = c.id
    }

    val amount = Calculator.evaluate(expression)
    val canSave = loaded && !saving && amount != null && amount > 0 && categoryId != null

    fun save() {
        val cents = amount ?: return
        val cat = categoryId ?: return
        if (!canSave) return
        saving = true
        scope.launch {
            val month = MonthKey.of(today())
            val before = repository.budgetReminders(month)
            repository.saveEntry(
                Entry(
                    id = entryId ?: ExpenserRepository.newId(),
                    amountCents = cents,
                    kind = kind,
                    categoryId = cat,
                    description = description.trim(),
                    date = date,
                    recurringId = recurringId,
                ),
                addReceipts = receipts.added,
                removeReceipts = receipts.removed,
            )
            onBudgetsCrossed(Reminders.crossed(before, repository.budgetReminders(month)))
            onDone()
        }
    }

    // Typing on a real keyboard works like the keypad, unless a text field has the focus.
    val keys by rememberUpdatedState { event: KeyEvent ->
        val char = event.utf16CodePoint.toChar()
        when {
            event.type != KeyEventType.KeyDown || event.isCtrlPressed || event.isAltPressed || event.isMetaPressed -> false
            showDatePicker || receipts.viewing != null -> false
            event.key == Key.Enter || event.key == Key.NumPadEnter -> canSave.also { save() }
            event.key == Key.Backspace -> { expression = Keypad.backspace(expression); true }
            event.key == Key.Delete -> { expression = ""; true }
            else -> Keypad.keyFor(char)?.let { expression = Keypad.press(expression, it) } != null
        }
    }
    DisposableEffect(Unit) {
        onKeys { keys(it) }
        onDispose { onKeys(null) }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(stringResource(if (entryId == null) Res.string.new_entry else Res.string.edit_entry)) },
                navigationIcon = {
                    IconButton(onClick = onDone) { Icon(Icons.Rounded.Close, stringResource(Res.string.close)) }
                },
                actions = {
                    if (entryId != null) {
                        IconButton(onClick = { onDuplicate(entryId) }) {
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
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        snackbarHost = { SnackbarHost(snackbar, Modifier.imePadding()) },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()).navigationBarsPadding().imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier.weight(1f).widthIn(max = 640.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf(Kind.EXPENSE to Res.string.expense, Kind.INCOME to Res.string.income_kind).forEachIndexed { i, (k, label) ->
                        SegmentedButton(
                            selected = kind == k,
                            onClick = {
                                if (kind != k) {
                                    kind = k
                                    categoryId = null
                                    openParentId = null
                                }
                            },
                            shape = SegmentedButtonDefaults.itemShape(i, 2),
                        ) { Text(stringResource(label)) }
                    }
                }

                AmountDisplay(expression, amount, kind)

                CategoryPicker(
                    categories = pickableCategories(categories, kind),
                    selectedId = categoryId,
                    openParentId = openParentId,
                    onOpenParent = { openParentId = it },
                    onSelect = { categoryId = it },
                )

                DescriptionField(repository, categoryId, description) { description = it }

                DateRow(date, onPick = { date = it }, onOpenPicker = { showDatePicker = true })
                ReceiptStrip(repository, receipts) { scope.launch { snackbar.showSnackbar(getString(Res.string.photo_failed)) } }
                Spacer(Modifier.height(4.dp))
            }

            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                // The calculator keypad steps aside while the text keyboard is up.
                AnimatedVisibility(!imeVisible()) {
                    Column {
                        CalculatorKeypad(
                            onKey = { expression = Keypad.press(expression, it) },
                            onBackspace = { expression = Keypad.backspace(expression) },
                            onClear = { expression = "" },
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                }
                Button(
                    onClick = ::save,
                    enabled = canSave,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = MaterialTheme.shapes.medium,
                ) { Text(stringResource(Res.string.save), style = MaterialTheme.typography.titleMedium) }
            }
        }
    }

    if (showDatePicker) PickDateDialog(date, onPick = { date = it }) { showDatePicker = false }
}

@Composable
private fun AmountDisplay(expression: String, amount: Long?, kind: Kind) {
    val hasOperator = Calculator.hasOperator(expression)
    val accent = if (kind == Kind.INCOME) LocalStatusColors.current.positive else MaterialTheme.colorScheme.onSurface
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val shown = when {
            expression.isEmpty() -> money(0)
            hasOperator -> expression
            else -> amount?.let { if (expression.endsWith(".")) null else money(it) } ?: expression
        }
        Text(
            shown,
            style = MaterialTheme.typography.displaySmall.merge(Tabular),
            color = if (expression.isEmpty()) MaterialTheme.colorScheme.outline else accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        AnimatedVisibility(hasOperator) {
            Text(
                stringResource(Res.string.sum_preview, amount?.let { money(it) } ?: "…"),
                style = MaterialTheme.typography.titleMedium.merge(Tabular),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CategoryPicker(
    categories: List<Category>,
    selectedId: String?,
    openParentId: String?,
    onOpenParent: (String?) -> Unit,
    onSelect: (String) -> Unit,
) {
    val parent = categories.firstOrNull { it.id == openParentId }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(40.dp)) {
            if (parent != null) {
                IconButton(onClick = { onOpenParent(null) }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(Res.string.back))
                }
                Text(parent.displayName(), style = MaterialTheme.typography.titleMedium)
            } else {
                Text(
                    stringResource(Res.string.category),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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
                val p = categories.first { it.id == levelParentId }
                listOf(p to stringResource(Res.string.general)) +
                    categories.filter { it.parentId == levelParentId }.map { it to null }
            }
            FlowRow(
                Modifier.fillMaxWidth(),
                maxItemsInEachRow = 4,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items.forEach { (c, labelOverride) ->
                    val hasChildren = levelParentId == null && categories.any { it.parentId == c.id }
                    val selectedChild = categories.firstOrNull { it.id == selectedId }?.parentId == c.id
                    CategoryTile(
                        category = c,
                        label = labelOverride ?: c.displayName(),
                        selected = c.id == selectedId || (levelParentId == null && selectedChild),
                        showMore = hasChildren,
                        modifier = Modifier.weight(1f),
                    ) {
                        if (hasChildren) onOpenParent(c.id) else onSelect(c.id)
                    }
                }
                // Keep the last row aligned to the 4-column grid.
                repeat((4 - items.size % 4) % 4) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun CategoryTile(
    category: Category,
    label: String,
    selected: Boolean,
    showMore: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(80.dp),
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
            Spacer(Modifier.height(6.dp))
            BasicText(
                label,
                style = MaterialTheme.typography.labelMedium.copy(
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 12.sp),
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
    val todayDate = today()
    val yesterday = todayDate.minus(1, DateTimeUnit.DAY)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        FilterChip(selected = date == todayDate, onClick = { onPick(todayDate) }, label = { Text(stringResource(Res.string.today)) })
        FilterChip(selected = date == yesterday, onClick = { onPick(yesterday) }, label = { Text(stringResource(Res.string.yesterday)) })
        AssistChip(
            onClick = onOpenPicker,
            label = { Text(formatDate(date), maxLines = 1) },
            leadingIcon = { Icon(Icons.Rounded.CalendarMonth, null, Modifier.size(AssistChipDefaults.IconSize)) },
        )
    }
}

@Composable
private fun CalculatorKeypad(onKey: (Char) -> Unit, onBackspace: () -> Unit, onClear: () -> Unit) {
    val decimal = if (currentLanguage() == "fr") "," else "."
    val rows = listOf(
        listOf("7", "8", "9", Calculator.DIVIDE.toString()),
        listOf("4", "5", "6", Calculator.TIMES.toString()),
        listOf("1", "2", "3", Calculator.MINUS.toString()),
        listOf(decimal, "0", "⌫", Calculator.PLUS.toString()),
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                            Icon(Icons.AutoMirrored.Rounded.Backspace, null)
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
    Surface(modifier = modifier.height(48.dp), shape = MaterialTheme.shapes.medium, color = container) {
        Box(
            Modifier.fillMaxSize().combinedClickableCompat(onClick, onLongClick),
            contentAlignment = Alignment.Center,
        ) { content() }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(onClick: () -> Unit, onLongClick: (() -> Unit)?): Modifier =
    this.combinedClickable(onClick = onClick, onLongClick = onLongClick)
