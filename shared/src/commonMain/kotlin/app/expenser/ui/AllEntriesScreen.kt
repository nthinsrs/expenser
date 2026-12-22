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
import app.expenser.domain.EntryFilter
import app.expenser.domain.EntryLabel
import app.expenser.domain.Kind
import app.expenser.domain.MonthKey
import app.expenser.resources.Res
import app.expenser.resources.all_categories
import app.expenser.resources.all_entries
import app.expenser.resources.clear
import app.expenser.resources.expenses
import app.expenser.resources.filter_all
import app.expenser.resources.income
import app.expenser.resources.no_results
import app.expenser.resources.period_3_months
import app.expenser.resources.period_all
import app.expenser.resources.period_month
import app.expenser.resources.period_year
import app.expenser.resources.search_entries
import app.expenser.resources.total_expenses
import app.expenser.resources.total_income
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private enum class Period(val label: StringResource) {
    MONTH(Res.string.period_month), THREE_MONTHS(Res.string.period_3_months), YEAR(Res.string.period_year), ALL(Res.string.period_all);

    fun from(today: LocalDate): LocalDate? = when (this) {
        MONTH -> MonthKey.of(today).firstDay
        THREE_MONTHS -> MonthKey.of(today).plus(-2).firstDay
        YEAR -> LocalDate(today.year, 1, 1)
        ALL -> null
    }
}

@Composable
fun AllEntriesScreen(repository: ExpenserRepository, onBack: () -> Unit, onOpenEntry: (String) -> Unit) {
    val entries by repository.allEntries.collectAsState(initial = null)
    val categories by repository.categories.collectAsState(initial = emptyList())
    val withReceipt by repository.entriesWithReceipts.collectAsState(initial = emptySet())
    var query by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf<Kind?>(null) }
    var period by rememberSaveable { mutableStateOf(Period.ALL) }
    var rootId by rememberSaveable { mutableStateOf<String?>(null) }
    val nameOf = categoryNameResolver()
    val byId = categories.associateBy { it.id }

    val filtered = remember(entries, categories, query, kind, period, rootId) {
        EntryFilter(query, kind, rootId, period.from(today()), null).apply(entries.orEmpty(), categories, nameOf)
    }
    val grouped = remember(filtered) { filtered.groupBy { it.date }.toList() }

    ListScreen(stringResource(Res.string.all_entries), onBack) {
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
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Period.entries.forEach { p ->
                        FilterChip(selected = period == p, onClick = { period = p }, label = { Text(stringResource(p.label)) })
                    }
                }
                val spent = filtered.filter { it.kind == Kind.EXPENSE }.sumOf { it.amountCents }
                val earned = filtered.filter { it.kind == Kind.INCOME }.sumOf { it.amountCents }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(stringResource(Res.string.total_expenses, money(spent)), style = MaterialTheme.typography.labelLarge.merge(Tabular))
                    if (earned > 0) {
                        Text(
                            stringResource(Res.string.total_income, money(earned)),
                            style = MaterialTheme.typography.labelLarge.merge(Tabular),
                            color = LocalStatusColors.current.positive,
                        )
                    }
                }
            }
        }
        if (entries != null && filtered.isEmpty()) {
            item("empty") {
                EmptyText(stringResource(Res.string.no_results))
            }
        }
        items(grouped, key = { it.first.toString() }) { (date, list) ->
            SectionCard {
                SectionTitle(formatDate(date))
                list.forEachIndexed { i, e ->
                    if (i > 0) Divider()
                    val category = byId[e.categoryId]
                    val label = EntryLabel.of(e.description, category?.displayName(), category?.parentId?.let(byId::get)?.displayName())
                    EntryRow(e, category, label.title, label.subtitle, marks = { if (e.id in withReceipt) ReceiptMark() }) { onOpenEntry(e.id) }
                }
            }
        }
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
        CategoryMenu(open, { open = false }, stringResource(Res.string.all_categories), tops, onSelect)
    }
}
