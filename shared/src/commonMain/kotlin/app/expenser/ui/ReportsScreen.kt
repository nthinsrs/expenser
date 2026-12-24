package app.expenser.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.expenser.data.ExpenserRepository
import app.expenser.data.FileOut
import app.expenser.data.writeAll
import app.expenser.domain.Category
import app.expenser.domain.Csv
import app.expenser.domain.Headline
import app.expenser.domain.Money
import app.expenser.domain.MonthBudgets
import app.expenser.domain.MonthKey
import app.expenser.domain.Report
import app.expenser.domain.ReportPdf
import app.expenser.domain.ReportPhoto
import app.expenser.domain.ReportStrings
import app.expenser.resources.Res
import app.expenser.resources.amount
import app.expenser.resources.budget
import app.expenser.resources.by_category
import app.expenser.resources.by_month
import app.expenser.resources.category
import app.expenser.resources.created_on
import app.expenser.resources.date
import app.expenser.resources.description
import app.expenser.resources.entries
import app.expenser.resources.entries_count
import app.expenser.resources.from_date
import app.expenser.resources.include_photos
import app.expenser.resources.income
import app.expenser.resources.left
import app.expenser.resources.list_every_entry
import app.expenser.resources.months
import app.expenser.resources.next
import app.expenser.resources.page_of
import app.expenser.resources.percent
import app.expenser.resources.previous
import app.expenser.resources.receipts
import app.expenser.resources.report_custom
import app.expenser.resources.report_empty
import app.expenser.resources.report_failed
import app.expenser.resources.report_month
import app.expenser.resources.report_saved
import app.expenser.resources.report_year
import app.expenser.resources.reports
import app.expenser.resources.save_csv
import app.expenser.resources.save_pdf
import app.expenser.resources.spent
import app.expenser.resources.to_date
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringArrayResource
import org.jetbrains.compose.resources.stringResource

/** Enough to read a receipt at a quarter of a page. */
private const val PHOTO_EDGE = 1400

private enum class Span(val label: StringResource) {
    MONTH(Res.string.report_month), YEAR(Res.string.report_year), DATES(Res.string.report_custom)
}

@Composable
fun ReportsScreen(repository: ExpenserRepository, initialMonth: MonthKey, onBack: () -> Unit, initialTagId: String? = null) {
    val everything by repository.allEntries.collectAsState(initial = null)
    val tags by repository.tags.collectAsState(initial = emptyList())
    var tagId by rememberSaveable { mutableStateOf(initialTagId) }
    val all = remember(everything, tagId) { everything?.filter { tagId == null || tagId in it.tagIds } }
    val categories by repository.categories.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val files = rememberFileAccess()

    var span by rememberSaveable { mutableStateOf(if (initialTagId == null) Span.MONTH else Span.DATES) }
    var month by rememberOnScreen("month") { mutableStateOf(initialMonth) }
    var year by rememberSaveable { mutableStateOf(initialMonth.year) }
    var from by rememberOnScreen("from") { mutableStateOf(initialMonth.firstDay) }
    var to by rememberOnScreen("to") { mutableStateOf(maxOf(initialMonth.firstDay, minOf(initialMonth.lastDay, today()))) }
    var hasDates by rememberOnScreen("hasDates") { mutableStateOf(initialTagId == null) }
    var listEntries by rememberSaveable { mutableStateOf(true) }
    var includePhotos by rememberSaveable { mutableStateOf(false) }
    val withPhotos by repository.entriesWithReceipts.collectAsState(initial = emptySet())
    var busy by remember { mutableStateOf(false) }

    // Everything with the tag, from the first entry to the last.
    LaunchedEffect(all != null) {
        if (!hasDates && !all.isNullOrEmpty()) {
            from = all.minOf { it.date }
            to = all.maxOf { it.date }
            hasDates = true
        }
    }

    val (first, last) = when (span) {
        Span.MONTH -> month.firstDay to month.lastDay
        Span.YEAR -> LocalDate(year, 1, 1) to LocalDate(year, 12, 31)
        Span.DATES -> from to to
    }
    val monthBudgets by remember(month) { repository.budgets(month) }.collectAsState(initial = MonthBudgets.NONE)
    // A budget is for all spending, so it says nothing about the part with one tag.
    val budgets = if (tagId == null) monthBudgets else MonthBudgets.NONE
    val report = remember(all, categories, first, last, budgets) { all?.let { Report.of(categories, it, first, last, budgets) } }
    val periodTitle = when (span) {
        Span.MONTH -> monthTitle(month)
        Span.YEAR -> year.toString()
        Span.DATES -> formatPeriod(first, last)
    }
    val tagName = tags.firstOrNull { it.id == tagId }?.name
    val fileName = "expenser-" + tagName?.let { name -> name.map { if (it.isLetterOrDigit()) it else '-' }.joinToString("") + "-" }.orEmpty() + when (span) {
        Span.MONTH -> first.toString().take(7)
        Span.YEAR -> year.toString()
        Span.DATES -> "${first}_$last"
    }
    val nameOf = categoryNameResolver()
    val strings = reportStrings(tagName ?: periodTitle, periodTitle.takeIf { tagName != null }, nameOf)

    /** The photos of the report's entries, oldest first. */
    suspend fun photos(report: Report): List<ReportPhoto> {
        val ids = repository.receiptsByEntry()
        return report.entries.flatMap { e ->
            ids[e.id].orEmpty().mapNotNull { id ->
                val (w, h) = repository.receiptData(id)?.let { runCatching { ReceiptDecoder.size(it) }.getOrNull() } ?: return@mapNotNull null
                ReportPhoto(e, w, h) { ReceiptDecoder.toJpeg(checkNotNull(repository.readReceipt(id)), PHOTO_EDGE) }
            }
        }
    }

    fun save(extension: String, mimeType: String, write: suspend (FileOut) -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            val result = try {
                files.save("$fileName.$extension", mimeType, write = write)
            } finally {
                busy = false
            }
            if (result != SaveResult.CANCELLED) {
                snackbar.showSnackbar(getString(if (result == SaveResult.SAVED) Res.string.report_saved else Res.string.report_failed))
            }
        }
    }

    ListScreen(stringResource(Res.string.reports), onBack, snackbar = snackbar) {
        item("period") {
            SectionCard {
                Choice(Span.entries.map { it to it.label }, span) { span = it }
                Spacer(Modifier.height(12.dp))
                when (span) {
                    Span.MONTH -> Stepper(periodTitle, { month = month.plus(-1) }, { month = month.plus(1) })
                    Span.YEAR -> Stepper(periodTitle, { year-- }, { year++ })
                    Span.DATES -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        DateField(stringResource(Res.string.from_date), from, Modifier.weight(1f)) { from = it; if (to < it) to = it }
                        DateField(stringResource(Res.string.to_date), to, Modifier.weight(1f)) { to = it; if (from > it) from = it }
                    }
                }
                if (tags.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    TagFilterChip(tags, tagId) { tagId = it }
                }
            }
        }
        if (report != null) {
            item("preview") { Preview(report) }
            val rows = report.summary.expenseRows.filter { it.totalCents > 0 }
            if (rows.size > 1) {
                item("categories") {
                    SectionCard {
                        SectionTitle(stringResource(Res.string.by_category))
                        rows.forEachIndexed { i, row ->
                            if (i > 0) Divider()
                            CategoryRow(row, stringResource(Res.string.percent, row.percentOfMonth.toString()))
                        }
                    }
                }
            }
            item("save") {
                SectionCard {
                    val ready = report.entries.isNotEmpty() && !busy
                    SwitchRow(stringResource(Res.string.list_every_entry), listEntries) { listEntries = it }
                    val photoCount = report.entries.count { it.id in withPhotos }
                    if (photoCount > 0) {
                        Divider()
                        SwitchRow(stringResource(Res.string.include_photos), includePhotos) { includePhotos = it }
                    }
                    Spacer(Modifier.height(12.dp))
                    PrimaryButton(
                        stringResource(Res.string.save_pdf),
                        enabled = ready,
                        onClick = {
                            save("pdf", "application/pdf") { out ->
                                val photos = if (includePhotos) photos(report) else emptyList()
                                ReportPdf.write(report, categories, strings, listEntries, photos) { out.writeAll(it) }
                            }
                        },
                    )
                    Spacer(Modifier.height(8.dp))
                    SecondaryButton(
                        stringResource(Res.string.save_csv),
                        enabled = ready,
                        // The byte order mark helps Excel read accents correctly.
                        onClick = { save("csv", "text/csv") { it.writeAll(("\uFEFF" + Csv.export(report.entries, categories, tags, nameOf)).encodeToByteArray()) } },
                    )
                    BusyLine(busy)
                }
            }
        }
    }
}

