package app.expenser.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.LocalParking
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.expenser.domain.BudgetStatus
import app.expenser.domain.Category
import app.expenser.domain.Kind
import app.expenser.domain.Money
import app.expenser.domain.MonthKey
import app.expenser.domain.Tone
import app.expenser.resources.Res
import app.expenser.resources.budget_carried
import app.expenser.resources.budget_left
import app.expenser.resources.budget_of
import app.expenser.resources.budget_over
import app.expenser.resources.cat_coffee
import app.expenser.resources.cat_entertainment
import app.expenser.resources.cat_fuel
import app.expenser.resources.cat_groceries
import app.expenser.resources.cat_health
import app.expenser.resources.cat_housing
import app.expenser.resources.cat_other
import app.expenser.resources.cat_other_income
import app.expenser.resources.cat_parking
import app.expenser.resources.cat_pay
import app.expenser.resources.cat_restaurants
import app.expenser.resources.cat_shopping
import app.expenser.resources.cat_subscriptions
import app.expenser.resources.cat_transit
import app.expenser.resources.cat_transport
import app.expenser.resources.cat_utilities
import app.expenser.resources.icon_bank
import app.expenser.resources.icon_beauty
import app.expenser.resources.icon_books
import app.expenser.resources.icon_clothing
import app.expenser.resources.icon_fitness
import app.expenser.resources.icon_flight
import app.expenser.resources.icon_games
import app.expenser.resources.icon_gift
import app.expenser.resources.icon_insurance
import app.expenser.resources.icon_internet
import app.expenser.resources.icon_kids
import app.expenser.resources.icon_pets
import app.expenser.resources.icon_phone
import app.expenser.resources.icon_repairs
import app.expenser.resources.icon_school
import app.expenser.resources.icon_travel
import app.expenser.resources.icon_work
import app.expenser.resources.months
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.number
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringArrayResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun currentLanguage(): String = LocalLocale.current.language

@Composable
fun money(cents: Long): String = Money.format(cents, currentLanguage())

@Composable
fun moneyCompact(cents: Long): String = Money.formatCompact(cents, currentLanguage())

private val builtinNames: Map<String, StringResource> = mapOf(
    "groceries" to Res.string.cat_groceries,
    "restaurants" to Res.string.cat_restaurants,
    "coffee" to Res.string.cat_coffee,
    "transport" to Res.string.cat_transport,
    "fuel" to Res.string.cat_fuel,
    "transit" to Res.string.cat_transit,
    "parking" to Res.string.cat_parking,
    "housing" to Res.string.cat_housing,
    "utilities" to Res.string.cat_utilities,
    "health" to Res.string.cat_health,
    "entertainment" to Res.string.cat_entertainment,
    "shopping" to Res.string.cat_shopping,
    "subscriptions" to Res.string.cat_subscriptions,
    "other" to Res.string.cat_other,
    "pay" to Res.string.cat_pay,
    "other_income" to Res.string.cat_other_income,
)

private val iconNames: Map<String, StringResource> = builtinNames + mapOf(
    "pets" to Res.string.icon_pets,
    "school" to Res.string.icon_school,
    "travel" to Res.string.icon_travel,
    "flight" to Res.string.icon_flight,
    "gift" to Res.string.icon_gift,
    "kids" to Res.string.icon_kids,
    "fitness" to Res.string.icon_fitness,
    "phone" to Res.string.icon_phone,
    "internet" to Res.string.icon_internet,
    "insurance" to Res.string.icon_insurance,
    "bank" to Res.string.icon_bank,
    "work" to Res.string.icon_work,
    "repairs" to Res.string.icon_repairs,
    "beauty" to Res.string.icon_beauty,
    "clothing" to Res.string.icon_clothing,
    "books" to Res.string.icon_books,
    "games" to Res.string.icon_games,
)

/** For who cannot see the icon. */
@Composable
fun iconName(key: String): String? = iconNames[key]?.let { stringResource(it) }

/** Built-in categories store "@key" and are translated here; user categories show their own name. */
@Composable
fun Category.displayName(): String {
    if (!name.startsWith("@")) return name
    return stringResource(builtinNames[name.drop(1)] ?: return name.drop(1))
}

fun categoryIcon(key: String): ImageVector = when (key) {
    "groceries" -> Icons.Rounded.ShoppingCart
    "restaurants" -> Icons.Rounded.Restaurant
    "coffee" -> Icons.Rounded.LocalCafe
    "transport" -> Icons.Rounded.DirectionsCar
    "fuel" -> Icons.Rounded.LocalGasStation
    "transit" -> Icons.Rounded.DirectionsBus
    "parking" -> Icons.Rounded.LocalParking
    "housing" -> Icons.Rounded.Home
    "utilities" -> Icons.Rounded.Bolt
    "health" -> Icons.Rounded.Favorite
    "entertainment" -> Icons.Rounded.Movie
    "shopping" -> Icons.Rounded.ShoppingBag
    "subscriptions" -> Icons.Rounded.Subscriptions
    "other" -> Icons.Rounded.MoreHoriz
    "pay" -> Icons.Rounded.Payments
    "other_income" -> Icons.Rounded.Savings
    else -> extraCategoryIcon(key) ?: Icons.AutoMirrored.Rounded.Label
}

val Category.color: Color get() = Color(colour)

