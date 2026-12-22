package app.expenser.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.expenser.data.ExpenserRepository
import app.expenser.domain.BudgetStatus
import app.expenser.domain.Entry
import app.expenser.domain.Kind
import app.expenser.domain.MonthAggregator
import app.expenser.domain.MonthKey
import app.expenser.resources.Res
import app.expenser.resources.add_entry
import app.expenser.resources.back
import app.expenser.resources.entries_count
import app.expenser.resources.no_entries
import app.expenser.resources.total
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryScreen(
    repository: ExpenserRepository,
    rootId: String,
    month: MonthKey,
    onBack: () -> Unit,
    onOpenEntry: (String) -> Unit,
    onAdd: () -> Unit,
) {
    val categories by repository.categories.collectAsState(initial = emptyList())
    val entriesFlow = remember(month) { repository.entriesForMonth(month) }
    val monthEntries by entriesFlow.collectAsState(initial = emptyList())
    val withReceipt by repository.entriesWithReceipts.collectAsState(initial = emptySet())
    val root = categories.firstOrNull { it.id == rootId }
    val entries = remember(categories, monthEntries, rootId) {
        MonthAggregator.entriesForRoot(rootId, categories, monthEntries)
    }
    // Budgets compare against expenses only; income never counts toward a budget.
    val expenseTotal = entries.filter { it.kind == Kind.EXPENSE }.sumOf { it.amountCents }
    val total = if (root?.kind == Kind.INCOME) entries.filter { it.kind == Kind.INCOME }.sumOf { it.amountCents } else expenseTotal
    val byId = categories.associateBy { it.id }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(root?.displayName() ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(monthTitle(month), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(Res.string.back)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onAdd,
                shape = RoundedCornerShape(24.dp),
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) { Icon(Icons.Rounded.Add, stringResource(Res.string.add_entry)) }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = padding.calculateTopPadding() + 4.dp,
                bottom = padding.calculateBottomPadding() + 96.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item("header") {
                SectionCard(Modifier.widthIn(max = 640.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        root?.let { CategoryBadge(it, size = 52.dp) }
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
                    root?.monthlyBudgetCents?.takeIf { root.kind == Kind.EXPENSE }?.let { budget ->
                        Spacer(Modifier.height(16.dp))
                        BudgetBar(BudgetStatus(expenseTotal, budget))
                    }
                }
            }
            item("entries") {
                SectionCard(Modifier.widthIn(max = 640.dp)) {
                    if (entries.isEmpty()) {
                        Text(
                            stringResource(Res.string.no_entries),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    }
                    entries.forEachIndexed { i, e ->
                        if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        EntryRow(
                            e,
                            subName = byId[e.categoryId]?.takeIf { it.id != rootId }?.displayName(),
                            rootName = root?.displayName() ?: "",
                            hasReceipt = e.id in withReceipt,
                        ) { onOpenEntry(e.id) }
                    }
                }
            }
        }
    }
}

@Composable
private fun EntryRow(entry: Entry, subName: String?, rootName: String, hasReceipt: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                entry.description.ifBlank { subName ?: rootName },
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOfNotNull(formatDate(entry.date), subName?.takeIf { entry.description.isNotBlank() }).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.size(12.dp))
        if (hasReceipt) ReceiptMark()
        val sign = if (entry.kind == Kind.INCOME) "+" else ""
        Text(
            sign + money(entry.amountCents),
            style = MaterialTheme.typography.titleMedium.merge(Tabular),
            color = if (entry.kind == Kind.INCOME) LocalStatusColors.current.positive else MaterialTheme.colorScheme.onSurface,
        )
    }
}
