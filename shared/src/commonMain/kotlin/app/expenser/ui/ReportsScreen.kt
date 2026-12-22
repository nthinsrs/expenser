package app.expenser.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.expenser.data.ExpenserRepository
import app.expenser.data.FileOut
import app.expenser.data.writeAll
import app.expenser.domain.Category
import app.expenser.domain.Csv
import app.expenser.domain.Headline
import app.expenser.domain.Money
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
import app.expenser.resources.date
import app.expenser.resources.description
import app.expenser.resources.entries
import app.expenser.resources.entries_count
import app.expenser.resources.from_date
import app.expenser.resources.income
import app.expenser.resources.include_photos
import app.expenser.resources.left
import app.expenser.resources.list_every_entry
import app.expenser.resources.months
import app.expenser.resources.next
import app.expenser.resources.page_of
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
fun ReportsScreen(repository: ExpenserRepository, initialMonth: MonthKey, onBack: () -> Unit) {
    val all by repository.allEntries.collectAsState(initial = null)
    val categories by repository.categories.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val files = rememberFileAccess()

    var span by rememberSaveable { mutableStateOf(Span.MONTH) }
    var month by remember { mutableStateOf(initialMonth) }
    var year by rememberSaveable { mutableStateOf(initialMonth.year) }
    var from by remember { mutableStateOf(initialMonth.firstDay) }
    var to by remember { mutableStateOf(maxOf(initialMonth.firstDay, minOf(initialMonth.lastDay, today()))) }
    var listEntries by rememberSaveable { mutableStateOf(true) }
    var includePhotos by rememberSaveable { mutableStateOf(false) }
    val withPhotos by repository.entriesWithReceipts.collectAsState(initial = emptySet())
    var busy by remember { mutableStateOf(false) }

    val (first, last) = when (span) {
        Span.MONTH -> month.firstDay to month.lastDay
        Span.YEAR -> LocalDate(year, 1, 1) to LocalDate(year, 12, 31)
        Span.DATES -> from to to
    }
    val report = remember(all, categories, first, last) { all?.let { Report.of(categories, it, first, last) } }
    val title = when (span) {
        Span.MONTH -> monthTitle(month)
        Span.YEAR -> year.toString()
        Span.DATES -> "${formatDate(first)} – ${formatDate(last)}"
    }
    val fileName = "expenser-" + when (span) {
        Span.MONTH -> first.toString().take(7)
        Span.YEAR -> year.toString()
        Span.DATES -> "${first}_$last"
    }
    val nameOf = categoryNameResolver()
    val strings = reportStrings(title, nameOf)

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
                files.save("$fileName.$extension", mimeType, write)
            } finally {
                busy = false
            }
            if (result != SaveResult.CANCELLED) {
                snackbar.showSnackbar(getString(if (result == SaveResult.SAVED) Res.string.report_saved else Res.string.report_failed))
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = { BackTopBar(stringResource(Res.string.reports), onBack) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp, padding.calculateTopPadding() + 4.dp, 16.dp, padding.calculateBottomPadding() + 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item("period") {
                SectionCard(Modifier.widthIn(max = 640.dp)) {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        Span.entries.forEachIndexed { i, s ->
                            SegmentedButton(
                                selected = span == s,
                                onClick = { span = s },
                                shape = SegmentedButtonDefaults.itemShape(i, Span.entries.size),
                            ) { Text(stringResource(s.label), maxLines = 1) }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    when (span) {
                        Span.MONTH -> Stepper(title, { month = month.plus(-1) }, { month = month.plus(1) })
                        Span.YEAR -> Stepper(title, { year-- }, { year++ })
                        Span.DATES -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            DateField(stringResource(Res.string.from_date), from, Modifier.weight(1f)) { from = it; if (to < it) to = it }
                            DateField(stringResource(Res.string.to_date), to, Modifier.weight(1f)) { to = it; if (from > it) from = it }
                        }
                    }
                }
            }
            if (report != null) {
                item("preview") { Preview(report) }
                item("save") {
                    SectionCard(Modifier.widthIn(max = 640.dp)) {
                        val ready = report.entries.isNotEmpty() && !busy
                        Row(
                            Modifier.fillMaxWidth().clickable { listEntries = !listEntries }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(stringResource(Res.string.list_every_entry), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            Switch(checked = listEntries, onCheckedChange = null)
                        }
                        val photoCount = report.entries.count { it.id in withPhotos }
                        if (photoCount > 0) {
                            Row(
                                Modifier.fillMaxWidth().clickable { includePhotos = !includePhotos }.padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(stringResource(Res.string.include_photos), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                Switch(checked = includePhotos, onCheckedChange = null)
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        Button(
                            onClick = {
                                save("pdf", "application/pdf") { out ->
                                    val photos = if (includePhotos) photos(report) else emptyList()
                                    ReportPdf.write(report, categories, strings, listEntries, photos) { out.writeAll(it) }
                                }
                            },
                            enabled = ready,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                        ) { Text(stringResource(Res.string.save_pdf)) }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            // The byte order mark helps Excel read accents correctly.
                            onClick = { save("csv", "text/csv") { it.writeAll(("\uFEFF" + Csv.export(report.entries, categories, nameOf)).encodeToByteArray()) } },
                            enabled = ready,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                        ) { Text(stringResource(Res.string.save_csv)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Stepper(title: String, onPrevious: () -> Unit, onNext: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onPrevious) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(Res.string.previous)) }
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, maxLines = 1, modifier = Modifier.weight(1f))
        IconButton(onClick = onNext) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, stringResource(Res.string.next)) }
    }
}

@Composable
private fun Preview(report: Report) {
    SectionCard(Modifier.widthIn(max = 640.dp)) {
        if (report.entries.isEmpty()) {
            Text(stringResource(Res.string.report_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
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
        Text(
            pluralStringResource(Res.plurals.entries_count, report.entries.size, report.entries.size.toString()),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TotalLine(label: String, amount: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(amount, style = MaterialTheme.typography.titleMedium.merge(Tabular), modifier = Modifier.align(Alignment.CenterEnd))
    }
}

@Composable
private fun reportStrings(title: String, nameOf: (Category) -> String): ReportStrings {
    val language = currentLanguage()
    val months = stringArrayResource(Res.array.months)
    val page = stringResource(Res.string.page_of, "{page}", "{count}")
    return ReportStrings(
        title = title,
        createdOn = formatDate(today()),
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