@Composable
fun CategoryBadge(category: Category, size: Dp = RowIcon, selected: Boolean = false) {
    val c = category.color
    Box(
        modifier = Modifier
            .size(size)
            .background(if (selected) c else c.copy(alpha = 0.16f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = categoryIcon(category.icon),
            contentDescription = null,
            tint = if (selected) Color.White else c,
            modifier = Modifier.size(size * 0.5f),
        )
    }
}

/** Writes dates in the language of the app, also where nothing is drawn. */
class DateWords(private val months: List<String>, private val language: String) {
    /** "November 2026" as a title. */
    fun month(month: MonthKey): String = inText(month).replaceFirstChar { it.uppercase() }

    /** The same inside a sentence: French keeps month names in lower case. */
    fun inText(month: MonthKey): String = "${months.getOrElse(month.month - 1) { month.month.toString() }} ${month.year}"

    fun date(date: LocalDate, withYear: Boolean = true): String {
        val m = months.getOrElse(date.month.number - 1) { "" }
        if (language != "fr") return "$m ${date.day}" + if (withYear) ", ${date.year}" else ""
        val day = if (date.day == 1) "1er" else date.day.toString()
        return "$day $m" + if (withYear) " ${date.year}" else ""
    }
}

@Composable
fun dateWords(): DateWords {
    val months = stringArrayResource(Res.array.months)
    val language = currentLanguage()
    return remember(months, language) { DateWords(months, language) }
}

@Composable
fun monthTitle(month: MonthKey): String = dateWords().month(month)

@Composable
fun monthInText(month: MonthKey): String = dateWords().inText(month)

@Composable
fun formatDate(date: LocalDate, withYear: Boolean = true): String = dateWords().date(date, withYear)

@Composable
fun formatPeriod(from: LocalDate, to: LocalDate): String = if (from == to) formatDate(from) else "${formatDate(from)} – ${formatDate(to)}"

data class DonutSlice(val key: String, val value: Long, val color: Color)

/** Donut chart that sweeps in whenever its data changes. */
@Composable
fun Donut(
    slices: List<DonutSlice>,
    modifier: Modifier = Modifier,
    thickness: Dp = 22.dp,
    center: @Composable () -> Unit,
) {
    val progress = remember { Animatable(0f) }
    val dataKey = slices.joinToString { "${it.key}:${it.value}" }
    LaunchedEffect(dataKey) {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(durationMillis = 900, easing = FastOutSlowInEasing))
    }
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val stroke = thickness.toPx()
            val diameter = size.minDimension - stroke
            val topLeft = Offset((size.width - diameter) / 2, (size.height - diameter) / 2)
            val arcSize = Size(diameter, diameter)
            drawArc(track, 0f, 360f, false, topLeft, arcSize, style = Stroke(stroke))
            val total = slices.sumOf { it.value }.toFloat()
            if (total <= 0f) return@Canvas
            val gap = if (slices.size > 1) 2.2f else 0f
            var start = -90f
            val visible = 360f * progress.value
            for (s in slices) {
                val full = 360f * (s.value / total)
                val end = start + full
                val drawEnd = minOf(end, -90f + visible)
                val sweep = drawEnd - start - gap
                if (sweep > 0f) {
                    drawArc(s.color, start + gap / 2, sweep, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Butt))
                }
                start = end
                if (start >= -90f + visible) break
            }
        }
        center()
    }
}

@Composable
fun BudgetBar(status: BudgetStatus, modifier: Modifier = Modifier) {
    val toneColor = status.tone.color(MaterialTheme.colorScheme.primary)
    Column(modifier) {
        ProgressLine(status.fraction, toneColor)
        Spacer(Modifier.height(6.dp))
        // The second one says whether it is too much, so it may not be cut off. It goes below when there is no room.
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                stringResource(Res.string.budget_of, moneyCompact(status.spentCents), moneyCompact(status.budgetCents)),
                style = MaterialTheme.typography.bodySmall.merge(Tabular),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = 8.dp),
            )
            val remaining = status.remainingCents
            Text(
                if (remaining < 0) stringResource(Res.string.budget_over, moneyCompact(-remaining))
                else stringResource(Res.string.budget_left, moneyCompact(remaining)),
                style = MaterialTheme.typography.bodySmall.merge(Tabular),
                color = if (status.tone == Tone.NORMAL) MaterialTheme.colorScheme.onSurfaceVariant else toneColor,
                maxLines = 1,
            )
        }
        if (status.carriedCents > 0) Note(stringResource(Res.string.budget_carried, moneyCompact(status.carriedCents)))
    }
}

/** Categories that can be chosen for a new entry: right kind, not archived, parent not archived. */
fun pickableCategories(all: List<Category>, kind: Kind): List<Category> {
    val byId = all.associateBy { it.id }
    return all.filter { c ->
        c.kind == kind && !c.archived && (c.parentId == null || byId[c.parentId]?.archived == false)
    }
}

/** What [work] comes to, done away from the screen because it goes through every entry. Null at first, then the last result until there is a new one. */
@Composable
fun <T> computed(vararg keys: Any?, work: () -> T?): State<T?> =
    produceState<T?>(null, *keys) { value = withContext(Dispatchers.Default) { work() } }

/** Resolves category names outside composition (CSV export, search), translating built-in names. */
@Composable
fun categoryNameResolver(): (Category) -> String {
    val translated = builtinNames.mapValues { stringResource(it.value) }
    return remember(translated) { { c: Category -> if (c.name.startsWith("@")) translated[c.name.drop(1)] ?: c.name.drop(1) else c.name } }
}

/** The same outside of any screen, for notifications. */
suspend fun loadCategoryNames(): (Category) -> String {
    val translated = builtinNames.mapValues { getString(it.value) }
    return { c -> if (c.name.startsWith("@")) translated[c.name.drop(1)] ?: c.name.drop(1) else c.name }
}
