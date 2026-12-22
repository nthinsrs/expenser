package app.expenser.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.expenser.data.BackupAdvice
import app.expenser.data.ExpenserRepository
import app.expenser.domain.BudgetStatus
import app.expenser.domain.CategoryTotal
import app.expenser.domain.Headline
import app.expenser.domain.MonthAggregator
import app.expenser.domain.MonthKey
import app.expenser.domain.MonthSummary
import app.expenser.domain.Tone
import app.expenser.domain.UpdateInfo
import app.expenser.resources.Res
import app.expenser.resources.add_entry
import app.expenser.resources.advice_auto_failed
import app.expenser.resources.advice_never
import app.expenser.resources.advice_old
import app.expenser.resources.advice_restore
import app.expenser.resources.all_entries
import app.expenser.resources.by_category
import app.expenser.resources.income
import app.expenser.resources.income_sources
import app.expenser.resources.left
import app.expenser.resources.next_month
import app.expenser.resources.no_expenses_body
import app.expenser.resources.no_expenses_title
import app.expenser.resources.overall_budget
import app.expenser.resources.percent_of_month
import app.expenser.resources.previous_month
import app.expenser.resources.restore_confirm
import app.expenser.resources.settings
import app.expenser.resources.spent_this_month
import app.expenser.resources.trends
import app.expenser.resources.update_banner
import app.expenser.resources.update_download
import app.expenser.resources.update_later
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

private const val PAGE_COUNT = 1200
private const val PAGE_ORIGIN = 600

@Composable
fun MonthScreen(
    repository: ExpenserRepository,
    month: MonthKey,
    onMonthChange: (MonthKey) -> Unit,
    onAdd: () -> Unit,
    onOpenCategory: (String) -> Unit,
    onSearch: () -> Unit = {},
    onTrends: () -> Unit = {},
    onSettings: () -> Unit = {},
    onBackups: () -> Unit = {},
    update: UpdateInfo? = null,
    onDismissUpdate: () -> Unit = {},
    advice: BackupAdvice? = null,
    onDismissAdvice: () -> Unit = {},
) {
    val anchor = remember { MonthKey.of(today()) }
    val pager = rememberPagerState(initialPage = PAGE_ORIGIN + anchor.monthsUntil(month)) { PAGE_COUNT }
    val scope = rememberCoroutineScope()
    LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage }.collect { onMonthChange(anchor.plus(it - PAGE_ORIGIN)) }
    }
    val shown = anchor.plus(pager.currentPage - PAGE_ORIGIN)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        floatingActionButton = {
            LargeFloatingActionButton(
                onClick = onAdd,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(32.dp),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = stringResource(Res.string.add_entry), modifier = Modifier.size(36.dp))
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
            MonthSwitcher(
                month = shown,
                isCurrent = shown == anchor,
                onPrevious = { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } },
                onNext = { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
                onToday = { scope.launch { pager.animateScrollToPage(PAGE_ORIGIN) } },
                onSearch = onSearch,
                onSettings = onSettings,
            )
            val uriHandler = LocalUriHandler.current
            if (update != null) {
                Banner(
                    stringResource(Res.string.update_banner, update.version), onDismissUpdate, stringResource(Res.string.update_download),
                ) { uriHandler.openUri(if (isAndroid) update.apkUrl else update.msiUrl ?: update.apkUrl) }
            } else if (advice != null) {
                val text = when (advice) {
                    BackupAdvice.AUTO_FAILED -> Res.string.advice_auto_failed
                    BackupAdvice.OLD -> Res.string.advice_old
                    BackupAdvice.NEVER -> Res.string.advice_never
                    BackupAdvice.RESTORE -> Res.string.advice_restore
                }
                val action = if (advice == BackupAdvice.RESTORE) Res.string.restore_confirm else Res.string.settings
                Banner(stringResource(text), onDismissAdvice, stringResource(action), onBackups)
            }
            HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(), beyondViewportPageCount = 1) { page ->
                val pageMonth = anchor.plus(page - PAGE_ORIGIN)
                MonthPage(repository, pageMonth, padding.calculateBottomPadding(), onOpenCategory, onTrends)
            }
        }
    }
}

@Composable
private fun MonthSwitcher(
    month: MonthKey,
    isCurrent: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onToday: () -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onPrevious) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(Res.string.previous_month))
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            TextButton(onClick = onToday, enabled = !isCurrent) {
                Text(
                    monthTitle(month),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }
        }
        IconButton(onClick = onNext) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, stringResource(Res.string.next_month))
        }
        IconButton(onClick = onSearch) { Icon(Icons.Rounded.Search, stringResource(Res.string.all_entries)) }
        IconButton(onClick = onSettings) { Icon(Icons.Rounded.Settings, stringResource(Res.string.settings)) }
    }
}

