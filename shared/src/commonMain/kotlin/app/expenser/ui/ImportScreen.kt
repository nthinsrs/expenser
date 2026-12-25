package app.expenser.ui

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.expenser.data.BackupFile
import app.expenser.data.ExpenserRepository
import app.expenser.domain.Category
import app.expenser.domain.Doubt
import app.expenser.domain.ImportFile
import app.expenser.domain.ImportGroup
import app.expenser.domain.ImportPlan
import app.expenser.domain.ImportProblem
import app.expenser.domain.ImportRow
import app.expenser.domain.Kind
import app.expenser.domain.Shop
import app.expenser.domain.StatementLine
import app.expenser.domain.StatementPlan
import app.expenser.domain.group
import app.expenser.resources.Res
import app.expenser.resources.entries_count
import app.expenser.resources.expenses
import app.expenser.resources.from_date
import app.expenser.resources.import_backup
import app.expenser.resources.import_button
import app.expenser.resources.import_categories
import app.expenser.resources.import_date_note
import app.expenser.resources.import_day_first
import app.expenser.resources.import_failed
import app.expenser.resources.import_locked
import app.expenser.resources.import_month_first
import app.expenser.resources.import_no_file
import app.expenser.resources.import_nothing
import app.expenser.resources.import_pdf
import app.expenser.resources.import_picture
import app.expenser.resources.import_skipped
import app.expenser.resources.import_spreadsheet
import app.expenser.resources.import_title
import app.expenser.resources.import_unreadable
import app.expenser.resources.income
import app.expenser.resources.new_category
import app.expenser.resources.ok
import app.expenser.resources.select_all
import app.expenser.resources.show_all
import app.expenser.resources.show_more
import app.expenser.resources.statement_adds_up
import app.expenser.resources.statement_already_here
import app.expenser.resources.statement_currency
import app.expenser.resources.statement_known
import app.expenser.resources.statement_leave_out
import app.expenser.resources.statement_left_out
import app.expenser.resources.statement_left_out_note
import app.expenser.resources.statement_no_balances
import app.expenser.resources.statement_off_by
import app.expenser.resources.statement_recognized
import app.expenser.resources.statement_recognized_note
import app.expenser.resources.statement_refunds
import app.expenser.resources.statement_refunds_note
import app.expenser.resources.statement_swap
import app.expenser.resources.statement_swap_hint
import app.expenser.resources.statement_ticked
import app.expenser.resources.statement_transfers
import app.expenser.resources.statement_twin
import app.expenser.resources.statement_unknown
import app.expenser.resources.statement_unknown_note
import app.expenser.resources.to_date
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** Shows what is in a file and where it will go, before anything is added. */
@Composable
fun ImportScreen(
    repository: ExpenserRepository,
    file: ImportFile,
    onDone: () -> Unit,
    onUnsaved: () -> Unit = onDone,
    onNewCategory: (Kind) -> Unit = {},
    onImported: (Int) -> Unit,
) =
    if (file.isStatement) StatementImport(repository, file, onDone, onUnsaved, onNewCategory, onImported)
    else ListImport(repository, file, onDone, onUnsaved, onImported)

/** What to say about a file that cannot be used. */
val ImportProblem.message: StringResource
    get() = when (this) {
        ImportProblem.PDF -> Res.string.import_pdf
        ImportProblem.PICTURE -> Res.string.import_picture
        ImportProblem.LOCKED -> Res.string.import_locked
        ImportProblem.SPREADSHEET -> Res.string.import_spreadsheet
        ImportProblem.BACKUP -> Res.string.import_backup
        ImportProblem.UNREADABLE -> Res.string.import_unreadable
        ImportProblem.NO_FILE -> Res.string.import_no_file
    }

