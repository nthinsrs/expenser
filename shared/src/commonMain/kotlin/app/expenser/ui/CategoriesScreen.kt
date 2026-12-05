package app.expenser.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.expenser.data.ExpenserRepository
import app.expenser.domain.Category
import app.expenser.domain.Keypad
import app.expenser.domain.Kind
import app.expenser.domain.Money
import app.expenser.resources.Res
import app.expenser.resources.archive
import app.expenser.resources.archive_hint
import app.expenser.resources.archived
import app.expenser.resources.budget_value
import app.expenser.resources.categories
import app.expenser.resources.colour
import app.expenser.resources.edit_category
import app.expenser.resources.expense
import app.expenser.resources.icon
import app.expenser.resources.income_kind
import app.expenser.resources.monthly_budget
import app.expenser.resources.move_down
import app.expenser.resources.move_up
import app.expenser.resources.name
import app.expenser.resources.new_category
import app.expenser.resources.no_budget_hint
import app.expenser.resources.none_top_level
import app.expenser.resources.parent_category
import app.expenser.resources.save
import app.expenser.resources.sub_count
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun CategoriesScreen(
    repository: ExpenserRepository,
    onBack: () -> Unit,
    onEdit: (categoryId: String?, kind: Kind, parentId: String?) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val all by repository.categories.collectAsState(initial = emptyList())
    var kind by remember { mutableStateOf(Kind.EXPENSE) }
    val ofKind = all.filter { it.kind == kind }
    val tops = ofKind.filter { it.parentId == null }.sortedBy { it.sortOrder }
    val activeTops = tops.filter { !it.archived }
    val archivedTops = tops.filter { it.archived }

    fun move(siblings: List<Category>, index: Int, delta: Int) {
        val target = index + delta
        if (target !in siblings.indices) return
        val ids = siblings.map { it.id }.toMutableList()
        ids.add(target, ids.removeAt(index))
        scope.launch { repository.reorderCategories(ids) }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = { BackTopBar(stringResource(Res.string.categories), onBack) },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { onEdit(null, kind, null) },
                shape = RoundedCornerShape(24.dp),
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) { Icon(Icons.Rounded.Add, stringResource(Res.string.new_category)) }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp, padding.calculateTopPadding() + 4.dp, 16.dp, padding.calculateBottomPadding() + 96.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item("kind") {
                SingleChoiceSegmentedButtonRow(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                    listOf(Kind.EXPENSE to Res.string.expense, Kind.INCOME to Res.string.income_kind).forEachIndexed { i, (k, label) ->
                        SegmentedButton(selected = kind == k, onClick = { kind = k }, shape = SegmentedButtonDefaults.itemShape(i, 2)) {
                            Text(stringResource(label))
                        }
                    }
                }
            }
            item("active") {
                SectionCard(Modifier.widthIn(max = 640.dp)) {
                    activeTops.forEachIndexed { i, top ->
                        if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        val subs = ofKind.filter { it.parentId == top.id }.sortedBy { it.sortOrder }
                        CategoryManageRow(
                            category = top,
                            subtitle = listOfNotNull(
                                top.monthlyBudgetCents?.let { stringResource(Res.string.budget_value, moneyCompact(it)) },
                                subs.size.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.sub_count, it, it.toString()) },
                            ).joinToString(" · ").ifEmpty { null },
                            canUp = i > 0,
                            canDown = i < activeTops.lastIndex,
                            onUp = { move(activeTops, i, -1) },
                            onDown = { move(activeTops, i, +1) },
                            onClick = { onEdit(top.id, kind, null) },
                        )
                        subs.forEachIndexed { j, sub ->
                            CategoryManageRow(
                                category = sub,
                                subtitle = if (sub.archived) stringResource(Res.string.archived) else null,
                                indent = true,
                                canUp = j > 0,
                                canDown = j < subs.lastIndex,
                                onUp = { move(subs, j, -1) },
                                onDown = { move(subs, j, +1) },
                                onClick = { onEdit(sub.id, kind, top.id) },
                            )
                        }
                    }
                }
            }
            if (archivedTops.isNotEmpty()) {
                item("archived") {
                    SectionCard(Modifier.widthIn(max = 640.dp)) {
                        Text(
                            stringResource(Res.string.archived),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        archivedTops.forEach { top ->
                            CategoryManageRow(top, null, canUp = false, canDown = false, onUp = {}, onDown = {}, onClick = { onEdit(top.id, kind, null) })
                        }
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
    indent: Boolean = false,
    canUp: Boolean,
    canDown: Boolean,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = if (indent) 40.dp else 0.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryBadge(category, size = if (indent) 32.dp else 40.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                category.displayName(),
                style = if (indent) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (category.archived) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall.merge(Tabular), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (canUp || canDown) {
            IconButton(onClick = onUp, enabled = canUp) { Icon(Icons.Rounded.KeyboardArrowUp, stringResource(Res.string.move_up)) }
            IconButton(onClick = onDown, enabled = canDown) { Icon(Icons.Rounded.KeyboardArrowDown, stringResource(Res.string.move_down)) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CategoryEditScreen(
    repository: ExpenserRepository,
    categoryId: String?,
    kind: Kind,
    presetParentId: String?,
    onDone: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val all by repository.categories.collectAsState(initial = emptyList())
    val existing = all.firstOrNull { it.id == categoryId }
    var loaded by remember { mutableStateOf(categoryId == null) }

    var name by remember { mutableStateOf("") }
    var parentId by remember { mutableStateOf(presetParentId) }
    var colour by remember { mutableStateOf(CategoryPalette.first()) }
    var icon by remember { mutableStateOf("label") }
    var budget by remember { mutableStateOf("") }
    var archived by remember { mutableStateOf(false) }
    val builtinName = existing?.takeIf { it.name.startsWith("@") }?.displayName()

    LaunchedEffect(existing?.id, builtinName) {
        if (existing != null && !loaded) {
            name = builtinName ?: existing.name
            parentId = existing.parentId
            colour = existing.colour
            icon = existing.icon
            budget = existing.monthlyBudgetCents?.let { Keypad.fromCents(it) }.orEmpty()
            archived = existing.archived
            loaded = true
        }
    }

    val hasChildren = existing != null && all.any { it.parentId == existing.id }
    val parentChoices = all.filter { it.kind == kind && it.parentId == null && it.id != categoryId && !it.archived }
    val budgetCents = budget.takeIf { it.isNotBlank() }?.let { Money.parseCents(it) }
    val budgetValid = budget.isBlank() || (budgetCents != null && budgetCents > 0)
    val canSave = loaded && name.isNotBlank() && budgetValid

    fun save() = scope.launch {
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
            monthlyBudgetCents = if (kind == Kind.EXPENSE) budgetCents else null,
        )
        repository.saveCategory(c)
        onDone()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = { BackTopBar(stringResource(if (categoryId == null) Res.string.new_category else Res.string.edit_category), onDone) },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()).imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier.weight(1f).widthIn(max = 640.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CategoryBadge(Category("preview", name, null, kind, colour, icon), size = 56.dp, selected = true)
                    Spacer(Modifier.width(16.dp))
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it.take(40) },
                        label = { Text(stringResource(Res.string.name)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = MaterialTheme.shapes.medium,
                    )
                }

                if (!hasChildren) {
                    ParentChooser(parentChoices, parentId) { parentId = it }
                }

                Text(stringResource(Res.string.colour), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    CategoryPalette.forEach { c ->
                        val selected = c == colour
                        Box(
                            Modifier.size(40.dp).background(Color(c), CircleShape)
                                .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                                .clickable { colour = c },
                            contentAlignment = Alignment.Center,
                        ) { if (selected) Icon(Icons.Rounded.Check, null, tint = Color.White) }
                    }
                }

                Text(stringResource(Res.string.icon), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CategoryIconKeys.forEach { key ->
                        val selected = key == icon
                        Surface(
                            onClick = { icon = key },
                            shape = MaterialTheme.shapes.small,
                            color = if (selected) Color(colour).copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceContainerLow,
                            border = if (selected) BorderStroke(2.dp, Color(colour)) else null,
                            modifier = Modifier.size(48.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(categoryIcon(key), key, tint = if (selected) Color(colour) else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }

                if (kind == Kind.EXPENSE) {
                    AmountField(
                        value = budget,
                        onChange = { budget = it },
                        label = stringResource(Res.string.monthly_budget),
                        supporting = stringResource(Res.string.no_budget_hint),
                    )
                }

                if (existing != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(Res.string.archive), style = MaterialTheme.typography.titleMedium)
                            Text(stringResource(Res.string.archive_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = archived, onCheckedChange = { archived = it })
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            Button(
                onClick = { save() },
                enabled = canSave,
                modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(16.dp).height(52.dp),
                shape = MaterialTheme.shapes.medium,
            ) { Text(stringResource(Res.string.save), style = MaterialTheme.typography.titleMedium) }
        }
    }
}

@Composable
private fun ParentChooser(choices: List<Category>, selectedId: String?, onSelect: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val selected = choices.firstOrNull { it.id == selectedId }
    Column {
        Text(stringResource(Res.string.parent_category), style = MaterialTheme.typography.titleSmall)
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
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                DropdownMenuItem(text = { Text(stringResource(Res.string.none_top_level)) }, onClick = { onSelect(null); open = false })
                choices.forEach { c ->
                    DropdownMenuItem(
                        text = { Text(c.displayName()) },
                        leadingIcon = { CategoryBadge(c, size = 28.dp) },
                        onClick = { onSelect(c.id); open = false },
                    )
                }
            }
        }
    }
}
