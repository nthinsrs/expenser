package app.expenser.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.expenser.data.BackupFile
import app.expenser.data.ExpenserRepository
import app.expenser.domain.Category
import app.expenser.domain.CsvFile
import app.expenser.domain.ImportGroup
import app.expenser.domain.ImportPlan
import app.expenser.domain.ImportRow
import app.expenser.domain.Kind
import app.expenser.domain.group
import app.expenser.resources.Res
import app.expenser.resources.entries_count
import app.expenser.resources.expenses
import app.expenser.resources.from_date
import app.expenser.resources.import_button
import app.expenser.resources.import_categories
import app.expenser.resources.import_date_note
import app.expenser.resources.import_day_first
import app.expenser.resources.import_failed
import app.expenser.resources.import_month_first
import app.expenser.resources.import_skipped
import app.expenser.resources.import_title
import app.expenser.resources.income
import app.expenser.resources.new_category
import app.expenser.resources.to_date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** Shows what is in a file from another app and where it will go, before anything is added. */
@Composable
fun ImportScreen(repository: ExpenserRepository, file: CsvFile, onDone: () -> Unit, onImported: (Int) -> Unit) {
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val files = rememberFileAccess()
    val categories by repository.categories.collectAsState(initial = emptyList())
    val nameOf = categoryNameResolver()
    var dayFirst by rememberSaveable { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    val rows = remember(file, dayFirst) { file.rows(dayFirst) }
    val groups = remember(rows) { rows.groupBy { it.group }.toList().sortedWith(compareBy({ it.first.kind }, { -it.second.sumOf { r -> r.cents } })) }
    // Choices made here; null stands for a new category.
    val chosen = remember { mutableStateMapOf<ImportGroup, String?>() }

    fun targetOf(group: ImportGroup): Category? =
        if (group in chosen) categories.firstOrNull { it.id == chosen[group] } else ImportPlan.match(group, categories, nameOf)

    fun import() {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val targets = groups.mapNotNull { (group, _) -> targetOf(group)?.let { group to it.id } }.toMap()
                val plan = withContext(Dispatchers.Default) { ImportPlan.build(rows, targets, categories, CategoryPalette, nameOf) }
                // With nothing to add, the copy from before the last import is worth keeping.
                val added = if (repository.countNew(plan.entries) == 0) 0 else {
                    files.writePrivate(BEFORE_RESTORE) { BackupFile.write(repository, it) }
                    repository.importEntries(plan.newCategories, plan.entries)
                }
                onImported(added)
                onDone()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                busy = false
                snackbar.showSnackbar(getString(Res.string.import_failed))
            }
        }
    }

    FormScreen(
        title = stringResource(Res.string.import_title),
        onClose = onDone,
        canSave = !busy && categories.isNotEmpty() && rows.isNotEmpty(),
        onSave = ::import,
        saveLabel = stringResource(Res.string.import_button),
        snackbar = snackbar,
    ) {
        SectionCard {
            SectionTitle(pluralStringResource(Res.plurals.entries_count, rows.size, rows.size.toString()))
            if (rows.isNotEmpty()) {
                TotalLine(stringResource(Res.string.from_date), formatDate(rows.minOf { it.date }))
                TotalLine(stringResource(Res.string.to_date), formatDate(rows.maxOf { it.date }))
            }
            Kind.entries.forEach { kind ->
                val total = rows.filter { it.kind == kind }.sumOf { it.cents }
                if (total > 0) TotalLine(stringResource(if (kind == Kind.EXPENSE) Res.string.expenses else Res.string.income), money(total))
            }
            if (file.isDateUnclear) {
                Spacer(Modifier.height(12.dp))
                Choice(listOf(true to Res.string.import_day_first, false to Res.string.import_month_first), dayFirst) { dayFirst = it }
                Spacer(Modifier.height(8.dp))
                Note(stringResource(Res.string.import_date_note))
            }
            val skipped = file.lineCount - rows.size
            if (skipped > 0) {
                Spacer(Modifier.height(8.dp))
                Note(stringResource(Res.string.import_skipped, skipped.toString()))
            }
        }
        SectionCard {
            SectionTitle(stringResource(Res.string.import_categories))
            groups.forEachIndexed { i, (group, list) ->
                if (i > 0) Divider()
                GroupRow(group, list, targetOf(group), pickableCategories(categories, group.kind), nameOf) { chosen[group] = it }
            }
        }
    }
}

@Composable
private fun GroupRow(
    group: ImportGroup,
    rows: List<ImportRow>,
    target: Category?,
    choices: List<Category>,
    nameOf: (Category) -> String,
    onChoose: (String?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val new = stringResource(Res.string.new_category)
    NavRow(
        listOf(group.category, group.subcategory).filter { it.isNotBlank() }.joinToString(" › ").ifEmpty { "?" },
        subtitle = "${pluralStringResource(Res.plurals.entries_count, rows.size, rows.size.toString())} · ${money(rows.sumOf { it.cents })}",
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (target != null) {
                    CategoryBadge(target, size = 28.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(target?.let(nameOf) ?: new, Modifier.widthIn(max = 132.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Rounded.ArrowDropDown, null)
                // Sub-categories come right after the category they belong to.
                val ordered = choices.filter { it.parentId == null }.flatMap { top -> listOf(top) + choices.filter { it.parentId == top.id } }
                CategoryMenu(open, { open = false }, new, ordered, onChoose)
            }
        },
    ) { open = true }
}