/** From another app: its categories are matched with the ones here, or made. */
@Composable
private fun ListImport(repository: ExpenserRepository, file: ImportFile, onDone: () -> Unit, onUnsaved: () -> Unit, onImported: (Int) -> Unit) {
    val categories by repository.categories.collectAsState(initial = emptyList())
    val entries by repository.allEntries.collectAsState(initial = null)
    val nameOf = categoryNameResolver()
    var dayFirst by rememberOnScreen("dayFirst") { mutableStateOf(file.isProbablyDayFirst) }
    // Possible duplicates that the user wants anyway.
    val ticked = rememberOnScreen("ticked") { mutableStateMapOf<Int, Boolean>() }
    var showLikely by remember { mutableStateOf(false) }
    // Read off the main thread: a file can have thousands of lines.
    var read by rememberOnScreen("read") { mutableStateOf<ReadList?>(null) }
    LaunchedEffect(file, dayFirst, entries) {
        val known = entries ?: return@LaunchedEffect
        val ids = repository.entryIds()
        read = withContext(Dispatchers.Default) {
            val rows = file.rows(dayFirst)
            ReadList(rows, ImportPlan.alreadyHere(rows, known, ids), dayFirst)
        }
    }
    val ticks = ticked.filterValues { it }.keys.toSet()
    val taken = remember(read, ticks) { read?.with(ticks) }
    val rows = taken?.rows.orEmpty()
    var shown by rememberSaveable { mutableStateOf(SHOWN) }
    // Choices made here; null stands for a new category.
    val chosen = rememberOnScreen("chosen") { mutableStateMapOf<ImportGroup, String?>() }

    fun targetOf(group: ImportGroup): Category? =
        if (group in chosen) categories.firstOrNull { it.id == chosen[group] } else ImportPlan.match(group, categories, nameOf)
    // What needs a look comes first.
    val groups = remember(taken, categories) { taken?.groups.orEmpty().sortedBy { ImportPlan.match(it.first, categories, nameOf) != null } }

    ImportForm(
        repository, canImport = categories.isNotEmpty() && rows.isNotEmpty() && read?.dayFirst == dayFirst,
        onDone, onUnsaved.takeIf { chosen.isNotEmpty() || ticks.isNotEmpty() }, onImported,
        plan = {
            val targets = groups.mapNotNull { (group, _) -> targetOf(group)?.let { group to it.id } }.toMap()
            val list = checkNotNull(read)
            withContext(Dispatchers.Default) { ImportPlan.build(list.all, targets, categories, CategoryPalette, nameOf, list.here.imported + (list.here.likely.keys - ticks)) }
        },
    ) {
        val list = read ?: return@ImportForm
        SectionCard {
            Totals(rows)
            val imported = list.here.imported.size
            if (imported == list.all.size) Note(stringResource(Res.string.import_nothing))
            else if (imported > 0) {
                Spacer(Modifier.height(8.dp))
                Note(stringResource(Res.string.statement_known, imported.toString()))
            }
            DateOrder(file, dayFirst) {
                dayFirst = it
                ticked.clear()
            }
            LeftOutLines(file.lineCount - list.all.size)
        }
        // Another export of this app, or entries that were typed by hand before switching.
        if (list.likely.isNotEmpty()) SectionCard {
            SectionTitle(stringResource(Res.string.statement_left_out), stringResource(Res.string.statement_left_out_note))
            LeftOutRow(Doubt.ALREADY_HERE, list.likely, { it.index in ticks }) { showLikely = true }
        }
        if (showLikely) {
            LinesDialog(
                stringResource(Doubt.ALREADY_HERE.label), list.likely, categories, nameOf, { it.index in ticks },
                onTick = { line, on -> ticked[line.index] = on }, note = null,
            ) { showLikely = false }
        }
        if (groups.isNotEmpty()) SectionCard {
            SectionTitle(stringResource(Res.string.import_categories))
            val new = stringResource(Res.string.new_category)
            groups.take(shown).forEachIndexed { i, (group, list) ->
                if (i > 0) Divider()
                TargetRow(group.label.ifEmpty { "?" }, countAndTotal(list), targetOf(group), new, pickableCategories(categories, group.kind), nameOf) { chosen[group] = it }
            }
            ShowMore(groups.size, shown) { shown += MORE_SHOWN }
        }
    }
}

