package app.expenser.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.expenser.data.ExpenserRepository
import app.expenser.domain.Keypad
import app.expenser.domain.Kind
import app.expenser.domain.Merchant
import app.expenser.domain.Money
import app.expenser.domain.Recurrence
import app.expenser.domain.RecurrenceRule
import app.expenser.domain.RecurrenceRule.Frequency
import app.expenser.domain.Recurring
import app.expenser.domain.RecurringTotals
import app.expenser.domain.isActive
import app.expenser.domain.yearCents
import app.expenser.resources.Res
import app.expenser.resources.a_year
import app.expenser.resources.amount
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
import app.expenser.resources.interval
import app.expenser.resources.less
import app.expenser.resources.monthly
import app.expenser.resources.monthly_short
import app.expenser.resources.more
import app.expenser.resources.never
import app.expenser.resources.new_recurring
import app.expenser.resources.next_on
import app.expenser.resources.no_end_date
import app.expenser.resources.no_recurring
import app.expenser.resources.past_entries_added
import app.expenser.resources.paused
import app.expenser.resources.per_month
import app.expenser.resources.per_year
import app.expenser.resources.recurring_entries
import app.expenser.resources.recurring_totals_note
import app.expenser.resources.repeat
import app.expenser.resources.repeat_never
import app.expenser.resources.repeats
import app.expenser.resources.start_date
import app.expenser.resources.weekly
import app.expenser.resources.weekly_short
import app.expenser.resources.yearly
import app.expenser.resources.yearly_short
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun ruleLabel(rule: RecurrenceRule): String = when (rule.frequency) {
    Frequency.WEEKLY -> if (rule.interval == 1) stringResource(Res.string.weekly) else stringResource(Res.string.every_n_weeks, rule.interval.toString())
    Frequency.MONTHLY -> if (rule.interval == 1) stringResource(Res.string.monthly) else stringResource(Res.string.every_n_months, rule.interval.toString())
    Frequency.YEARLY -> if (rule.interval == 1) stringResource(Res.string.yearly) else stringResource(Res.string.every_n_years, rule.interval.toString())
}

/** The next date of a rule, or why there is none. */
@Composable
internal fun nextLabel(rule: RecurrenceRule, start: LocalDate, end: LocalDate?, paused: Boolean, from: LocalDate): String {
    if (paused) return stringResource(Res.string.paused)
    val next = Recurrence.nextOccurrence(rule, start, end, from) ?: return stringResource(Res.string.ended)
    return stringResource(Res.string.next_on, formatDate(next))
}

/** How often an entry repeats, or that it does not. */
@Composable
fun RepeatChip(rule: RecurrenceRule?, onClick: () -> Unit) = FilterChip(
    selected = rule != null,
    onClick = onClick,
    label = { Text(rule?.let { ruleLabel(it) } ?: stringResource(Res.string.repeat)) },
    leadingIcon = { Icon(Icons.Rounded.Repeat, rule?.let { stringResource(Res.string.repeat) }, Modifier.size(FilterChipDefaults.IconSize)) },
)

/** What an entry can be repeated by with two taps. Anything else is set on the screen of the recurring entry. */
private val COMMON_RULES = listOf(
    RecurrenceRule(Frequency.WEEKLY), RecurrenceRule(Frequency.WEEKLY, 2), RecurrenceRule(Frequency.MONTHLY), RecurrenceRule(Frequency.YEARLY),
)

@Composable
fun RepeatMenu(rule: RecurrenceRule?, onPick: (RecurrenceRule?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        RepeatChip(rule) { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            COMMON_RULES.forEach { MenuItem(ruleLabel(it)) { open = false; onPick(it) } }
            if (rule != null) MenuItem(stringResource(Res.string.repeat_never)) { open = false; onPick(null) }
        }
    }
}

