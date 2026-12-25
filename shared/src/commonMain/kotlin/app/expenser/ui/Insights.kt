package app.expenser.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import app.expenser.data.ExpenserRepository
import app.expenser.domain.Category
import app.expenser.domain.Entry
import app.expenser.domain.Insight
import app.expenser.domain.Kind
import app.expenser.domain.Money
import app.expenser.domain.MonthKey
import app.expenser.domain.Recurring
import app.expenser.domain.ShopTotal
import app.expenser.resources.Res
import app.expenser.resources.entries_count
import app.expenser.resources.expenses
import app.expenser.resources.income
import app.expenser.resources.insight_category
import app.expenser.resources.insight_category_high
import app.expenser.resources.insight_category_low
import app.expenser.resources.insight_fixed
import app.expenser.resources.insight_fixed_note
import app.expenser.resources.insight_left
import app.expenser.resources.insight_left_note
import app.expenser.resources.insight_name
import app.expenser.resources.insight_not_regular
import app.expenser.resources.insight_overspent
import app.expenser.resources.insight_overspent_note
import app.expenser.resources.insight_price
import app.expenser.resources.insight_price_less
import app.expenser.resources.insight_price_more
import app.expenser.resources.insight_regular_note
import app.expenser.resources.insight_same_days
import app.expenser.resources.insight_same_days_note
import app.expenser.resources.insight_small
import app.expenser.resources.insight_small_note
import app.expenser.resources.insight_year
import app.expenser.resources.insight_year_note
import app.expenser.resources.insight_yearly_note
import app.expenser.resources.insights
import app.expenser.resources.insights_none
import app.expenser.resources.months
import app.expenser.resources.percent
import app.expenser.resources.show_all
import app.expenser.resources.top_shops
import app.expenser.resources.top_shops_note
import kotlin.math.abs
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringArrayResource
import org.jetbrains.compose.resources.stringResource

/** Shows this many facts at first. */
private const val INSIGHTS_SHOWN = 5

/** Facts about the spending. Each one opens the entries it is made of. */
@Composable
fun InsightsCard(
    insights: List<Insight>,
    categories: Map<String, Category>,
    onOpen: (title: String, entries: List<Entry>) -> Unit,
    onRecurring: (Recurring) -> Unit,
    onNotRegular: (Insight.Regular) -> Unit,
) {
    var all by rememberSaveable { mutableStateOf(false) }
    SectionCard {
        SectionTitle(stringResource(Res.string.insights))
        if (insights.isEmpty()) EmptyText(stringResource(Res.string.insights_none))
        (if (all) insights else insights.take(INSIGHTS_SHOWN)).forEachIndexed { i, insight ->
            if (i > 0) Divider()
            val title = insightTitle(insight, categories)
            val category = (insight as? Insight.CategoryMonth)?.let { categories[it.categoryId] }
            NavRow(
                title,
                subtitle = insightNote(insight),
                leading = { if (category != null) CategoryBadge(category) else SettingIcon(insight.icon) },
                trailing = {
                    if (insight is Insight.Regular) {
                        IconButton(onClick = { onNotRegular(insight) }) { Icon(Icons.Rounded.Close, stringResource(Res.string.insight_not_regular)) }
                    } else Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
                },
            ) {
                if (insight is Insight.Regular) {
                    onRecurring(Recurring(ExpenserRepository.newId(), insight.cents, Kind.EXPENSE, insight.categoryId, insight.name, insight.rule, insight.next))
                } else onOpen(title, insight.entries)
            }
        }
        if (!all && insights.size > INSIGHTS_SHOWN) {
            Spacer(Modifier.height(8.dp))
            SecondaryButton(stringResource(Res.string.show_all, insights.size.toString()), { all = true })
        }
    }
}

/** The shops where most of the money went. */
@Composable
fun ShopsCard(shops: List<ShopTotal>, monthName: String, onOpen: (title: String, entries: List<Entry>) -> Unit) {
    SectionCard {
        SectionTitle(stringResource(Res.string.top_shops), stringResource(Res.string.top_shops_note, monthName))
        shops.forEachIndexed { i, shop ->
            if (i > 0) Divider()
            NavRow(
                shop.name,
                subtitle = pluralStringResource(Res.plurals.entries_count, shop.entries.size, shop.entries.size.toString()),
                trailing = { AmountText(shop.cents, Kind.EXPENSE) },
            ) { onOpen(shop.name, shop.entries) }
        }
    }
}

private val Insight.icon: ImageVector
    get() = when (this) {
        is Insight.Regular, is Insight.FixedPart -> Icons.Rounded.Autorenew
        is Insight.PriceChange -> if (perYearCents > 0) Icons.AutoMirrored.Rounded.TrendingUp else Icons.AutoMirrored.Rounded.TrendingDown
        is Insight.YearlyBill -> Icons.Rounded.Event
        is Insight.LeftOver -> Icons.Rounded.Savings
        is Insight.SmallPurchases -> Icons.Rounded.ShoppingBag
        is Insight.SameDays, is Insight.CategoryMonth, is Insight.YearBefore -> Icons.Rounded.CalendarMonth
    }