/** From a bank or a card: what is new is put into categories by shop, and what is probably not spending is left out. */
@Composable
private fun StatementImport(
    repository: ExpenserRepository,
    file: ImportFile,
    onDone: () -> Unit,
    onUnsaved: () -> Unit,
    onNewCategory: (Kind) -> Unit,
    onImported: (Int) -> Unit,
) {
    val categories by repository.categories.collectAsState(initial = emptyList())
    val entries by repository.allEntries.collectAsState(initial = null)
    val nameOf = categoryNameResolver()
    var dayFirst by rememberOnScreen("dayFirst") { mutableStateOf(file.isProbablyDayFirst) }
    var swap by rememberOnScreen("swap") { mutableStateOf(false) }
    // There at once when this screen comes back, so that its list stays where it was.
    var found by rememberOnScreen("found") { mutableStateOf<Found?>(null) }
    // Choices made here; null stands for leaving a shop out.
    val chosen = rememberOnScreen("chosen") { mutableStateMapOf<Pair<Kind, String>, String?>() }
    // Lines that would be left out but are wanted, and the other way around.
    val ticked = rememberOnScreen("ticked") { mutableStateMapOf<Int, Boolean>() }
    var shown by remember { mutableStateOf<Doubt?>(null) }
    var shownShop by remember { mutableStateOf<Shop?>(null) }
    // The shop that a new category is being made for.
    var making by rememberOnScreen("making") { mutableStateOf<Pair<Kind, String>?>(null) }
    OnNewCategory { id -> making?.let { chosen[it] = id } }
    fun makeCategory(shop: Shop) {
        making = shop.kind to shop.key
        onNewCategory(shop.kind)
    }

    LaunchedEffect(file, dayFirst, swap, entries, categories) {
        val known = entries
        if (known == null || categories.isEmpty()) return@LaunchedEffect
        val ids = repository.entryIds()
        found = withContext(Dispatchers.Default) {
            val rows = file.rows(dayFirst, swap)
            val lines = StatementPlan.lines(rows, known, ids)
            Found(rows.size, lines, StatementPlan.shops(lines, known, categories), dayFirst, swap)
        }
    }

    fun isTaken(line: StatementLine) = ticked[line.index] ?: (line.doubt == null)
    fun tick(line: StatementLine, on: Boolean) = if (on == (line.doubt == null)) ticked -= line.index else ticked[line.index] = on
    fun targetOf(shop: Shop): Category? {
        val id = shop.kind to shop.key
        return if (id in chosen) categories.firstOrNull { it.id == chosen[id] }
        else categories.firstOrNull { it.id == shop.categoryId } ?: StatementPlan.fallback(shop.kind, categories)
    }

    // A shop stays on the list when none of its lines is wanted, so that they can be ticked again.
    val shops = found?.shops.orEmpty().map { it to it.lines.filter(::isTaken) }.filter { (shop, lines) -> lines.isNotEmpty() || shop.lines.any { it.doubt == null } }
    val taken = shops.filter { (shop, lines) -> lines.isNotEmpty() && targetOf(shop) != null }

    ImportForm(
        // Not while the lines on screen are still from before the last change.
        repository, canImport = taken.isNotEmpty() && found?.let { it.dayFirst == dayFirst && it.swap == swap } == true,
        onDone, onUnsaved.takeIf { chosen.isNotEmpty() || ticked.isNotEmpty() || swap }, onImported,
        plan = {
            ImportPlan.Result(emptyList(), taken.flatMap { (shop, lines) ->
                val category = targetOf(shop) ?: return@flatMap emptyList()
                lines.map { StatementPlan.entry(it, shop.name, category.id) }
            })
        },
    ) {
        val result = found ?: return@ImportForm
        SectionCard {
            Totals(taken.flatMap { (_, lines) -> lines.map { it.row } })
            val known = result.rowCount - result.lines.size
            if (result.lines.isEmpty()) Note(stringResource(Res.string.import_nothing))
            else if (known > 0) {
                Spacer(Modifier.height(8.dp))
                Note(stringResource(Res.string.statement_known, known.toString()))
            }
            DateOrder(file, dayFirst) { dayFirst = it }
            LeftOutLines(file.lineCount - result.rowCount)
            if (file.isDocument && result.lines.isNotEmpty() && !swap) BalanceCheck(file.offBy)
            file.otherCurrency?.let {
                Spacer(Modifier.height(8.dp))
                Note(stringResource(Res.string.statement_currency, it))
            }
            // The other way around, everything that is here already would look new.
            if (!file.isDirectionSure && (swap || result.lines.isNotEmpty())) {
                Spacer(Modifier.height(4.dp))
                SwitchRow(stringResource(Res.string.statement_swap), swap, stringResource(Res.string.statement_swap_hint)) { swap = it }
            }
        }
        val doubts = result.lines.groupBy { it.doubt }
        if (doubts.keys.any { it != null }) {
            SectionCard {
                SectionTitle(stringResource(Res.string.statement_left_out), stringResource(Res.string.statement_left_out_note))
                Doubt.entries.filter { it in doubts }.forEachIndexed { i, doubt ->
                    val lines = doubts.getValue(doubt)
                    if (i > 0) Divider()
                    LeftOutRow(doubt, lines, ::isTaken) { shown = doubt }
                }
            }
        }
        val (known, new) = shops.partition { it.first.categoryId != null }
        ShopCard(
            stringResource(Res.string.statement_unknown), stringResource(Res.string.statement_unknown_note), new, categories, ::targetOf, nameOf,
            ::makeCategory, onLines = { shownShop = it },
        ) { shop, id ->
            chosen[shop.kind to shop.key] = id
        }
        ShopCard(
            stringResource(Res.string.statement_recognized), stringResource(Res.string.statement_recognized_note), known, categories, ::targetOf, nameOf,
            ::makeCategory, onLines = { shownShop = it },
        ) { shop, id ->
            chosen[shop.kind to shop.key] = id
        }
        shown?.let { doubt ->
            LinesDialog(
                stringResource(doubt.label), doubts[doubt].orEmpty(), categories, nameOf, ::isTaken, ::tick,
                note = if (doubt == Doubt.REFUND) stringResource(Res.string.statement_refunds_note) else null,
            ) { shown = null }
        }
        shownShop?.let { shop ->
            // As it was when it opened: a line that is unticked stays, to be ticked again.
            val lines = remember(shop) { shop.lines.filter { it.doubt == null || isTaken(it) } }
            LinesDialog(shop.name.ifEmpty { "?" }, lines, categories, nameOf, ::isTaken, ::tick, note = null) { shownShop = null }
        }
    }
}