@Composable
fun RecurringListScreen(repository: ExpenserRepository, onBack: () -> Unit, onEdit: (String?) -> Unit) {
    val list by repository.recurring.collectAsState(initial = null)
    val categories by repository.categories.collectAsState(initial = emptyList())
    val byId = categories.associateBy { it.id }

    ListScreen(
        stringResource(Res.string.recurring_entries), onBack,
        addLabel = stringResource(Res.string.new_recurring), onAdd = { onEdit(null) },
    ) {
        val items = list ?: return@ListScreen
        // The entry of today is in the ledger already.
        val day = today().plus(1, DateTimeUnit.DAY)
        val totals = RecurringTotals.of(items, day)
        if (totals.count > 0) {
            item("totals") {
                SectionCard {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        StatPill(stringResource(Res.string.per_month), money(totals.monthCents), Modifier.weight(1f))
                        StatPill(stringResource(Res.string.per_year), money(totals.yearCents), Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(8.dp))
                    Note(stringResource(Res.string.recurring_totals_note))
                }
            }
        }
        item("list") {
            SectionCard {
                if (items.isEmpty()) EmptyText(stringResource(Res.string.no_recurring))
                // What costs most comes first; what costs nothing any more last.
                val order = compareByDescending<Recurring> { it.isActive(day) }.thenBy { it.kind }.thenByDescending { it.yearCents }
                items.sortedWith(order).forEachIndexed { i, r ->
                    if (i > 0) Divider()
                    val cat = byId[r.categoryId]
                    NavRow(
                        title = r.description.ifBlank { cat?.displayName() ?: "" },
                        subtitle = ruleLabel(r.rule) + " · " + nextLabel(r.rule, r.startDate, r.endDate, r.paused, day),
                        leading = { cat?.let { CategoryBadge(it) } },
                        trailing = {
                            Column(horizontalAlignment = Alignment.End) {
                                AmountText(r.amountCents, r.kind)
                                if (r.kind == Kind.EXPENSE && r.yearCents != r.amountCents && r.isActive(day)) {
                                    Note(stringResource(Res.string.a_year, moneyCompact(r.yearCents)))
                                }
                            }
                        },
                        onClick = { onEdit(r.id) },
                    )
                }
            }
        }
    }
}