@Composable
private fun Stepper(title: String, onPrevious: () -> Unit, onNext: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onPrevious) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(Res.string.previous)) }
        Box(Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, Alignment.Center) { FitText(title, MaterialTheme.typography.titleLarge) }
        IconButton(onClick = onNext) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, stringResource(Res.string.next)) }
    }
}

@Composable
private fun Preview(report: Report) {
    SectionCard {
        if (report.entries.isEmpty()) {
            EmptyText(stringResource(Res.string.report_empty))
            return@SectionCard
        }
        val headline = report.summary.headline
        if (headline is Headline.WithIncome) {
            TotalLine(stringResource(Res.string.income), money(headline.incomeCents))
            TotalLine(stringResource(Res.string.spent), money(headline.spentCents))
            TotalLine(stringResource(Res.string.left), money(headline.leftCents))
        } else {
            TotalLine(stringResource(Res.string.spent), money(headline.spentCents))
        }
        Spacer(Modifier.height(8.dp))
        Note(pluralStringResource(Res.plurals.entries_count, report.entries.size, report.entries.size.toString()))
    }
}

@Composable
private fun reportStrings(title: String, period: String?, nameOf: (Category) -> String): ReportStrings {
    val language = currentLanguage()
    val months = stringArrayResource(Res.array.months)
    val page = stringResource(Res.string.page_of, "{page}", "{count}")
    return ReportStrings(
        title = title,
        subtitle = listOfNotNull(period, stringResource(Res.string.created_on, formatDate(today()))).joinToString(" · "),
        income = stringResource(Res.string.income),
        spent = stringResource(Res.string.spent),
        left = stringResource(Res.string.left),
        byCategory = stringResource(Res.string.by_category),
        byMonth = stringResource(Res.string.by_month),
        entries = stringResource(Res.string.entries),
        receipts = stringResource(Res.string.receipts),
        budget = stringResource(Res.string.budget),
        date = stringResource(Res.string.date),
        category = stringResource(Res.string.category),
        description = stringResource(Res.string.description),
        amount = stringResource(Res.string.amount),
        page = { n, count -> page.replace("{page}", n.toString()).replace("{count}", count.toString()) },
        month = { m -> months.getOrElse(m.month - 1) { "" }.replaceFirstChar { it.uppercase() } + " " + m.year },
        money = { Money.format(it, language) },
        percent = { if (language == "fr") "$it %" else "$it%" },
        nameOf = nameOf,
    )
}