/** [dayFirst] and [swap] are how the file was read for this. */
private class Found(val rowCount: Int, val lines: List<StatementLine>, val shops: List<Shop>, val dayFirst: Boolean, val swap: Boolean)

/** Lines that are not added unless they are ticked. */
@Composable
private fun LeftOutRow(doubt: Doubt, lines: List<StatementLine>, isTaken: (StatementLine) -> Boolean, onClick: () -> Unit) {
    val back = lines.count(isTaken)
    NavRow(
        stringResource(doubt.label),
        subtitle = countAndTotal(lines.map { it.row }) + if (back == 0) "" else " · " + stringResource(Res.string.statement_ticked, back.toString()),
        onClick = onClick,
    )
}

private val ImportGroup.label get() = listOf(category, subcategory).filter { it.isNotBlank() }.joinToString(" › ")

private val Doubt.label: StringResource
    get() = when (this) {
        Doubt.ALREADY_HERE -> Res.string.statement_already_here
        Doubt.TRANSFER -> Res.string.statement_transfers
        Doubt.REFUND -> Res.string.statement_refunds
    }

/** Shows this many rows at first: the first ones are what needs a look. */
private const val SHOWN = 25

/** And this many more each time: a file can have thousands of shops. */
private const val MORE_SHOWN = 100

@Composable
private fun ShowMore(count: Int, shown: Int, onClick: () -> Unit) {
    if (count <= shown) return
    Spacer(Modifier.height(8.dp))
    SecondaryButton(
        if (count - shown > MORE_SHOWN) stringResource(Res.string.show_more, (count - shown).toString()) else stringResource(Res.string.show_all, count.toString()),
        onClick,
    )
}

/** [dayFirst] is how the file was read for this. */
private class ReadList(val all: List<ImportRow>, val here: ImportPlan.Here, val dayFirst: Boolean) {
    /** Probably here in another way. */
    val likely = here.likely.entries.sortedBy { it.key }.map { (i, twin) ->
        StatementLine(i, twin.id, all[i], all[i].description.ifBlank { all[i].group.label }, "", Doubt.ALREADY_HERE, twin)
    }
    private val new = rowsWith(emptySet())

