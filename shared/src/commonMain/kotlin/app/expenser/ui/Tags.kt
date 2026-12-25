package app.expenser.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.expenser.data.ExpenserRepository
import app.expenser.domain.Entry
import app.expenser.domain.Kind
import app.expenser.domain.MonthAggregator
import app.expenser.domain.MonthBudgets
import app.expenser.domain.Tag
import app.expenser.domain.TagTotal
import app.expenser.resources.Res
import app.expenser.resources.by_category
import app.expenser.resources.delete
import app.expenser.resources.entries_count
import app.expenser.resources.entries_none
import app.expenser.resources.income
import app.expenser.resources.name
import app.expenser.resources.ok
import app.expenser.resources.percent
import app.expenser.resources.reports
import app.expenser.resources.reports_hint
import app.expenser.resources.save
import app.expenser.resources.spent
import app.expenser.resources.tag
import app.expenser.resources.tag_all
import app.expenser.resources.tag_delete_body
import app.expenser.resources.tag_delete_title
import app.expenser.resources.tag_edit
import app.expenser.resources.tag_exists
import app.expenser.resources.tag_new
import app.expenser.resources.tag_none
import app.expenser.resources.tags
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** The tags of an entry in one chip that opens the dialog, then the ones used lately, to add with one tap. */
@Composable
fun TagChips(tags: List<Tag>, selected: List<String>, recent: List<String>, onAdd: (String) -> Unit, onOpen: () -> Unit) {
    val names = tags.filter { it.id in selected }.map { it.name }
    FilterChip(
        selected = names.isNotEmpty(),
        onClick = onOpen,
        label = { Text(names.joinToString().ifEmpty { stringResource(Res.string.tag) }, Modifier.widthIn(max = 160.dp), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Label, null, Modifier.size(FilterChipDefaults.IconSize)) },
    )
    tags.filter { it.id in recent && it.id !in selected }.sortedBy { recent.indexOf(it.id) }.take(2).forEach { tag ->
        SuggestionChip({ onAdd(tag.id) }, { Text(tag.name, maxLines = 1) })
    }
}

/** Chooses the tags of an entry. A new one is made when a name is typed. */
@Composable
fun TagDialog(repository: ExpenserRepository, tags: List<Tag>, selected: List<String>, onDismiss: () -> Unit, onDone: (List<String>) -> Unit) {
    val store = rememberStoring()
    var name by remember { mutableStateOf("") }
    var chosen by remember { mutableStateOf(selected.toSet()) }
    FormDialog(
        stringResource(Res.string.tags), stringResource(Res.string.ok), onDismiss,
        onConfirm = {
            store(onDismiss) {
                val typed = name.trim()
                val new = typed.takeIf { it.isNotEmpty() }?.let { t ->
                    tags.firstOrNull { it.name.equals(t, ignoreCase = true) } ?: Tag(ExpenserRepository.newId(), t).also { repository.saveTag(it) }
                }
                onDone((chosen + listOfNotNull(new?.id)).toList())
            }
        },
    ) {
        NameField(name, { name = it }, stringResource(Res.string.tag_new))
        tags.forEach { tag ->
            CheckRow(tag.name, tag.id in chosen) { on -> chosen = if (on) chosen + tag.id else chosen - tag.id }
        }
    }
}

