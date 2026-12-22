package app.expenser.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.expenser.data.ExpenserRepository
import app.expenser.domain.Keypad
import app.expenser.domain.Kind
import app.expenser.domain.Money
import app.expenser.domain.Recurrence
import app.expenser.domain.RecurrenceRule
import app.expenser.domain.RecurrenceRule.Frequency
import app.expenser.domain.Recurring
import app.expenser.resources.Res
import app.expenser.resources.amount
import app.expenser.resources.cancel
import app.expenser.resources.delete
import app.expenser.resources.delete_recurring_body
import app.expenser.resources.delete_recurring_title
import app.expenser.resources.description
import app.expenser.resources.edit_recurring
import app.expenser.resources.end_date
import app.expenser.resources.ended
import app.expenser.resources.every_n_months
import app.expenser.resources.every_n_weeks
import app.expenser.resources.every_n_years
import app.expenser.resources.expense
import app.expenser.resources.income_kind
import app.expenser.resources.interval
import app.expenser.resources.monthly
import app.expenser.resources.monthly_short
import app.expenser.resources.never
import app.expenser.resources.new_recurring
import app.expenser.resources.next_on
import app.expenser.resources.no_recurring
import app.expenser.resources.ok
import app.expenser.resources.paused
import app.expenser.resources.recurring_entries
import app.expenser.resources.repeats
import app.expenser.resources.save
import app.expenser.resources.start_date
import app.expenser.resources.weekly
import app.expenser.resources.weekly_short
import app.expenser.resources.yearly
import app.expenser.resources.yearly_short
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Instant

@Composable
fun ruleLabel(rule: RecurrenceRule): String = when (rule.frequency) {
    Frequency.WEEKLY -> if (rule.interval == 1) stringResource(Res.string.weekly) else stringResource(Res.string.every_n_weeks, rule.interval.toString())
    Frequency.MONTHLY -> if (rule.interval == 1) stringResource(Res.string.monthly) else stringResource(Res.string.every_n_months, rule.interval.toString())
    Frequency.YEARLY -> if (rule.interval == 1) stringResource(Res.string.yearly) else stringResource(Res.string.every_n_years, rule.interval.toString())
}

/** The next date of a rule as of today, or why there is none. */
@Composable
private fun nextLabel(rule: RecurrenceRule, start: LocalDate, end: LocalDate?, paused: Boolean): String {
    if (paused) return stringResource(Res.string.paused)
    val next = Recurrence.nextOccurrence(rule, start, end, today()) ?: return stringResource(Res.string.ended)
    return stringResource(Res.string.next_on, formatDate(next))
}

