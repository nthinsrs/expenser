package app.expenser.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.expenser.data.ExpenserRepository
import app.expenser.domain.CategoryChange
import app.expenser.domain.Kind
import app.expenser.domain.Money
import app.expenser.domain.MonthAggregator
import app.expenser.domain.MonthKey
import app.expenser.domain.MonthTotal
import app.expenser.domain.Trends
import app.expenser.resources.Res
import app.expenser.resources.amount_before
import app.expenser.resources.average_full_months
import app.expenser.resources.compared_same_days
import app.expenser.resources.compared_with
import app.expenser.resources.months_12
import app.expenser.resources.months_6
import app.expenser.resources.months_short
import app.expenser.resources.no_expenses_period
import app.expenser.resources.reports
import app.expenser.resources.spent_in
import app.expenser.resources.spent_so_far
import app.expenser.resources.trends
import app.expenser.resources.what_changed
import kotlin.math.abs
import org.jetbrains.compose.resources.stringArrayResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun TrendsScreen(
    repository: ExpenserRepository,
    onBack: () -> Unit,
    onReports: () -> Unit,
    onOpenCategory: (String, MonthKey) -> Unit,
) {
    val all by repository.allEntries.collectAsState(initial = null)
    val categories by repository.categories.collectAsState(initial = emptyList())
    var count by rememberSaveable { mutableStateOf(6) }
    var rootId by rememberSaveable { mutableStateOf<String?>(null) }
    // Months back from the current one, so it can be saved as a plain number.
    var monthsBack by rememberSaveable { mutableStateOf(0) }

    val today = today()
    val thisMonth = MonthKey.of(today)
    val selected = thisMonth.plus(-monthsBack)
    val entries = remember(all, categories, rootId) {
        val byId = categories.associateBy { it.id }
        all?.filter { it.kind == Kind.EXPENSE && (rootId == null || MonthAggregator.rootId(it.categoryId, byId) == rootId) }
    }
    val months = remember(entries, count, thisMonth) { Trends.months(entries.orEmpty(), thisMonth, count) }
    val average = remember(months, all) { Trends.averageSpent(months, all?.minOfOrNull { it.date }, today) }
    val comparison = remember(entries, categories, selected) { Trends.changes(categories, entries.orEmpty(), selected, today) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            BackTopBar(stringResource(Res.string.trends), onBack) {
                IconButton(onClick = onReports) { Icon(Icons.Rounded.Description, stringResource(Res.string.reports)) }
            }
        },
    ) { padding ->
        if (entries == null) return@Scaffold
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp, padding.calculateTopPadding() + 4.dp, 16.dp, padding.calculateBottomPadding() + 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item("filters") {
                Row(
                    Modifier.widthIn(max = 640.dp).fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(6 to Res.string.months_6, 12 to Res.string.months_12).forEach { (n, label) ->
                        FilterChip(
                            selected = count == n,
                            onClick = {
                                count = n
                                monthsBack = minOf(monthsBack, n - 1)
                            },
                            label = { Text(stringResource(label)) },
                        )
                    }
                    CategoryFilterChip(categories.filter { it.kind == Kind.EXPENSE }, rootId) { rootId = it }
                }
            }
            item("chart") {
                SectionCard(Modifier.widthIn(max = 640.dp)) {
                    Text(
                        stringResource(if (monthsBack == 0) Res.string.spent_so_far else Res.string.spent_in, monthInText(selected)),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    AnimatedAmount(
                        months.first { it.month == selected }.spentCents,
                        MaterialTheme.typography.headlineMedium.merge(Tabular).copy(fontWeight = FontWeight.SemiBold),
                    )
                    Spacer(Modifier.height(16.dp))
                    MonthBars(months, average, selected, onSelect = { monthsBack = it.monthsUntil(thisMonth) })
                    if (average != null) {
                        Spacer(Modifier.height(12.dp))
                        AverageKey(stringResource(Res.string.average_full_months, money(average)))
                    }
                }
            }
            item("changes") {
                SectionCard(Modifier.widthIn(max = 640.dp)) {
                    Text(stringResource(Res.string.what_changed), style = MaterialTheme.typography.titleMedium)
                    val wholeMonth = comparison.previous.endInclusive == selected.plus(-1).lastDay
                    Text(
                        stringResource(if (wholeMonth) Res.string.compared_with else Res.string.compared_same_days, monthInText(selected.plus(-1))),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    if (comparison.changes.isEmpty()) {
                        Text(
                            stringResource(Res.string.no_expenses_period),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    }
                    comparison.changes.forEachIndexed { i, change ->
                        if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        ChangeRow(change) { onOpenCategory(change.category.id, selected) }
                    }
                }
            }
        }
    }
}

/** "November 2026" inside a sentence: French keeps month names in lower case. */
@Composable
private fun monthInText(month: MonthKey): String =
    monthTitle(month).let { if (currentLanguage() == "fr") it.replaceFirstChar(Char::lowercase) else it }

@Composable
private fun ChangeRow(change: CategoryChange, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryBadge(change.category, size = 40.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(change.category.displayName(), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(Res.string.amount_before, money(change.previousCents)),
                style = MaterialTheme.typography.bodySmall.merge(Tabular),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(money(change.currentCents), style = MaterialTheme.typography.titleMedium.merge(Tabular))
            val difference = change.differenceCents
            if (difference != 0L) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // The sign says the same as the arrow, so the arrow needs no description.
                    Icon(
                        if (difference > 0) Icons.AutoMirrored.Rounded.TrendingUp else Icons.AutoMirrored.Rounded.TrendingDown,
                        null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        (if (difference > 0) "+" else Money.MINUS.toString()) + money(abs(difference)),
                        style = MaterialTheme.typography.bodySmall.merge(Tabular),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private val AVERAGE_DASH = floatArrayOf(6f, 4f)

@Composable
private fun AverageKey(text: String) {
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.width(22.dp).height(8.dp)) {
            val dash = PathEffect.dashPathEffect(AVERAGE_DASH.map { it.dp.toPx() }.toFloatArray())
            drawLine(ink, Offset(0f, center.y), Offset(size.width, center.y), 1.5.dp.toPx(), pathEffect = dash)
        }
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodySmall.merge(Tabular), color = ink)
    }
}

/** One bar per month. Tapping anywhere in a month's column selects it. */
@Composable
private fun MonthBars(months: List<MonthTotal>, averageCents: Long?, selected: MonthKey, onSelect: (MonthKey) -> Unit) {
    val steps = remember(months) { Trends.axisSteps(maxOf(months.maxOf { it.spentCents }, averageCents ?: 0)) }
    val top = steps.last()
    val measurer = rememberTextMeasurer()
    val axisStyle = MaterialTheme.typography.labelSmall.merge(Tabular).copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val axisLabels = steps.map { moneyCompact(it) }
    val measured = remember(axisLabels, axisStyle) { axisLabels.map { measurer.measure(it, axisStyle) } }
    val axisWidth = with(LocalDensity.current) { measured.maxOf { it.size.width }.toDp() } + 8.dp
    // Room for half a label above the top line and below the bottom one.
    val inset = with(LocalDensity.current) { (measured.first().size.height / 2f).toDp() }
    val names = stringArrayResource(Res.array.months_short)
    val grid = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val accent = MaterialTheme.colorScheme.primary

    Column {
        Box(Modifier.fillMaxWidth().height(180.dp).padding(vertical = inset)) {
            Canvas(Modifier.fillMaxSize()) {
                val x = axisWidth.toPx()
                steps.forEachIndexed { i, step ->
                    val y = size.height * (1f - step.toFloat() / top)
                    drawLine(grid, Offset(x, y), Offset(size.width, y), 1.dp.toPx())
                    val label = measured[i]
                    drawText(label, topLeft = Offset(x - 8.dp.toPx() - label.size.width, y - label.size.height / 2f))
                }
            }
            Row(Modifier.fillMaxSize().padding(start = axisWidth)) {
                months.forEach { m ->
                    val isSelected = m.month == selected
                    val fraction by animateFloatAsState(m.spentCents.toFloat() / top, tween(600, easing = FastOutSlowInEasing))
                    val description = monthTitle(m.month) + ", " + money(m.spentCents)
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(MaterialTheme.shapes.extraSmall)
                            .selectable(
                                selected = isSelected,
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Tab,
                                onClick = { onSelect(m.month) },
                            )
                            .semantics { contentDescription = description },
                    ) {
                        Canvas(Modifier.fillMaxSize()) {
                            if (m.spentCents == 0L) return@Canvas
                            val w = minOf(size.width * 0.6f, 24.dp.toPx())
                            val h = maxOf(size.height * fraction, 2.dp.toPx())
                            val round = CornerRadius(minOf(4.dp.toPx(), h))
                            val bar = RoundRect(
                                left = (size.width - w) / 2, top = size.height - h, right = (size.width + w) / 2, bottom = size.height,
                                topLeftCornerRadius = round, topRightCornerRadius = round,
                            )
                            drawPath(Path().apply { addRoundRect(bar) }, if (isSelected) accent else accent.copy(alpha = 0.38f))
                        }
                    }
                }
            }
            if (averageCents != null) {
                Canvas(Modifier.fillMaxSize()) {
                    val y = size.height * (1f - averageCents.toFloat() / top)
                    val dash = PathEffect.dashPathEffect(AVERAGE_DASH.map { it.dp.toPx() }.toFloatArray())
                    drawLine(ink, Offset(axisWidth.toPx(), y), Offset(size.width, y), 1.5.dp.toPx(), pathEffect = dash)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = axisWidth)) {
            months.forEach { m ->
                val name = names.getOrElse(m.month.month - 1) { "" }
                Text(
                    // Twelve names do not fit side by side on a phone.
                    if (months.size > 6) name.take(1).uppercase() else name,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (m.month == selected) MaterialTheme.colorScheme.onSurface else ink,
                    fontWeight = if (m.month == selected) FontWeight.Bold else null,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