    /** What would be added when the likely ones at the places [ticked] are, too. */
    fun with(ticked: Set<Int>) = if (ticked.isEmpty()) new else rowsWith(ticked)

    private fun rowsWith(ticked: Set<Int>) = Rows(all.filterIndexed { i, _ -> i !in here.imported && (i !in here.likely || i in ticked) })

    class Rows(val rows: List<ImportRow>) {
        val groups = rows.groupBy { it.group }.toList().sortedWith(compareBy({ it.first.kind }, { -it.second.sumOf { r -> r.cents } }))
    }
}

@Composable
private fun ShopCard(
    title: String,
    note: String,
    shops: List<Pair<Shop, List<StatementLine>>>,
    categories: List<Category>,
    targetOf: (Shop) -> Category?,
    nameOf: (Category) -> String,
    onNew: (Shop) -> Unit,
    onLines: (Shop) -> Unit,
    onChoose: (Shop, String?) -> Unit,
) {
    if (shops.isEmpty()) return
    var shown by rememberSaveable { mutableStateOf(SHOWN) }
    val none = stringResource(Res.string.statement_leave_out)
    val choices = remember(categories) { Kind.entries.associateWith { pickableCategories(categories, it) } }
    SectionCard {
        SectionTitle(title, note)
        shops.take(shown).forEachIndexed { i, (shop, lines) ->
            if (i > 0) Divider()
            val subtitle = lines.singleOrNull()?.let { "${formatDate(it.row.date)} · ${money(it.row.cents)}" } ?: countAndTotal(lines.map { it.row })
            val target = targetOf(shop)
            // The normal lines, and the others that were ticked. When none is left, even a single one can come back.
            val canChoose = target != null && (lines.isEmpty() || shop.lines.count { it.doubt == null } + lines.count { it.doubt != null } > 1)
            TargetRow(
                shop.name.ifEmpty { "?" }, subtitle, target, none, choices.getValue(shop.kind), nameOf, { onNew(shop) },
                onLines = { onLines(shop) }.takeIf { canChoose },
            ) { onChoose(shop, it) }
        }
        ShowMore(shops.size, shown) { shown += MORE_SHOWN }
    }
}

@Composable
private fun LinesDialog(
    title: String,
    lines: List<StatementLine>,
    categories: List<Category>,
    nameOf: (Category) -> String,
    isTaken: (StatementLine) -> Boolean,
    onTick: (StatementLine, Boolean) -> Unit,
    note: String?,
    onDismiss: () -> Unit,
) {
    val byId = remember(categories) { categories.associateBy { it.id } }
    FormDialog(title, stringResource(Res.string.ok), onDismiss, onConfirm = onDismiss, dismiss = null, scrolls = false) {
        LazyColumn {
            if (note != null) item { Note(note) }
            if (lines.size > 1) {
                item {
                    CheckRow(stringResource(Res.string.select_all), lines.all(isTaken)) { on -> lines.forEach { onTick(it, on) } }
                    Divider()
                }
            }
            itemsIndexed(lines, key = { _, line -> line.index }) { i, line ->
                if (i > 0) Divider()
                val twin = line.twin?.let {
                    // A recurring entry can have another amount than what was charged.
                    val other = if (it.splitId == null && it.amountCents != line.row.cents) " · " + money(it.amountCents) else ""
                    stringResource(Res.string.statement_twin, it.description.ifBlank { byId[it.categoryId]?.let(nameOf).orEmpty() }, formatDate(it.date)) + other
                }
                CheckRow(line.name.ifEmpty { "?" }, isTaken(line), listOfNotNull("${formatDate(line.row.date)} · ${money(line.row.cents)}", twin).joinToString("\n")) { onTick(line, it) }
            }
        }
    }
}

/** Says whether the lines and the balances of a statement go together. */
@Composable
private fun BalanceCheck(offBy: Long?) {
    Spacer(Modifier.height(8.dp))
    when (offBy) {
        0L -> Note(stringResource(Res.string.statement_adds_up))
        null -> Note(stringResource(Res.string.statement_no_balances))
        else -> Text(
            stringResource(Res.string.statement_off_by, money(abs(offBy))),
            style = MaterialTheme.typography.bodySmall.merge(Tabular),
            color = LocalStatusColors.current.warning,
        )
    }
}

