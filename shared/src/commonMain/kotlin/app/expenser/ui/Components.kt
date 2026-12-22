package app.expenser.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import app.expenser.domain.Money
import app.expenser.domain.MonthKey
import app.expenser.domain.Tone
import app.expenser.resources.Res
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
import app.expenser.resources.months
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

/** Built-in categories store "@key" and are translated here; user categories show their own name. */
@Composable
fun Category.displayName(): String {
    if (!name.startsWith("@")) return name
    val res = builtinNames[name.drop(1)] ?: return name.drop(1)
    return stringResource(res)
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
fun CategoryBadge(category: Category, size: Dp = 44.dp, selected: Boolean = false) {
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

@Composable
fun monthTitle(month: MonthKey): String {
    val names = stringArrayResource(Res.array.months)
    val name = names.getOrElse(month.month - 1) { month.month.toString() }
    return name.replaceFirstChar { it.uppercase() } + " " + month.year
}

@Composable
fun formatDate(date: LocalDate): String {
    val names = stringArrayResource(Res.array.months)
    val m = names.getOrElse(date.month.number - 1) { "" }
    if (currentLanguage() != "fr") return "$m ${date.day}, ${date.year}"
    val day = if (date.day == 1) "1er" else date.day.toString()
    return "$day $m ${date.year}"
}

/** A large rounded card used for every section. */
@Composable
fun SectionCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(20.dp), content = content)
    }
}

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
    val animated by animateFloatAsState(status.fraction.coerceIn(0f, 1f), tween(700, easing = FastOutSlowInEasing))
    Column(modifier) {
        LinearProgressIndicator(
            progress = { animated },
            modifier = Modifier.fillMaxWidth().height(8.dp),
            color = toneColor,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            strokeCap = StrokeCap.Round,
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                stringResource(Res.string.budget_of, moneyCompact(status.spentCents), moneyCompact(status.budgetCents)),
                style = MaterialTheme.typography.bodySmall.merge(Tabular),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(8.dp))
            val remaining = status.remainingCents
            Text(
                if (remaining < 0) stringResource(Res.string.budget_over, moneyCompact(-remaining))
                else stringResource(Res.string.budget_left, moneyCompact(remaining)),
                style = MaterialTheme.typography.bodySmall.merge(Tabular),
                color = if (status.tone == Tone.NORMAL) MaterialTheme.colorScheme.onSurfaceVariant else toneColor,
                maxLines = 1,
            )
        }
    }
}

/** Categories that can be chosen for a new entry: right kind, not archived, parent not archived. */
fun pickableCategories(all: List<Category>, kind: app.expenser.domain.Kind): List<Category> {
    val byId = all.associateBy { it.id }
    return all.filter { c ->
        c.kind == kind && !c.archived && (c.parentId == null || byId[c.parentId]?.archived == false)
    }
}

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