/** "November" inside a sentence, for a month that is not long ago. */
@Composable
private fun monthName(month: MonthKey): String =
    stringArrayResource(Res.array.months).getOrElse(month.month - 1) { "" }.let { if (currentLanguage() == "fr") it.replaceFirstChar(Char::lowercase) else it }

/** To the dollar, for what is only about right. */
@Composable
private fun about(cents: Long): String = moneyCompact((abs(cents) + 50) / 100 * 100)

@Composable
private fun insightTitle(insight: Insight, categories: Map<String, Category>): String = when (insight) {
    is Insight.Regular -> stringResource(Res.string.insight_name, insight.name, money(insight.cents))
    is Insight.PriceChange -> stringResource(Res.string.insight_price, insight.name, money(insight.beforeCents), money(insight.afterCents))
    is Insight.YearlyBill -> stringResource(Res.string.insight_name, insight.name, money(insight.cents))
    is Insight.SameDays -> stringResource(Res.string.insight_same_days, money(insight.cents))
    is Insight.CategoryMonth ->
        stringResource(Res.string.insight_category, categories[insight.categoryId]?.displayName().orEmpty(), money(insight.cents), monthName(insight.month))
    is Insight.FixedPart -> stringResource(Res.string.insight_fixed, about(insight.fixedCents))
    is Insight.LeftOver ->
        if (insight.cents < 0) stringResource(Res.string.insight_overspent, money(-insight.cents))
        else stringResource(Res.string.insight_left, stringResource(Res.string.percent, Money.percent(insight.cents, insight.incomeCents).toString()))
    is Insight.SmallPurchases ->
        stringResource(Res.string.insight_small, insight.entries.size.toString(), moneyCompact(insight.limitCents), money(insight.cents))
    is Insight.YearBefore -> stringResource(Res.string.insight_year, money(insight.cents), insight.months.toString())
}

@Composable
private fun insightNote(insight: Insight): String = when (insight) {
    is Insight.Regular -> stringResource(Res.string.insight_regular_note, ruleLabel(insight.rule), monthInText(MonthKey.of(insight.since)))
    is Insight.PriceChange ->
        stringResource(if (insight.perYearCents > 0) Res.string.insight_price_more else Res.string.insight_price_less, about(insight.perYearCents))
    is Insight.YearlyBill -> stringResource(Res.string.insight_yearly_note, formatDate(insight.date))
    is Insight.SameDays -> stringResource(Res.string.insight_same_days_note, about(insight.usualCents))
    is Insight.CategoryMonth -> stringResource(
        if (insight.isHighest) Res.string.insight_category_high else Res.string.insight_category_low,
        insight.months.toString(), about(insight.usualCents),
    )
    is Insight.FixedPart -> stringResource(Res.string.insight_fixed_note, about(insight.variableCents))
    is Insight.LeftOver ->
        if (insight.cents < 0) stringResource(Res.string.insight_overspent_note, insight.months.toString())
        else stringResource(Res.string.insight_left_note, money(insight.cents), insight.months.toString())
    is Insight.SmallPurchases -> stringResource(Res.string.insight_small_note, monthName(insight.month))
    is Insight.YearBefore -> stringResource(Res.string.insight_year_note, money(insight.beforeCents))
}

/** The entries behind a fact. */
@Composable
fun EntriesScreen(
    repository: ExpenserRepository,
    title: String,
    ids: Set<String>,
    onBack: () -> Unit,
    onOpenEntry: (String) -> Unit,
    onChange: (before: List<Entry>, after: List<Entry>) -> Unit,
    onDelete: (ids: List<String>) -> Unit,
) {
    val all by repository.allEntries.collectAsState(initial = null)
    val categories by repository.categories.collectAsState(initial = emptyList())
    val withReceipt by repository.entriesWithReceipts.collectAsState(initial = emptySet())
    val entries = remember(all, ids) { all?.filter { it.id in ids } }
    val byId = remember(categories) { categories.associateBy { it.id } }

    // The title can be a whole sentence, too long for the bar at the top.
    EntryListScreen(
        repository, entries?.size?.let { pluralStringResource(Res.plurals.entries_count, it, it.toString()) }.orEmpty(), onBack,
        shown = entries.orEmpty(), all = all.orEmpty(), categories, onChange, onDelete,
    ) { selection ->
        if (entries == null || categories.isEmpty()) return@EntryListScreen
        item("header") {
            SectionCard {
                SectionTitle(title, maxLines = Int.MAX_VALUE)
                Kind.entries.forEach { kind ->
                    val total = entries.filter { it.kind == kind }.sumOf { it.amountCents }
                    if (total > 0) TotalLine(stringResource(if (kind == Kind.EXPENSE) Res.string.expenses else Res.string.income), money(total))
                }
            }
        }
        items(entries.groupBy { it.date }.toList(), key = { it.first.toString() }) { (date, list) -> DayCard(date, list, byId, withReceipt, onOpenEntry, selection) }
    }
}
