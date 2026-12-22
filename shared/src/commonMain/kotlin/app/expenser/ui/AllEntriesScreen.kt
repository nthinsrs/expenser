package app.expenser.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.expenser.data.ExpenserRepository
import app.expenser.domain.Category
import app.expenser.domain.Entry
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
    val grouped = filtered.groupBy { it.date }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = { BackTopBar(stringResource(Res.string.all_entries), onBack) },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp, padding.calculateTopPadding() + 4.dp, 16.dp, padding.calculateBottomPadding() + 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item("search") {
                Column(Modifier.widthIn(max = 640.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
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
                    Text(stringResource(Res.string.no_results), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp))
                }
            }
            grouped.forEach { (date, list) ->
                item(date.toString()) {
                    SectionCard(Modifier.widthIn(max = 640.dp)) {
                        Text(formatDate(date), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        list.forEach { e -> EntryListRow(e, byId, e.id in withReceipt) { onOpenEntry(e.id) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun EntryListRow(e: Entry, byId: Map<String, Category>, hasReceipt: Boolean, onClick: () -> Unit) {
    val cat = byId[e.categoryId]
    val parent = cat?.parentId?.let(byId::get)
    val label = EntryLabel.of(e.description, cat?.displayName(), parent?.displayName())
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        cat?.let { CategoryBadge(it, size = 36.dp) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(label.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            label.subtitle?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (hasReceipt) ReceiptMark()
        Text(
            (if (e.kind == Kind.INCOME) "+" else "") + money(e.amountCents),
            style = MaterialTheme.typography.titleMedium.merge(Tabular),
            color = if (e.kind == Kind.INCOME) LocalStatusColors.current.positive else MaterialTheme.colorScheme.onSurface,
        )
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
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(stringResource(Res.string.all_categories)) }, onClick = { onSelect(null); open = false })
            categories.filter { it.parentId == null }.sortedWith(compareBy({ it.kind }, { it.sortOrder })).forEach { c ->
                DropdownMenuItem(
                    text = { Text(c.displayName()) },
                    leadingIcon = { CategoryBadge(c, size = 28.dp) },
                    onClick = { onSelect(c.id); open = false },
                )
            }
        }
    }
}