/** The screen of an import: it keeps a copy of everything first, so that the import can be undone. */
@Composable
private fun ImportForm(
    repository: ExpenserRepository,
    canImport: Boolean,
    onDone: () -> Unit,
    /** Null while nothing was chosen. */
    onUnsaved: (() -> Unit)?,
    onImported: (Int) -> Unit,
    plan: suspend () -> ImportPlan.Result,
    content: @Composable ColumnScope.() -> Unit,
) {
    val files = rememberFileAccess()
    val saver = rememberSaver(showsProgress = true)

    fun import() = saver.save(failed = Res.string.import_failed) {
        val result = plan()
        // With nothing to add, the copy from before the last import is worth keeping.
        val known = repository.entryIds()
        val added = if (result.entries.all { it.id in known }) 0 else {
            files.writePrivate(BEFORE_RESTORE) { BackupFile.write(repository, it) }
            try {
                repository.importEntries(result.newCategories, result.entries)
            } catch (e: CancellationException) {
                // The screen was closed. The entries can be there all the same.
                throw e
            } catch (e: Exception) {
                // Nothing was changed, so there is nothing to undo.
                files.deletePrivate(BEFORE_RESTORE)
                throw e
            }
        }
        onImported(added)
        onDone()
    }

    FormScreen(
        title = stringResource(Res.string.import_title),
        onClose = onDone,
        canSave = canImport,
        saver = saver,
        onSave = ::import,
        saveLabel = stringResource(Res.string.import_button),
        onUnsaved = onUnsaved.takeIf { !saver.busy },
        content = content,
    )
}

@Composable
private fun countAndTotal(rows: List<ImportRow>): String =
    "${pluralStringResource(Res.plurals.entries_count, rows.size, rows.size.toString())} · ${money(rows.sumOf { it.cents })}"

@Composable
private fun Totals(rows: List<ImportRow>) {
    SectionTitle(pluralStringResource(Res.plurals.entries_count, rows.size, rows.size.toString()))
    if (rows.isNotEmpty()) {
        TotalLine(stringResource(Res.string.from_date), formatDate(rows.minOf { it.date }))
        TotalLine(stringResource(Res.string.to_date), formatDate(rows.maxOf { it.date }))
    }
    Kind.entries.forEach { kind ->
        val total = rows.filter { it.kind == kind }.sumOf { it.cents }
        if (total > 0) TotalLine(stringResource(if (kind == Kind.EXPENSE) Res.string.expenses else Res.string.income), money(total))
    }
}

@Composable
private fun DateOrder(file: ImportFile, dayFirst: Boolean, onChange: (Boolean) -> Unit) {
    if (!file.isDateUnclear) return
    Spacer(Modifier.height(12.dp))
    Choice(listOf(true to Res.string.import_day_first, false to Res.string.import_month_first), dayFirst, onSelect = onChange)
    Spacer(Modifier.height(8.dp))
    Note(stringResource(Res.string.import_date_note))
}

@Composable
private fun LeftOutLines(count: Int) {
    if (count <= 0) return
    Spacer(Modifier.height(8.dp))
    Note(stringResource(Res.string.import_skipped, count.toString()))
}

/** Something from the file, and the category it goes to. [emptyLabel] is for the choice of no category. */
@Composable
private fun TargetRow(
    title: String,
    subtitle: String,
    target: Category?,
    emptyLabel: String,
    choices: List<Category>,
    nameOf: (Category) -> String,
    onNew: (() -> Unit)? = null,
    /** To leave out some of its lines. */
    onLines: (() -> Unit)? = null,
    onChoose: (String?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    NavRow(
        title,
        subtitle = subtitle,
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (target != null) {
                    CategoryBadge(target, size = 28.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(target?.let(nameOf) ?: emptyLabel, Modifier.widthIn(max = 132.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Rounded.ArrowDropDown, null)
                if (open) CategoryMenu(true, { open = false }, emptyLabel, choices, onNew, onLines, onChoose)
            }
        },
    ) { open = true }
}