@Composable
fun RecurringEditScreen(
    repository: ExpenserRepository,
    recurringId: String?,
    onDone: () -> Unit,
    suggestion: Recurring? = null,
    onUnsaved: () -> Unit = onDone,
    onNewCategory: (Kind, parentId: String?) -> Unit = { _, _ -> },
) {
    val store = rememberStoring()
    val categories by repository.categories.collectAsState(initial = emptyList())
    var loaded by rememberOnScreen("loaded") { mutableStateOf(recurringId == null && suggestion == null) }
    var amount by rememberOnScreen("amount") { mutableStateOf("") }
    var kind by rememberOnScreen("kind") { mutableStateOf(Kind.EXPENSE) }
    var categoryId by rememberOnScreen("categoryId") { mutableStateOf<String?>(null) }
    var openParentId by rememberOnScreen("openParentId") { mutableStateOf<String?>(null) }
    var description by rememberOnScreen("description") { mutableStateOf("") }
    var frequency by rememberOnScreen("frequency") { mutableStateOf(Frequency.MONTHLY) }
    var interval by rememberOnScreen("interval") { mutableStateOf(1) }
    var start by rememberOnScreen("start") { mutableStateOf(today()) }
    var end by rememberOnScreen("end") { mutableStateOf<LocalDate?>(null) }
    var paused by rememberOnScreen("paused") { mutableStateOf(false) }
    var savedStart by rememberOnScreen<MutableState<LocalDate?>>("savedStart") { mutableStateOf(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(recurringId) {
        if (!loaded) {
            (if (recurringId == null) suggestion else repository.recurringById(recurringId))?.let { r ->
                amount = Keypad.fromCents(r.amountCents)
                kind = r.kind
                categoryId = r.categoryId
                description = r.description
                frequency = r.rule.frequency
                interval = r.rule.interval
                start = r.startDate
                end = r.endDate
                paused = r.paused
                if (recurringId != null) savedStart = r.startDate
            }
            loaded = true
        }
    }
    LaunchedEffect(categories, categoryId) {
        categories.firstOrNull { it.id == categoryId }?.parentId?.let { openParentId = it }
    }

    val cents = Money.parseCents(amount)
    val canSave = loaded && cents != null && cents > 0 && categoryId != null && (end == null || end!! >= start)

    val rule = RecurrenceRule(frequency, interval)

    val saver = rememberSaver()
    fun save() = saver.save {
        repository.saveRecurring(
            Recurring(
                id = recurringId ?: ExpenserRepository.newId(),
                amountCents = cents ?: return@save,
                kind = kind,
                categoryId = categoryId ?: return@save,
                description = description,
                rule = rule,
                startDate = start,
                endDate = end,
                paused = paused,
            ),
            today(),
        )
        // Under whatever name it was saved, it is not to be suggested again.
        if (suggestion != null) repository.setNotRegular(Merchant.key(suggestion.description), true)
        onDone()
    }

    FormScreen(
        title = stringResource(if (recurringId == null) Res.string.new_recurring else Res.string.edit_recurring),
        onClose = onDone,
        canSave = canSave,
        saver = saver,
        onSave = ::save,
        onUnsaved = onUnsaved.takeIf {
            rememberIsChanged(loaded, amount, categoryId, description, frequency, interval, start, end, paused) && !saver.busy
        },
        actions = {
            if (recurringId != null) {
                IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Rounded.DeleteOutline, stringResource(Res.string.delete)) }
            }
        },
    ) {
        KindChoice(kind) { kind = it; categoryId = null; openParentId = null }
        AmountField(amount, { amount = it }, stringResource(Res.string.amount))
        CategoryPicker(
            categories = pickableCategories(categories, kind),
            selectedId = categoryId,
            openParentId = openParentId,
            onOpenParent = { openParentId = it },
            onSelect = { categoryId = it },
            onNew = { onNewCategory(kind, it) },
        )
        OutlinedTextField(
            value = description,
            onValueChange = { description = it.take(80) },
            label = { Text(stringResource(Res.string.description)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        )

        FieldLabel(stringResource(Res.string.repeats))
        Choice(
            listOf(Frequency.WEEKLY to Res.string.weekly_short, Frequency.MONTHLY to Res.string.monthly_short, Frequency.YEARLY to Res.string.yearly_short),
            frequency,
        ) { frequency = it }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.interval), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            IconButton(onClick = { if (interval > 1) interval-- }, enabled = interval > 1) { Icon(Icons.Rounded.Remove, stringResource(Res.string.less)) }
            Text(interval.toString(), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleMedium.merge(Tabular))
            IconButton(onClick = { if (interval < 52) interval++ }) { Icon(Icons.Rounded.Add, stringResource(Res.string.more)) }
        }
        val past = if (paused) 0 else Recurrence.pastDates(rule, start, end, savedStart, today()).size
        Note(
            listOfNotNull(
                // At an interval of 1 the selected button already says how often.
                if (interval > 1) ruleLabel(rule) else null,
                nextLabel(rule, start, end, paused, if (start == savedStart) today().plus(1, DateTimeUnit.DAY) else today()),
                if (past > 0) pluralStringResource(Res.plurals.past_entries_added, past, past.toString()) else null,
            ).joinToString(" · "),
        )

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            DateField(stringResource(Res.string.start_date), start, Modifier.weight(1f)) { start = it; end = end?.coerceAtLeast(it) }
            DateField(stringResource(Res.string.end_date), end, Modifier.weight(1f), none = stringResource(Res.string.never), earliest = start) { end = it }
        }
        if (end != null) TextButton(onClick = { end = null }) { Text(stringResource(Res.string.no_end_date)) }
        SwitchRow(stringResource(Res.string.paused), paused) { paused = it }
    }

    if (confirmDelete && recurringId != null) {
        ConfirmDialog(
            stringResource(Res.string.delete_recurring_title), stringResource(Res.string.delete_recurring_body), stringResource(Res.string.delete),
            onDismiss = { confirmDelete = false }, danger = true,
        ) {
            confirmDelete = false
            store { repository.deleteRecurring(recurringId); onDone() }
        }
    }
}
