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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.expenser.data.BackupAdvice
import app.expenser.data.ExpenserRepository
import app.expenser.domain.BudgetStatus
import app.expenser.domain.CategoryTotal
import app.expenser.domain.Favourite
import app.expenser.domain.Forecast
import app.expenser.domain.Headline
import app.expenser.domain.MonthAggregator
import app.expenser.domain.MonthKey
import app.expenser.domain.MonthSummary
import app.expenser.domain.Tone
import app.expenser.resources.Res
import app.expenser.resources.add_entry
import app.expenser.resources.advice_auto_failed
import app.expenser.resources.advice_never
import app.expenser.resources.advice_old
import app.expenser.resources.all_entries
import app.expenser.resources.budgets
import app.expenser.resources.by_category
import app.expenser.resources.income
import app.expenser.resources.income_sources
import app.expenser.resources.left
import app.expenser.resources.months_short
import app.expenser.resources.next_month
import app.expenser.resources.next_year
import app.expenser.resources.no_entries
import app.expenser.resources.no_expenses_body
import app.expenser.resources.no_expenses_title
import app.expenser.resources.overall_budget
import app.expenser.resources.percent
import app.expenser.resources.period_month
import app.expenser.resources.pick_month
import app.expenser.resources.previous_month
import app.expenser.resources.previous_year
import app.expenser.resources.settings
import app.expenser.resources.spent
import app.expenser.resources.trends
import app.expenser.resources.update_later
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.datetime.plus
import org.jetbrains.compose.resources.stringArrayResource
import org.jetbrains.compose.resources.stringResource

/** The month of the first page, and how many there are: up to the year 2099. */
private val FIRST_MONTH = MonthKey(1970, 1)
private const val PAGE_COUNT = 130 * 12

@Composable
fun MonthScreen(
    repository: ExpenserRepository,
    month: MonthKey,
    onMonthChange: (MonthKey) -> Unit,
    onAdd: () -> Unit,
    onOpenCategory: (String) -> Unit,
    onOpenGoal: (String) -> Unit = {},
    onAddFavourite: (Favourite) -> Unit = {},
    onChangeFavourite: (Favourite) -> Unit = {},
    onMoveFavourite: (Favourite) -> Unit = {},
    onRemoveFavourite: (Favourite) -> Unit = {},
    onSearch: () -> Unit = {},
    /** All entries of the month on screen. */
    onOpenMonth: () -> Unit = {},
    onTrends: () -> Unit = {},
    onBudgets: () -> Unit = {},
    onSettings: () -> Unit = {},
    onBackups: () -> Unit = {},
    updates: UpdateControl? = null,
    advice: BackupAdvice? = null,
    onDismissAdvice: () -> Unit = {},
) {
    val current = MonthKey.of(LocalDay.current)
    val pager = rememberPagerState(initialPage = FIRST_MONTH.monthsUntil(month)) { PAGE_COUNT }
    val scope = rememberCoroutineScope()
    LaunchedEffect(pager) {
        // The first one is where it was left, which may no longer be the month to show.
        snapshotFlow { pager.currentPage }.drop(1).collect { onMonthChange(FIRST_MONTH.plus(it)) }
    }
    // The month is changed from outside when a new one begins, or after a long time away.
    LaunchedEffect(month) {
        val page = FIRST_MONTH.monthsUntil(month)
        if (page != pager.currentPage && !pager.isScrollInProgress) pager.scrollToPage(page)
    }
    val shown = FIRST_MONTH.plus(pager.currentPage)

    Scaffold(
        Modifier.screenName(monthTitle(shown)),
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = screenInsets,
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
        val direction = LocalLayoutDirection.current
        // The list runs on behind the navigation bar, so the bottom is left to each page.
        Column(
            Modifier.fillMaxSize().padding(
                start = padding.calculateStartPadding(direction), top = padding.calculateTopPadding(), end = padding.calculateEndPadding(direction),
            ),
        ) {
            MonthSwitcher(
                month = shown,
                current = current,
                onPrevious = { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } },
                onNext = { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
                onPick = { scope.launch { pager.animateScrollToPage(FIRST_MONTH.monthsUntil(it)) } },
                onSearch = onSearch,
                onSettings = onSettings,
            )
            if (updates?.hasNews == true) {
                UpdateBanner(updates)
            } else if (advice != null) {
                val text = when (advice) {
                    BackupAdvice.AUTO_FAILED -> Res.string.advice_auto_failed
                    BackupAdvice.OLD -> Res.string.advice_old
                    BackupAdvice.NEVER -> Res.string.advice_never
                }
                Banner(stringResource(text), stringResource(Res.string.update_later) to onDismissAdvice, stringResource(Res.string.settings) to onBackups)
            }
            HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(), beyondViewportPageCount = 1) { page ->
                val pageMonth = FIRST_MONTH.plus(page)
                MonthPage(
                    repository, pageMonth, pageMonth == current, padding.calculateBottomPadding(),
                    onAddFavourite, onChangeFavourite, onMoveFavourite, onRemoveFavourite, onOpenCategory, onOpenGoal, onOpenMonth, onTrends, onBudgets,
                )
            }
        }
    }
}

