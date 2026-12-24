package app.expenser.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.expenser.data.ExpenserRepository
import app.expenser.domain.Category
import app.expenser.domain.Entry
import app.expenser.domain.EntryFilter
import app.expenser.domain.Kind
import app.expenser.domain.MonthKey
import app.expenser.resources.Res
import app.expenser.resources.all_categories
import app.expenser.resources.all_entries
import app.expenser.resources.clear
import app.expenser.resources.entries_none
import app.expenser.resources.expenses
import app.expenser.resources.filter_all
import app.expenser.resources.income
import app.expenser.resources.no_results
import app.expenser.resources.period_3_months
import app.expenser.resources.period_all
import app.expenser.resources.period_month
import app.expenser.resources.period_year
import app.expenser.resources.search_entries
import app.expenser.resources.select
import app.expenser.resources.total_expenses
import app.expenser.resources.total_income
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private enum class Period(val label: StringResource) {
    MONTH(Res.string.period_month), THREE_MONTHS(Res.string.period_3_months), YEAR(Res.string.period_year), ALL(Res.string.period_all);

    fun dates(today: LocalDate): ClosedRange<LocalDate>? = when (this) {
        MONTH -> MonthKey.of(today).days
        THREE_MONTHS -> MonthKey.of(today).plus(-2).firstDay..MonthKey.of(today).lastDay
        YEAR -> LocalDate(today.year, 1, 1)..LocalDate(today.year, 12, 31)
        ALL -> null
    }
}

/** The entries that a search or a filter leaves. */
private class ShownEntries(val entries: List<Entry>) {
    val days = entries.groupBy { it.date }.toList()
    val spent = entries.filter { it.kind == Kind.EXPENSE }.sumOf { it.amountCents }
    val earned = entries.filter { it.kind == Kind.INCOME }.sumOf { it.amountCents }
}

@Composable
fun AllEntriesScreen(
    repository: ExpenserRepository,
    /** Starts with this month. */
    month: MonthKey?,
    onBack: () -> Unit,
    onOpenEntry: (String) -> Unit,
    onChange: (before: List<Entry>, after: List<Entry>) -> Unit,
    onDelete: (ids: List<String>) -> Unit,
) {
    val entries by repository.allEntries.collectAsState(initial = null)
    val categories by repository.categories.collectAsState(initial = emptyList())
    val withReceipt by repository.entriesWithReceipts.collectAsState(initial = emptySet())
    var query by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf<Kind?>(null) }
    val day = LocalDay.current
    val otherMonth = month?.takeUnless { it.contains(day) }
    // Null stands for the month that the screen was opened with.
    var period by rememberSaveable { mutableStateOf(if (month == null) Period.ALL else if (otherMonth == null) Period.MONTH else null) }
    val dates = when (val p = period) { null -> month?.days; else -> p.dates(day) }
    var rootId by rememberSaveable { mutableStateOf<String?>(null) }
    var tagId by rememberSaveable { mutableStateOf<String?>(null) }
    val tags by repository.tags.collectAsState(initial = emptyList())
    val nameOf = categoryNameResolver()
    val byId = remember(categories) { categories.associateBy { it.id } }
    val filter = EntryFilter(query, kind, rootId, dates?.start, dates?.endInclusive, tagId)
    val result by computed(entries, categories, tags, filter, nameOf) {
        entries?.takeIf { categories.isNotEmpty() }?.let { ShownEntries(filter.apply(it, categories, tags, nameOf)) }
    }
    val found = result
    val selection = rememberOnScreen("selection") { EntrySelection() }
    // Only what is on the list, so nothing out of sight is changed.
    val chosen = remember(found, selection.ids) { selection.ids?.let { ids -> found?.entries.orEmpty().filter { it.id in ids } } }
    PlatformBackHandler(enabled = chosen != null) { selection.end() }

    ListScreen(
        title = when {
            chosen == null -> stringResource(Res.string.all_entries)
            chosen.isEmpty() -> stringResource(Res.string.select)
            else -> chosen.size.toString()
        },
        onBack = { if (chosen == null) onBack() else selection.end() },
        subtitle = chosen?.takeIf { list -> list.distinctBy { it.kind }.size == 1 }?.let { list -> money(list.sumOf { it.amountCents }) },
        actions = {
            if (chosen != null) {
                SelectionActions(repository, selection, chosen, found?.entries.orEmpty(), entries.orEmpty(), categories, tags, onChange, onDelete)
            } else if (!found?.entries.isNullOrEmpty()) {
                IconButton(onClick = { selection.start() }) { Icon(Icons.Rounded.Checklist, stringResource(Res.string.select)) }
            }
        },
        closes = chosen != null,
    ) {
        if (found == null) return@ListScreen
        item("search") {
            Column(Modifier.contentWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(stringResource(Res.string.search_entries)) },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, stringResource(Res.string.clear)) }
                    },
                    singleLine = true,
                    shape = MaterialTheme.shapes.extraLarge,
                )
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(null to Res.string.filter_all, Kind.EXPENSE to Res.string.expenses, Kind.INCOME to Res.string.income).forEach { (k, label) ->
                        FilterChip(selected = kind == k, onClick = { kind = k }, label = { Text(stringResource(label)) })
                    }
                    CategoryFilterChip(categories, rootId) { rootId = it }
                    TagFilterChip(tags, tagId) { tagId = it }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (otherMonth != null) FilterChip(selected = period == null, onClick = { period = null }, label = { Text(monthTitle(otherMonth)) })
                    Period.entries.forEach { p ->
                        FilterChip(selected = period == p, onClick = { period = p }, label = { Text(stringResource(p.label)) })
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(stringResource(Res.string.total_expenses, money(found.spent)), style = MaterialTheme.typography.labelLarge.merge(Tabular))
                    if (found.earned > 0) {
                        Text(
                            stringResource(Res.string.total_income, money(found.earned)),
                            style = MaterialTheme.typography.labelLarge.merge(Tabular),
                            color = LocalStatusColors.current.positive,
                        )
                    }
                }
            }
        }
        if (found.entries.isEmpty()) {
            item("empty") {
                EmptyText(stringResource(if (entries.isNullOrEmpty()) Res.string.entries_none else Res.string.no_results))
            }
        }
        items(found.days, key = { it.first.toString() }) { (date, list) -> DayCard(date, list, byId, withReceipt, onOpenEntry, selection) }
    }
}

@Composable
internal fun CategoryFilterChip(categories: List<Category>, selected: String?, onSelect: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val current = categories.firstOrNull { it.id == selected }
    Box {
        FilterChip(
            selected = current != null,
            onClick = { open = true },
            label = { Text(current?.displayName() ?: stringResource(Res.string.all_categories)) },
            trailingIcon = { Icon(Icons.Rounded.ArrowDropDown, null, Modifier.size(18.dp)) },
        )
        val tops = categories.filter { it.parentId == null }.sortedWith(compareBy({ it.kind }, { it.sortOrder }))
        CategoryMenu(open, { open = false }, stringResource(Res.string.all_categories), tops, onSelect = onSelect)
    }
}