@Composable
private fun MonthPage(
    repository: ExpenserRepository,
    month: MonthKey,
    bottomInset: androidx.compose.ui.unit.Dp,
    onOpenCategory: (String) -> Unit,
    onTrends: () -> Unit,
) {
    val categories by repository.categories.collectAsState(initial = emptyList())
    val overall by repository.settingFlow(ExpenserRepository.OVERALL_BUDGET_KEY).collectAsState(initial = null)
    val entriesFlow = remember(month) { repository.entriesForMonth(month) }
    val entries by entriesFlow.collectAsState(initial = null)
    val summary = remember(categories, entries) {
        entries?.let { MonthAggregator.summarize(categories, it) }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = bottomInset + 120.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (summary == null) return@LazyColumn
        item("hero") { HeroCard(summary, overall?.toLongOrNull()?.takeIf { it > 0 }, onTrends, Modifier.widthIn(max = 640.dp)) }
        val visibleRows = summary.expenseRows
        if (visibleRows.isNotEmpty()) {
            item("categories") {
                SectionCard(Modifier.widthIn(max = 640.dp)) {
                    SectionTitle(stringResource(Res.string.by_category))
                    visibleRows.forEachIndexed { i, row ->
                        if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        CategoryRow(row) { onOpenCategory(row.category.id) }
                    }
                }
            }
        }
        if (summary.incomeRows.isNotEmpty()) {
            item("income") {
                SectionCard(Modifier.widthIn(max = 640.dp)) {
                    SectionTitle(stringResource(Res.string.income_sources))
                    summary.incomeRows.forEachIndexed { i, row ->
                        if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        CategoryRow(row, showPercent = false) { onOpenCategory(row.category.id) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 8.dp),
    )
}

@Composable
private fun HeroCard(summary: MonthSummary, overallBudgetCents: Long?, onTrends: () -> Unit, modifier: Modifier = Modifier) {
    val slices = summary.expenseRows.filter { it.totalCents > 0 }
        .map { DonutSlice(it.category.id, it.totalCents, it.category.color) }
    SectionCard(modifier) {
        Box {
            Donut(
                slices = slices,
                modifier = Modifier.fillMaxWidth().height(248.dp).padding(vertical = 8.dp),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        stringResource(Res.string.spent_this_month),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(4.dp))
                    AnimatedAmount(summary.spentCents, MaterialTheme.typography.headlineLarge.merge(Tabular).copy(fontWeight = FontWeight.SemiBold))
                }
            }
            // The corner beside the ring is free on every screen width.
            FilledTonalIconButton(onClick = onTrends, modifier = Modifier.align(Alignment.TopEnd)) {
                Icon(Icons.Rounded.BarChart, stringResource(Res.string.trends))
            }
        }
        when (val h = summary.headline) {
            is Headline.SpentOnly -> if (h.spentCents == 0L) {
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(Res.string.no_expenses_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
                Text(
                    stringResource(Res.string.no_expenses_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
            }
            is Headline.WithIncome -> {
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatPill(
                        label = stringResource(Res.string.income),
                        amount = money(h.incomeCents),
                        color = LocalStatusColors.current.positive,
                        modifier = Modifier.weight(1f),
                    )
                    StatPill(
                        label = stringResource(Res.string.left),
                        amount = money(h.leftCents),
                        color = h.leftTone.color(MaterialTheme.colorScheme.onSurface),
                        modifier = Modifier.weight(1f),
                        emphasised = h.leftTone != Tone.NORMAL,
                    )
                }
            }
        }
        if (overallBudgetCents != null) {
            Spacer(Modifier.height(16.dp))
            Text(
                stringResource(Res.string.overall_budget),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            BudgetBar(BudgetStatus(summary.spentCents, overallBudgetCents))
        }
    }
}

@Composable
private fun StatPill(label: String, amount: String, color: Color, modifier: Modifier = Modifier, emphasised: Boolean = false) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = if (emphasised) color.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                amount,
                style = MaterialTheme.typography.titleLarge.merge(Tabular),
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Counts up to the new amount so changes read as movement, not a jump. */
@Composable
fun AnimatedAmount(cents: Long, style: androidx.compose.ui.text.TextStyle, color: Color = Color.Unspecified) {
    val animated by animateFloatAsState(cents.toFloat(), tween(700))
    val shown = if (animated == cents.toFloat()) cents else animated.toLong()
    Text(money(shown), style = style, color = color, maxLines = 1)
}

@Composable
private fun CategoryRow(row: CategoryTotal, showPercent: Boolean = true, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CategoryBadge(row.category)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    row.category.displayName(),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (showPercent) {
                    Text(
                        stringResource(Res.string.percent_of_month, row.percentOfMonth.toString()),
                        style = MaterialTheme.typography.bodySmall.merge(Tabular),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(money(row.totalCents), style = MaterialTheme.typography.titleMedium.merge(Tabular))
        }
        AnimatedVisibility(row.budget != null) {
            row.budget?.let { BudgetBar(it, Modifier.padding(start = 58.dp, top = 10.dp)) }
        }
    }
}


@Composable
private fun Banner(text: String, onDismiss: () -> Unit, action: String, onAction: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer,
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth(),
        ) {
            Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onDismiss) { Text(stringResource(Res.string.update_later)) }
                TextButton(onClick = onAction) { Text(action) }
            }
        }
    }
}