@Composable
private fun MonthSwitcher(
    month: MonthKey,
    current: MonthKey,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onPick: (MonthKey) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
) {
    var picking by remember { mutableStateOf(false) }
    if (picking) MonthDialog(month, current, onDismiss = { picking = false }) { picking = false; onPick(it) }
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onPrevious) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(Res.string.previous_month))
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            TextButton(onClick = { picking = true }) { FitText(monthTitle(month), MaterialTheme.typography.titleLarge) }
        }
        IconButton(onClick = onNext) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, stringResource(Res.string.next_month))
        }
        IconButton(onClick = onSearch) { Icon(Icons.Rounded.Search, stringResource(Res.string.all_entries)) }
        IconButton(onClick = onSettings) { Icon(Icons.Rounded.Settings, stringResource(Res.string.settings)) }
    }
}

/** Goes to any month with two taps, or back to the [current] one. */
@Composable
private fun MonthDialog(shown: MonthKey, current: MonthKey, onDismiss: () -> Unit, onPick: (MonthKey) -> Unit) {
    var year by remember { mutableIntStateOf(shown.year) }
    val names = stringArrayResource(Res.array.months_short)
    val words = dateWords()
    FormDialog(stringResource(Res.string.pick_month), stringResource(Res.string.period_month), onDismiss, onConfirm = { onPick(current) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { year-- }, enabled = year > FIRST_MONTH.year) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(Res.string.previous_year))
            }
            Text(
                year.toString(), Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.titleMedium.merge(Tabular), textAlign = TextAlign.Center,
            )
            IconButton(onClick = { year++ }, enabled = year < FIRST_MONTH.plus(PAGE_COUNT - 1).year) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, stringResource(Res.string.next_year))
            }
        }
        // A phone on its side has room for three rows only, and nothing would show that there are more.
        val isLow = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } < 480.dp
        (1..12).chunked(if (isLow) 4 else 3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { m ->
                    val month = MonthKey(year, m)
                    val isShown = month == shown
                    TextButton(
                        onClick = { onPick(month) },
                        modifier = Modifier.weight(1f).semantics { selected = isShown },
                        colors = when {
                            isShown -> ButtonDefaults.filledTonalButtonColors()
                            month == current -> ButtonDefaults.textButtonColors()
                            else -> ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)
                        },
                        contentPadding = PaddingValues(4.dp),
                    ) { Text(names.getOrElse(m - 1) { m.toString() }, Modifier.semantics { contentDescription = words.month(month) }, maxLines = 1) }
                }
            }
        }
    }
}

@Composable
private fun MonthPage(
    repository: ExpenserRepository,
    month: MonthKey,
    isCurrent: Boolean,
    bottomInset: Dp,
    onAddFavourite: (Favourite) -> Unit,
    onChangeFavourite: (Favourite) -> Unit,
    onMoveFavourite: (Favourite) -> Unit,
    onRemoveFavourite: (Favourite) -> Unit,
    onOpenCategory: (String) -> Unit,
    onOpenGoal: (String) -> Unit,
    onOpenEntries: () -> Unit,
    onTrends: () -> Unit,
    onBudgets: () -> Unit,
) {
    val categories by repository.categories.collectAsState(initial = emptyList())
    val entriesFlow = remember(month) { repository.entriesForMonth(month) }
    val entries by entriesFlow.collectAsState(initial = null)
    val day = LocalDay.current
    // What is carried over depends on which month it is now.
    val budgets by remember(month, MonthKey.of(day)) { repository.budgets(month) }.collectAsState(initial = null)
    val forecast by remember(isCurrent, day) { if (isCurrent) repository.forecast(day) else flowOf(null) }.collectAsState(initial = null)
    val favourites by remember(isCurrent) { if (isCurrent) repository.favourites else flowOf(emptyList()) }.collectAsState(initial = null)
    val goals by remember(isCurrent) { if (isCurrent) repository.goals else flowOf(emptyList()) }.collectAsState(initial = null)
    val summary = remember(categories, entries, budgets) {
        entries?.let { e -> budgets?.let { MonthAggregator.summarize(categories, e, it) } }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = bottomInset + 120.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Nothing until everything is there, so that the list comes back where it was.
        val chips = favourites ?: return@LazyColumn
        val open = goals?.filter { !it.isReached } ?: return@LazyColumn
        if (summary == null) return@LazyColumn
        item("hero") { HeroCard(summary, forecast, isCurrent, onOpenEntries.takeIf { !entries.isNullOrEmpty() }, onTrends, onBudgets) }
        if (chips.isNotEmpty()) {
            item("favourites") {
                FavouriteChips(
                    chips, categories, onAddFavourite, onChangeFavourite,
                    onMoveToFront = onMoveFavourite,
                    onRemove = onRemoveFavourite,
                )
            }
        }
        val visibleRows = summary.expenseRows
        if (visibleRows.isNotEmpty()) {
            item("categories") {
                SectionCard {
                    SectionTitle(stringResource(Res.string.by_category), action = stringResource(Res.string.budgets), onAction = onBudgets)
                    visibleRows.forEachIndexed { i, row ->
                        if (i > 0) Divider()
                        CategoryRow(row, stringResource(Res.string.percent, row.percentOfMonth.toString())) { onOpenCategory(row.category.id) }
                    }
                }
            }
        }
        if (summary.incomeRows.isNotEmpty()) {
            item("income") {
                SectionCard {
                    SectionTitle(stringResource(Res.string.income_sources))
                    summary.incomeRows.forEachIndexed { i, row ->
                        if (i > 0) Divider()
                        CategoryRow(row, null) { onOpenCategory(row.category.id) }
                    }
                }
            }
        }
        if (open.isNotEmpty()) item("goals") { GoalsCard(open, onOpenGoal) }
    }
}

