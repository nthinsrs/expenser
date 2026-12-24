package app.expenser.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.expenser.data.ExpenserRepository
import app.expenser.domain.Budgets
import app.expenser.domain.Category
import app.expenser.domain.Keypad
import app.expenser.domain.Kind
import app.expenser.domain.Money
import app.expenser.resources.Res
import app.expenser.resources.archive
import app.expenser.resources.archive_hint
import app.expenser.resources.archived
import app.expenser.resources.archived_one
import app.expenser.resources.budget_value
import app.expenser.resources.categories
import app.expenser.resources.category_delete_body
import app.expenser.resources.category_delete_title
import app.expenser.resources.category_in_use
import app.expenser.resources.colour
import app.expenser.resources.colour_number
import app.expenser.resources.delete
import app.expenser.resources.edit_category
import app.expenser.resources.icon
import app.expenser.resources.name
import app.expenser.resources.new_category
import app.expenser.resources.none_top_level
import app.expenser.resources.parent_category
import app.expenser.resources.sub_count
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun CategoriesScreen(
    repository: ExpenserRepository,
    onBack: () -> Unit,
    onEdit: (categoryId: String?, kind: Kind, parentId: String?) -> Unit,
) {
    val store = rememberStoring()
    val all by repository.categories.collectAsState(initial = emptyList())
    var kind by rememberSaveable { mutableStateOf(Kind.EXPENSE) }
    val ofKind = all.filter { it.kind == kind }
    val tops = ofKind.filter { it.parentId == null }.sortedBy { it.sortOrder }
    val activeTops = tops.filter { !it.archived }
    val archivedTops = tops.filter { it.archived }

    val list = rememberLazyListState()
    val reorder: (List<String>) -> Unit = { store { repository.reorderCategories(it) } }

    ListScreen(
        stringResource(Res.string.categories), onBack,
        addLabel = stringResource(Res.string.new_category), onAdd = { onEdit(null, kind, null) }, state = list,
    ) {
        if (all.isEmpty()) return@ListScreen
        item("kind") { KindChoice(kind) { kind = it } }
        item("active") {
            SectionCard {
                ReorderableRows(activeTops, { it.id }, list, reorder) { top, first, actions, handle ->
                    val subs = ofKind.filter { it.parentId == top.id }.sortedBy { it.sortOrder }
                    Column {
                        if (!first) Divider()
                        CategoryManageRow(
                            category = top,
                            subtitle = listOfNotNull(
                                top.monthlyBudgetCents?.let { stringResource(Res.string.budget_value, moneyCompact(it)) },
                                subs.size.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.sub_count, it, it.toString()) },
                            ).joinToString(" · ").ifEmpty { null },
                            modifier = actions,
                            handle = handle,
                            onClick = { onEdit(top.id, kind, null) },
                        )
                        ReorderableRows(subs, { it.id }, list, reorder) { sub, _, subActions, subHandle ->
                            CategoryManageRow(
                                category = sub,
                                subtitle = if (sub.archived) stringResource(Res.string.archived_one) else null,
                                indent = true,
                                modifier = subActions,
                                handle = subHandle,
                                onClick = { onEdit(sub.id, kind, top.id) },
                            )
                        }
                    }
                }
            }
        }
        if (archivedTops.isNotEmpty()) {
            item("archived") {
                SectionCard {
                    SectionTitle(stringResource(Res.string.archived))
                    archivedTops.forEach { top ->
                        CategoryManageRow(top, null) { onEdit(top.id, kind, null) }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryManageRow(
    category: Category,
    subtitle: String?,
    modifier: Modifier = Modifier,
    indent: Boolean = false,
    handle: @Composable () -> Unit = {},
    onClick: () -> Unit,
) {
    Row(
        modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = if (indent) 40.dp else 0.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryBadge(category, size = if (indent) 32.dp else RowIcon)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                category.displayName(),
                style = if (indent) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (category.archived) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
            if (subtitle != null) Note(subtitle)
        }
        handle()
    }
}

@Composable
fun CategoryEditScreen(
    repository: ExpenserRepository,
    categoryId: String?,
    kind: Kind,
    presetParentId: String?,
    onDone: () -> Unit,
    onUnsaved: () -> Unit = onDone,
    /** Gets the id of the category. */
    onSaved: (String) -> Unit = { onDone() },
) {
    val store = rememberStoring()
    val all by repository.categories.collectAsState(initial = emptyList())
    val existing = all.firstOrNull { it.id == categoryId }
    var loaded by rememberOnScreen("loaded") { mutableStateOf(categoryId == null) }

    var name by rememberOnScreen("name") { mutableStateOf("") }
    var parentId by rememberOnScreen("parentId") { mutableStateOf(presetParentId) }
    var pickedColour by rememberOnScreen("colour") { mutableStateOf<Long?>(null) }
    // Not again for each change of the categories: the new one is among them while this screen closes.
    val freeColour = remember(all.isEmpty(), parentId) { Category.colourFor(kind, all.firstOrNull { it.id == parentId }, all, CategoryPalette) }
    val colour = pickedColour ?: freeColour
    var icon by rememberOnScreen("icon") { mutableStateOf("label") }
    var budget by rememberOnScreen("budget") { mutableStateOf("") }
    var carry by rememberOnScreen("carry") { mutableStateOf(false) }
    var archived by rememberOnScreen("archived") { mutableStateOf(false) }
    val builtinName = existing?.takeIf { it.name.startsWith("@") }?.displayName()

    LaunchedEffect(existing?.id, builtinName) {
        if (existing != null && !loaded) {
            name = builtinName ?: existing.name
            parentId = existing.parentId
            pickedColour = existing.colour
            icon = existing.icon
            budget = existing.monthlyBudgetCents?.let { Keypad.fromCents(it) }.orEmpty()
            carry = existing.carryFrom != null
            archived = existing.archived
            loaded = true
        }
    }

    val hasChildren = existing != null && all.any { it.parentId == existing.id }
    val parentChoices = all.filter { it.kind == kind && it.parentId == null && it.id != categoryId && !it.archived }
    // A sub-category counts in the budget of the category it belongs to.
    val hasBudget = kind == Kind.EXPENSE && parentId == null
    // Zero is no budget.
    val budgetCents = budget.takeIf { hasBudget }?.let { Money.parseCents(it) }?.takeIf { it > 0 }
    val budgetValid = !hasBudget || budget.isBlank() || Money.parseCents(budget) != null
    // One that has entries can only be archived. The last one stays, so that there is always a category to choose.
    val isUsed by produceState<Boolean?>(null, existing?.id, all) { value = existing?.let { repository.isCategoryUsed(it.id) } }
    val canDelete = isUsed == false && all.any { it.kind == kind && it.parentId == null && !it.archived && it.id != categoryId }
    var confirmDelete by remember { mutableStateOf(false) }
    val canSave = loaded && name.isNotBlank() && budgetValid

    val saver = rememberSaver()
    fun save() = saver.save {
        val siblings = all.filter { it.kind == kind && it.parentId == parentId }
        val storedName = if (builtinName != null && name.trim() == builtinName) existing.name else name.trim()
        val c = Category(
            id = existing?.id ?: ExpenserRepository.newId(),
            name = storedName,
            parentId = parentId,
            kind = kind,
            colour = colour,
            icon = icon,
            sortOrder = existing?.takeIf { it.parentId == parentId }?.sortOrder ?: ((siblings.maxOfOrNull { it.sortOrder } ?: -1) + 1),
            archived = archived,
            monthlyBudgetCents = budgetCents,
            carryFrom = Budgets.carryStart(existing?.carryFrom, carry && budgetCents != null, today()),
        )
        repository.saveCategory(c)
        onSaved(c.id)
    }

    FormScreen(
        title = stringResource(if (categoryId == null) Res.string.new_category else Res.string.edit_category),
        onClose = onDone,
        canSave = canSave,
        saver = saver,
        onSave = ::save,
        onUnsaved = onUnsaved.takeIf { rememberIsChanged(loaded, name, parentId, pickedColour, icon, budget, carry, archived) && !saver.busy },
        actions = {
            if (canDelete) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Rounded.DeleteOutline, stringResource(Res.string.delete)) }
        },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CategoryBadge(Category("preview", name, null, kind, colour, icon), size = 56.dp, selected = true)
            Spacer(Modifier.width(16.dp))
            NameField(name, { name = it }, stringResource(Res.string.name), Modifier.weight(1f))
        }

        if (!hasChildren) {
            ParentChooser(parentChoices, parentId) { parentId = it }
        }

        FieldLabel(stringResource(Res.string.colour))
        AdaptiveGrid(CategoryPalette, minCell = 40.dp, gap = 10.dp) { c, cell ->
            val selected = c == colour
            val label = stringResource(Res.string.colour_number, (CategoryPalette.indexOf(c) + 1).toString())
            Box(
                cell.background(Color(c), CircleShape)
                    .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                    .selectable(selected, role = Role.RadioButton) { pickedColour = c }
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) { if (selected) Icon(Icons.Rounded.Check, null, tint = Color.White) }
        }

        FieldLabel(stringResource(Res.string.icon))
        AdaptiveGrid(CategoryIconKeys, minCell = 48.dp, gap = 8.dp) { key, cell ->
            val selected = key == icon
            Surface(
                selected = selected,
                onClick = { icon = key },
                shape = MaterialTheme.shapes.small,
                color = if (selected) Color(colour).copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceContainerLow,
                border = if (selected) BorderStroke(2.dp, Color(colour)) else null,
                modifier = cell.semantics { role = Role.RadioButton },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(categoryIcon(key), iconName(key), tint = if (selected) Color(colour) else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        if (hasBudget) BudgetFields(budget, { budget = it }, carry, { carry = it }, optional = true)

        if (existing != null) {
            SwitchRow(stringResource(Res.string.archive), archived, subtitle = stringResource(Res.string.archive_hint)) { archived = it }
            if (isUsed == true) Note(stringResource(Res.string.category_in_use))
        }
    }

    if (confirmDelete && existing != null) {
        ConfirmDialog(
            stringResource(Res.string.category_delete_title), stringResource(Res.string.category_delete_body), stringResource(Res.string.delete),
            onDismiss = { confirmDelete = false }, danger = true,
        ) {
            confirmDelete = false
            store { repository.deleteCategory(existing.id); onDone() }
        }
    }
}

@Composable
private fun ParentChooser(choices: List<Category>, selectedId: String?, onSelect: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val selected = choices.firstOrNull { it.id == selectedId }
    Column {
        FieldLabel(stringResource(Res.string.parent_category))
        Spacer(Modifier.height(8.dp))
        Box {
            OutlinedButton(onClick = { open = true }, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                if (selected != null) {
                    CategoryBadge(selected, size = 24.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(selected?.displayName() ?: stringResource(Res.string.none_top_level), modifier = Modifier.weight(1f))
                Icon(Icons.Rounded.KeyboardArrowDown, null)
            }
            CategoryMenu(open, { open = false }, stringResource(Res.string.none_top_level), choices, onSelect = onSelect)
        }
    }
}