@Composable
fun TagFilterChip(tags: List<Tag>, selected: String?, onSelect: (String?) -> Unit) {
    if (tags.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    val current = tags.firstOrNull { it.id == selected }
    Box {
        FilterChip(
            selected = current != null,
            onClick = { open = true },
            label = { Text(current?.name ?: stringResource(Res.string.tag_all)) },
            trailingIcon = { Icon(Icons.Rounded.ArrowDropDown, null, Modifier.size(18.dp)) },
        )
        DropdownMenu(open, { open = false }) {
            MenuItem(stringResource(Res.string.tag_all)) { open = false; onSelect(null) }
            tags.forEach { tag -> MenuItem(tag.name) { open = false; onSelect(tag.id) } }
        }
    }
}

@Composable
fun TagsScreen(repository: ExpenserRepository, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val tags by repository.tags.collectAsState(initial = null)
    val entries by repository.allEntries.collectAsState(initial = null)
    var adding by remember { mutableStateOf(false) }
    val result by computed(tags, entries) { tags?.let { all -> entries?.let { TagTotal.of(all, it) } } }

    ListScreen(stringResource(Res.string.tags), onBack, addLabel = stringResource(Res.string.tag_new), onAdd = { adding = true }) {
        val totals = result ?: return@ListScreen
        item("list") {
            SectionCard {
                if (totals.isEmpty()) EmptyText(stringResource(Res.string.tag_none))
                totals.forEachIndexed { i, total ->
                    if (i > 0) Divider()
                    NavRow(
                        total.tag.name,
                        subtitle = if (total.from != null && total.to != null) formatPeriod(total.from, total.to) else stringResource(Res.string.entries_none),
                        leading = { SettingIcon(Icons.AutoMirrored.Rounded.Label) },
                        trailing = { if (total.count > 0) AmountText(total.spentCents, Kind.EXPENSE) },
                    ) { onOpen(total.tag.id) }
                }
            }
        }
    }
    if (adding) TagNameDialog(repository, null, tags.orEmpty(), onDismiss = { adding = false })
}

/** What one tag comes to, by category and entry by entry. */
@Composable
fun TagScreen(
    repository: ExpenserRepository,
    tagId: String,
    onBack: () -> Unit,
    onOpenEntry: (String) -> Unit,
    onReport: () -> Unit,
    onChange: (before: List<Entry>, after: List<Entry>) -> Unit,
    onDelete: (ids: List<String>) -> Unit,
) {
    val tags by repository.tags.collectAsState(initial = emptyList())
    val all by repository.allEntries.collectAsState(initial = null)
    val categories by repository.categories.collectAsState(initial = emptyList())
    val withReceipt by repository.entriesWithReceipts.collectAsState(initial = emptySet())
    val store = rememberStoring()
    var editing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val tag = tags.firstOrNull { it.id == tagId }
    val entries = remember(all, tagId) { all?.filter { tagId in it.tagIds } }
    val summary = remember(entries, categories) { entries?.let { MonthAggregator.summarize(categories, it, MonthBudgets.NONE) } }
    val byId = categories.associateBy { it.id }

    EntryListScreen(
        repository, tag?.name.orEmpty(), onBack,
        shown = entries.orEmpty(), all = all.orEmpty(), categories, onChange, onDelete,
        actions = {
            IconButton(onClick = { editing = true }) { Icon(Icons.Rounded.Edit, stringResource(Res.string.tag_edit)) }
            IconButton(onClick = { deleting = true }) { Icon(Icons.Rounded.DeleteOutline, stringResource(Res.string.delete)) }
        },
    ) { selection ->
        if (summary == null || entries == null) return@EntryListScreen
        item("header") {
            SectionCard {
                Text(stringResource(Res.string.spent), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FitText(money(summary.spentCents), MaterialTheme.typography.headlineMedium.merge(Tabular))
                if (summary.hasIncome) TotalLine(stringResource(Res.string.income), money(summary.incomeCents))
                Note(
                    listOfNotNull(
                        pluralStringResource(Res.plurals.entries_count, entries.size, entries.size.toString()),
                        entries.lastOrNull()?.let { formatPeriod(it.date, entries.first().date) },
                    ).joinToString(" · "),
                )
                if (entries.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    NavRow(stringResource(Res.string.reports), stringResource(Res.string.reports_hint), { SettingIcon(Icons.Rounded.Description) }, onClick = onReport)
                }
            }
        }
        if (summary.expenseRows.size > 1) {
            item("categories") {
                SectionCard {
                    SectionTitle(stringResource(Res.string.by_category))
                    summary.expenseRows.forEachIndexed { i, row ->
                        if (i > 0) Divider()
                        CategoryRow(row, stringResource(Res.string.percent, row.percentOfMonth.toString()))
                    }
                }
            }
        }
        items(entries.groupBy { it.date }.toList(), key = { it.first.toString() }) { (date, list) ->
            DayCard(date, list, byId, withReceipt, onOpenEntry, selection)
        }
    }
    if (editing && tag != null) TagNameDialog(repository, tag, tags, onDismiss = { editing = false })
    if (deleting) {
        ConfirmDialog(
            stringResource(Res.string.tag_delete_title), stringResource(Res.string.tag_delete_body), stringResource(Res.string.delete),
            onDismiss = { deleting = false }, danger = true,
        ) { store({ deleting = false }) { repository.deleteTag(tagId); onBack() } }
    }
}

/** Names a new tag or renames [tag]. */
@Composable
private fun TagNameDialog(repository: ExpenserRepository, tag: Tag?, tags: List<Tag>, onDismiss: () -> Unit) {
    val store = rememberStoring()
    var name by remember { mutableStateOf(tag?.name.orEmpty()) }
    val taken = tags.any { it.id != tag?.id && it.name.equals(name.trim(), ignoreCase = true) }
    FormDialog(
        stringResource(if (tag == null) Res.string.tag_new else Res.string.tag_edit), stringResource(Res.string.save), onDismiss,
        canConfirm = name.isNotBlank() && !taken,
        onConfirm = { store(onDismiss) { repository.saveTag(Tag(tag?.id ?: ExpenserRepository.newId(), name)); onDismiss() } },
    ) {
        NameField(name, { name = it }, stringResource(Res.string.name), error = if (taken) stringResource(Res.string.tag_exists) else null)
    }
}