@Composable
private fun HeroCard(
    summary: MonthSummary,
    forecast: Forecast?,
    isCurrent: Boolean,
    /** Null when there are none. */
    onOpenEntries: (() -> Unit)?,
    onTrends: () -> Unit,
    onBudgets: () -> Unit,
) {
    val slices = summary.expenseRows.filter { it.totalCents > 0 }
        .map { DonutSlice(it.category.id, it.totalCents, it.category.color) }
    SectionCard {
        Box {
            Donut(
                slices = slices,
                modifier = Modifier.fillMaxWidth().height(248.dp).padding(vertical = 8.dp),
            ) {
                // Large text takes two lines, which moves the amount to where the ring is narrower.
                val room = if (LocalDensity.current.fontScale > 1.3f) 148.dp else 168.dp
                val tap = onOpenEntries?.let { Modifier.clickable(onClickLabel = stringResource(Res.string.all_entries), onClick = it) }
                    ?: Modifier.semantics(mergeDescendants = true) {}
                Box(Modifier.fillMaxHeight().aspectRatio(1f).clip(CircleShape).then(tap), Alignment.Center) {
                    Column(Modifier.widthIn(max = room), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            stringResource(Res.string.spent),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(4.dp))
                        AnimatedAmount(summary.spentCents, MaterialTheme.typography.headlineLarge.merge(Tabular).copy(fontWeight = FontWeight.SemiBold))
                    }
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
                    stringResource(if (isCurrent) Res.string.no_expenses_title else Res.string.no_entries),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
                if (isCurrent) Text(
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
        if (summary.overall != null) {
            Spacer(Modifier.height(8.dp))
            Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClick = onBudgets).padding(vertical = 8.dp)) {
                Text(
                    stringResource(Res.string.overall_budget),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                BudgetBar(summary.overall)
            }
        }
        // Below the budget, because that is what the amount per day is taken from.
        if (forecast != null) ForecastPills(forecast)
    }
}

/** Counts up to the new amount so changes read as movement, not a jump. */
@Composable
fun AnimatedAmount(cents: Long, style: TextStyle) {
    val animated by animateFloatAsState(cents.toFloat(), tween(700))
    val shown = if (animated == cents.toFloat()) cents else animated.toLong()
    FitText(money(shown), style)
}

@Composable
internal fun CategoryRow(row: CategoryTotal, note: String?, title: String = row.category.displayName(), onClick: (() -> Unit)? = null) =
    SpentRow({ CategoryBadge(row.category) }, title, note, row.totalCents, row.budget, onClick)

/** What was spent on something, with its budget when it has one. */
@Composable
internal fun SpentRow(leading: @Composable () -> Unit, title: String, note: String?, cents: Long, budget: BudgetStatus?, onClick: (() -> Unit)? = null) {
    Column(
        Modifier
            .fillMaxWidth()
            // Screen readers say the whole line at once.
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier.semantics(mergeDescendants = true) {})
            .padding(vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            leading()
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (note != null) Note(note)
            }
            Spacer(Modifier.width(12.dp))
            Text(money(cents), style = MaterialTheme.typography.titleMedium.merge(Tabular))
        }
        AnimatedVisibility(budget != null) {
            budget?.let { BudgetBar(it, Modifier.padding(start = RowIcon + 16.dp, top = 10.dp)) }
        }
    }
}

@Composable
internal fun Banner(text: String, vararg actions: Pair<String, () -> Unit>) {
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.contentWidth(),
        ) {
            Row(Modifier.heightIn(min = 60.dp).padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.weight(1f),
                )
                actions.forEach { (label, onClick) -> TextButton(onClick = onClick) { Text(label) } }
            }
        }
    }
}
