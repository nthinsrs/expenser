package app.expenser.ui

import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.expenser.data.ExpenserRepository
import app.expenser.domain.Category
import app.expenser.domain.Entry
import app.expenser.domain.Tag
import app.expenser.resources.Res
import app.expenser.resources.change_category
import app.expenser.resources.delete
import app.expenser.resources.select
import app.expenser.resources.select_all
import app.expenser.resources.select_title
import app.expenser.resources.tags
import org.jetbrains.compose.resources.stringResource

/** The entries ticked in a list, to change or delete them together. */
@Stable
class EntrySelection {
    /** Null while nothing is being selected. */
    var ids by mutableStateOf<Set<String>?>(null)
        private set

    fun start(vararg first: String) { ids = first.toSet() }

    fun toggle(id: String) { ids = ids?.let { if (id in it) it - id else it + id } }

    fun selectAll(entries: List<Entry>) { ids = entries.mapTo(HashSet()) { it.id } }

    fun end() { ids = null }
}

/** A [ListScreen] of entries, where several can be ticked to change or delete them together. */
@Composable
fun EntryListScreen(
    repository: ExpenserRepository,
    title: String,
    onBack: () -> Unit,
    /** What is on the list now. Nothing out of sight is changed. */
    shown: List<Entry>,
    /** With the other parts of split purchases. */
    all: List<Entry>,
    categories: List<Category>,
    onChange: (before: List<Entry>, after: List<Entry>) -> Unit,
    onDelete: (ids: List<String>) -> Unit,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
    addLabel: String = "",
    onAdd: (() -> Unit)? = null,
    content: LazyListScope.(EntrySelection) -> Unit,
) {
    val tags by repository.tags.collectAsState(initial = emptyList())
    val selection = rememberOnScreen("selection") { EntrySelection() }
    val chosen = remember(shown, selection.ids) { selection.ids?.let { ids -> shown.filter { it.id in ids } } }
    PlatformBackHandler(enabled = chosen != null) { selection.end() }

    ListScreen(
        title = if (chosen == null) title else if (chosen.isEmpty()) stringResource(Res.string.select_title) else chosen.size.toString(),
        onBack = { if (chosen == null) onBack() else selection.end() },
        subtitle = if (chosen == null) subtitle else if (chosen.distinctBy { it.kind }.size == 1) money(chosen.sumOf { it.amountCents }) else null,
        actions = {
            if (chosen != null) {
                SelectionActions(repository, selection, chosen, shown, all, categories, tags, onChange, onDelete)
            } else {
                if (shown.isNotEmpty()) IconButton(onClick = { selection.start() }) { Icon(Icons.Rounded.Checklist, stringResource(Res.string.select)) }
                actions()
            }
        },
        addLabel = addLabel,
        onAdd = onAdd.takeIf { chosen == null },
        closes = chosen != null,
    ) { content(selection) }
}

/** What can be done with the [chosen] ones of the entries [shown], from the bar at the top. */
@Composable
private fun RowScope.SelectionActions(
    repository: ExpenserRepository,
    selection: EntrySelection,
    chosen: List<Entry>,
    shown: List<Entry>,
    all: List<Entry>,
    categories: List<Category>,
    tags: List<Tag>,
    onChange: (before: List<Entry>, after: List<Entry>) -> Unit,
    onDelete: (ids: List<String>) -> Unit,
) {
    var choosingCategory by remember { mutableStateOf(false) }
    var tagging by remember { mutableStateOf(false) }
    val any = chosen.isNotEmpty()
    // A category is for expenses or for income, never both.
    val kind = chosen.map { it.kind }.distinct().singleOrNull()

    fun change(entries: List<Entry>, to: (Entry) -> Entry) {
        val before = entries.filter { to(it) != it }
        selection.end()
        if (before.isNotEmpty()) onChange(before, before.map(to))
    }

    IconButton({ selection.selectAll(shown) }, enabled = chosen.size < shown.size) { Icon(Icons.Rounded.SelectAll, stringResource(Res.string.select_all)) }
    IconButton({ choosingCategory = true }, enabled = kind != null) { Icon(Icons.Outlined.Category, stringResource(Res.string.change_category)) }
    IconButton({ tagging = true }, enabled = any) { Icon(Icons.AutoMirrored.Outlined.Label, stringResource(Res.string.tags)) }
    IconButton(
        {
            selection.end()
            onDelete(chosen.map { it.id })
        },
        enabled = any,
    ) { Icon(Icons.Rounded.DeleteOutline, stringResource(Res.string.delete)) }

    if (choosingCategory && kind != null) {
        val same = chosen.map { it.categoryId }.distinct().singleOrNull()
        var categoryId by remember { mutableStateOf(same) }
        var openParentId by remember { mutableStateOf(categories.firstOrNull { it.id == same }?.parentId) }
        FormSheet(
            stringResource(Res.string.change_category),
            onDismiss = { choosingCategory = false },
            canSave = categoryId != null,
            onSave = {
                val id = categoryId
                choosingCategory = false
                if (id != null) change(chosen) { it.copy(categoryId = id) }
            },
        ) {
            CategoryPicker(
                pickableCategories(categories, kind), categoryId, openParentId,
                onOpenParent = { openParentId = it }, onSelect = { categoryId = it },
            )
        }
    }
    if (tagging) {
        // The parts of a split purchase have the same tags.
        val purchases = chosen.mapNotNullTo(HashSet()) { it.splitId }
        val ids = chosen.mapTo(HashSet()) { it.id }
        val whole = all.filter { it.id in ids || it.splitId in purchases }
        val common = whole.map { it.tagIds.toSet() }.reduceOrNull { a, b -> a intersect b }.orEmpty().toList()
        TagDialog(repository, tags, common, onDismiss = { tagging = false }) { ticked ->
            tagging = false
            val removed = common.toSet() - ticked.toSet()
            change(whole) { it.copy(tagIds = (it.tagIds - removed + ticked).distinct()) }
        }
    }
}