@Composable
fun RecurringListScreen(repository: ExpenserRepository, onBack: () -> Unit, onEdit: (String?) -> Unit) {
    val list by repository.recurring.collectAsState(initial = null)
    val categories by repository.categories.collectAsState(initial = emptyList())
    val byId = categories.associateBy { it.id }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = { BackTopBar(stringResource(Res.string.recurring_entries), onBack) },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { onEdit(null) },
                shape = RoundedCornerShape(24.dp),
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) { Icon(Icons.Rounded.Add, stringResource(Res.string.new_recurring)) }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp, padding.calculateTopPadding() + 4.dp, 16.dp, padding.calculateBottomPadding() + 96.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val items = list ?: return@LazyColumn
            item {
                SectionCard(Modifier.widthIn(max = 640.dp)) {
                    if (items.isEmpty()) {
                        Text(stringResource(Res.string.no_recurring), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    items.forEachIndexed { i, r ->
                        if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        val cat = byId[r.categoryId]
                        NavRow(
                            title = r.description.ifBlank { cat?.displayName() ?: "" },
                            subtitle = ruleLabel(r.rule) + " · " + nextLabel(r.rule, r.startDate, r.endDate, r.paused),
                            leading = { cat?.let { CategoryBadge(it, size = 40.dp) } },
                            trailing = {
                                Text(
                                    (if (r.kind == Kind.INCOME) "+" else "") + money(r.amountCents),
                                    style = MaterialTheme.typography.titleMedium.merge(Tabular),
                                    color = if (r.kind == Kind.INCOME) LocalStatusColors.current.positive else MaterialTheme.colorScheme.onSurface,
                                )
                            },
                            onClick = { onEdit(r.id) },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecurringEditScreen(repository: ExpenserRepository, recurringId: String?, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    val categories by repository.categories.collectAsState(initial = emptyList())
    var loaded by remember { mutableStateOf(recurringId == null) }
    var amount by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(Kind.EXPENSE) }
    var categoryId by remember { mutableStateOf<String?>(null) }
    var openParentId by remember { mutableStateOf<String?>(null) }
    var description by remember { mutableStateOf("") }
    var frequency by remember { mutableStateOf(Frequency.MONTHLY) }
    var interval by remember { mutableStateOf(1) }
    var start by remember { mutableStateOf(today()) }
    var end by remember { mutableStateOf<LocalDate?>(null) }
    var paused by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf<String?>(null) } // "start" or "end"
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(recurringId) {
        if (recurringId != null) {
            repository.recurringById(recurringId)?.let { r ->
                amount = Keypad.fromCents(r.amountCents)
                kind = r.kind
                categoryId = r.categoryId
                description = r.description
                frequency = r.rule.frequency
                interval = r.rule.interval
                start = r.startDate
                end = r.endDate
                paused = r.paused
            }
            loaded = true
        }
    }
    LaunchedEffect(categories, categoryId) {
        categories.firstOrNull { it.id == categoryId }?.parentId?.let { openParentId = it }
    }

    val cents = Money.parseCents(amount)
    val canSave = loaded && cents != null && cents > 0 && categoryId != null && (end == null || end!! >= start)

    fun save() = scope.launch {
        repository.saveRecurring(
            Recurring(
                id = recurringId ?: ExpenserRepository.newId(),
                amountCents = cents ?: return@launch,
                kind = kind,
                categoryId = categoryId ?: return@launch,
                description = description,
                rule = RecurrenceRule(frequency, interval),
                startDate = start,
                endDate = end,
                paused = paused,
            ),
            today(),
        )
        onDone()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            BackTopBar(stringResource(if (recurringId == null) Res.string.new_recurring else Res.string.edit_recurring), onDone) {
                if (recurringId != null) {
                    IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Rounded.DeleteOutline, stringResource(Res.string.delete)) }
                }
            }
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()).imePadding(),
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
                            onClick = { if (kind != k) { kind = k; categoryId = null; openParentId = null } },
                            shape = SegmentedButtonDefaults.itemShape(i, 2),
                        ) { Text(stringResource(label)) }
                    }
                }
                AmountField(amount, { amount = it }, stringResource(Res.string.amount))
                CategoryPicker(
                    categories = pickableCategories(categories, kind),
                    selectedId = categoryId,
                    openParentId = openParentId,
                    onOpenParent = { openParentId = it },
                    onSelect = { categoryId = it },
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it.take(80) },
                    label = { Text(stringResource(Res.string.description)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                )

                Text(stringResource(Res.string.repeats), style = MaterialTheme.typography.titleSmall)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf(Frequency.WEEKLY to Res.string.weekly_short, Frequency.MONTHLY to Res.string.monthly_short, Frequency.YEARLY to Res.string.yearly_short)
                        .forEachIndexed { i, (f, label) ->
                            SegmentedButton(selected = frequency == f, onClick = { frequency = f }, shape = SegmentedButtonDefaults.itemShape(i, 3)) {
                                Text(stringResource(label), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.interval), modifier = Modifier.weight(1f))
                    IconButton(onClick = { if (interval > 1) interval-- }, enabled = interval > 1) { Icon(Icons.Rounded.Remove, null) }
                    Text(interval.toString(), style = MaterialTheme.typography.titleMedium.merge(Tabular))
                    IconButton(onClick = { if (interval < 52) interval++ }) { Icon(Icons.Rounded.Add, null) }
                }
                val rule = RecurrenceRule(frequency, interval)
                Text(
                    // At an interval of 1 the selected button already says how often.
                    listOfNotNull(if (interval > 1) ruleLabel(rule) else null, nextLabel(rule, start, end, paused)).joinToString(" · "),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.start_date), modifier = Modifier.width(72.dp))
                    AssistChip(onClick = { picking = "start" }, label = { Text(formatDate(start)) }, leadingIcon = { Icon(Icons.Rounded.CalendarMonth, null) })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.end_date), modifier = Modifier.width(72.dp))
                    AssistChip(
                        onClick = { picking = "end" },
                        label = { Text(end?.let { formatDate(it) } ?: stringResource(Res.string.never)) },
                        leadingIcon = { Icon(Icons.Rounded.CalendarMonth, null) },
                    )
                    if (end != null) TextButton(onClick = { end = null }) { Text(stringResource(Res.string.never)) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.paused), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Switch(checked = paused, onCheckedChange = { paused = it })
                }
                Spacer(Modifier.height(8.dp))
            }
            Button(
                onClick = { save() },
                enabled = canSave,
                modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(16.dp).height(52.dp),
                shape = MaterialTheme.shapes.medium,
            ) { Text(stringResource(Res.string.save), style = MaterialTheme.typography.titleMedium) }
        }
    }

    picking?.let { which ->
        val initial = if (which == "start") start else end ?: start
        val state = rememberDatePickerState(initialSelectedDateMillis = initial.atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds())
        DatePickerDialog(
            onDismissRequest = { picking = null },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let {
                        val d = Instant.fromEpochMilliseconds(it).toLocalDateTime(TimeZone.UTC).date
                        if (which == "start") start = d else end = d
                    }
                    picking = null
                }) { Text(stringResource(Res.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { picking = null }) { Text(stringResource(Res.string.cancel)) } },
        ) { DatePicker(state) }
    }

    if (confirmDelete && recurringId != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(Res.string.delete_recurring_title)) },
            text = { Text(stringResource(Res.string.delete_recurring_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch { repository.deleteRecurring(recurringId); onDone() }
                }) { Text(stringResource(Res.string.delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
}
