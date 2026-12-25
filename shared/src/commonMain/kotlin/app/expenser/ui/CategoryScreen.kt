package app.expenser.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.expenser.data.ExpenserRepository
import app.expenser.domain.BudgetStatus
import app.expenser.domain.Entry
import app.expenser.domain.Kind
import app.expenser.domain.MonthAggregator
import app.expenser.domain.MonthBudgets
import app.expenser.domain.MonthKey
import app.expenser.resources.Res
import app.expenser.resources.add_entry
import app.expenser.resources.by_category
import app.expenser.resources.entries_count
import app.expenser.resources.general
import app.expenser.resources.no_entries
import app.expenser.resources.percent
import app.expenser.resources.set_budget
import app.expenser.resources.total
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun CategoryScreen(
    repository: ExpenserRepository,
    /** Can be a sub-category, too. */
    categoryId: String,
    month: MonthKey,
    onBack: () -> Unit,
    onOpenEntry: (String) -> Unit,
    onOpenCategory: (String) -> Unit,
    onAdd: () -> Unit,
    onChange: (before: List<Entry>, after: List<Entry>) -> Unit,
    onDelete: (ids: List<String>) -> Unit,
) {
    val categories by repository.categories.collectAsState(initial = emptyList())
    val entriesFlow = remember(month) { repository.entriesForMonth(month) }
    val monthEntries by entriesFlow.collectAsState(initial = null)
    val withReceipt by repository.entriesWithReceipts.collectAsState(initial = emptySet())
    val budgets by remember(month) { repository.budgets(month) }.collectAsState(initial = MonthBudgets.NONE)
    val own = categories.firstOrNull { it.id == categoryId }
    val entries = remember(categories, monthEntries, categoryId) {
        MonthAggregator.entriesOf(categoryId, categories, monthEntries.orEmpty())
    }
    val parts = remember(categories, entries) { MonthAggregator.partsOf(categoryId, categories, entries) }
    // Budgets compare against expenses only; income never counts toward a budget.
    val expenseTotal = entries.filter { it.kind == Kind.EXPENSE }.sumOf { it.amountCents }
    val total = if (own?.kind == Kind.INCOME) entries.filter { it.kind == Kind.INCOME }.sumOf { it.amountCents } else expenseTotal
    val byId = categories.associateBy { it.id }
    var editBudget by remember { mutableStateOf(false) }
    if (editBudget && own != null) BudgetDialog(repository, BudgetOf.One(own), usualCents = null) { editBudget = false }

    EntryListScreen(
        repository, own?.displayName().orEmpty(), onBack,
        shown = entries, all = monthEntries.orEmpty(), categories, onChange, onDelete,
        subtitle = monthTitle(month), addLabel = stringResource(Res.string.add_entry), onAdd = onAdd,
    ) { selection ->
        if (monthEntries == null || own == null) return@EntryListScreen
        item("header") {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CategoryBadge(own, size = 52.dp)
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(Res.string.total), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        AnimatedAmount(total, MaterialTheme.typography.headlineMedium.merge(Tabular).copy(fontWeight = FontWeight.SemiBold))
                        Text(
                            pluralStringResource(Res.plurals.entries_count, entries.size, entries.size.toString()),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                val budget = budgets.byCategory[categoryId]
                // A budget is set from now on, so an earlier month only shows the one it had.
                val canSet = own.kind == Kind.EXPENSE && own.parentId == null && month >= MonthKey.of(today())
                if (budget != null) {
                    Spacer(Modifier.height(8.dp))
                    BudgetBar(
                        BudgetStatus(expenseTotal, budget),
                        Modifier.clip(MaterialTheme.shapes.small).clickable(enabled = canSet) { editBudget = true }.padding(vertical = 8.dp),
                    )
                } else if (canSet) {
                    Spacer(Modifier.height(12.dp))
                    SecondaryButton(stringResource(Res.string.set_budget), { editBudget = true }, Modifier.fillMaxWidth())
                }
            }
        }
        if (parts.isNotEmpty()) {
            item("parts") {
                SectionCard {
                    SectionTitle(stringResource(Res.string.by_category))
                    parts.forEachIndexed { i, row ->
                        if (i > 0) Divider()
                        val isOwn = row.category.id == categoryId
                        CategoryRow(
                            row, stringResource(Res.string.percent, row.percentOfMonth.toString()),
                            title = if (isOwn) stringResource(Res.string.general) else row.category.displayName(),
                            onClick = { onOpenCategory(row.category.id) }.takeIf { !isOwn },
                        )
                    }
                }
            }
        }
        item("entries") {
            SectionCard {
                if (entries.isEmpty()) EmptyText(stringResource(Res.string.no_entries))
                entries.forEachIndexed { i, e ->
                    if (i > 0) Divider()
                    val category = byId[e.categoryId]
                    val subName = category?.takeIf { it.id != categoryId && e.description.isNotBlank() }?.displayName()?.takeUnless { it.equals(e.description, ignoreCase = true) }
                    EntryRow(
                        e, category, e.description.ifBlank { category?.displayName().orEmpty() }, listOfNotNull(formatDate(e.date), subName).joinToString(" · "),
                        hasReceipt = e.id in withReceipt,
                        selected = selection.ids?.contains(e.id),
                        onHold = { selection.start(e.id) },
                    ) { if (selection.ids != null) selection.toggle(e.id) else onOpenEntry(e.id) }
                }
            }
        }
    }
}
