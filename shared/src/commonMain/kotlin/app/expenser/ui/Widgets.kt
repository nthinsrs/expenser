package app.expenser.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.Checkroom
import androidx.compose.material.icons.rounded.ChildFriendly
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.Luggage
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.expenser.resources.Res
import app.expenser.resources.back
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackTopBar(title: String, onBack: () -> Unit, subtitle: String? = null, actions: @Composable RowScope.() -> Unit = {}) {
    TopAppBar(
        title = {
            Column {
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) {
                    Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(Res.string.back)) }
        },
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
    )
}

/** Decimal amount input; the text is parsed with Money.parseCents by the caller. */
@Composable
fun AmountField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, supporting: String? = null) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onChange(v.filter { it.isDigit() || it == '.' || it == ',' }.take(12)) },
        label = { Text(label) },
        singleLine = true,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        textStyle = MaterialTheme.typography.bodyLarge.merge(Tabular),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        supportingText = supporting?.let { { Text(it) } },
    )
}

/** A tappable settings-style row. */
@Composable
fun NavRow(
    title: String,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: @Composable () -> Unit = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null) },
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        trailing()
    }
}

/** How many cells of at least [minCell] fit side by side in [width]. */
internal fun gridColumns(width: Dp, minCell: Dp, gap: Dp): Int =
    ((width + gap) / (minCell + gap)).toInt().coerceAtLeast(1)

/** Square cells of at least [minCell], widened so that every full row spans the available width. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> AdaptiveGrid(
    items: List<T>,
    minCell: Dp,
    gap: Dp,
    modifier: Modifier = Modifier,
    cell: @Composable (item: T, modifier: Modifier) -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val columns = gridColumns(maxWidth, minCell, gap)
        FlowRow(
            Modifier.fillMaxWidth(),
            maxItemsInEachRow = columns,
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            items.forEach { cell(it, Modifier.weight(1f).aspectRatio(1f)) }
            // Keep the last row aligned to the columns above.
            repeat((columns - items.size % columns) % columns) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/** Colours offered for categories (ARGB). */
val CategoryPalette: List<Long> = listOf(
    0xFF2E9E6B, 0xFF00A3BF, 0xFF3A7BDB, 0xFF5B6CFF, 0xFF7A5AF8, 0xFFD6409F,
    0xFFE5484D, 0xFFF08A24, 0xFFE8B10E, 0xFFB0703A, 0xFF6B8E23, 0xFF8B8D98,
)

/** Icon keys offered for categories, in picker order. */
val CategoryIconKeys: List<String> = listOf(
    "groceries", "restaurants", "coffee", "transport", "fuel", "transit", "parking", "housing",
    "utilities", "health", "entertainment", "shopping", "subscriptions", "pay", "other_income",
    "pets", "school", "travel", "flight", "gift", "kids", "fitness", "phone", "internet",
    "insurance", "bank", "work", "repairs", "beauty", "clothing", "books", "games", "other",
)

/** Icons beyond the starter set; [categoryIcon] falls back here. */
fun extraCategoryIcon(key: String): ImageVector? = when (key) {
    "pets" -> Icons.Rounded.Pets
    "school" -> Icons.Rounded.School
    "travel" -> Icons.Rounded.Luggage
    "flight" -> Icons.Rounded.Flight
    "gift" -> Icons.Rounded.CardGiftcard
    "kids" -> Icons.Rounded.ChildFriendly
    "fitness" -> Icons.Rounded.FitnessCenter
    "phone" -> Icons.Rounded.PhoneAndroid
    "internet" -> Icons.Rounded.Wifi
    "insurance" -> Icons.Rounded.Shield
    "bank" -> Icons.Rounded.AccountBalance
    "work" -> Icons.Rounded.Work
    "repairs" -> Icons.Rounded.Build
    "beauty" -> Icons.Rounded.Spa
    "clothing" -> Icons.Rounded.Checkroom
    "books" -> Icons.AutoMirrored.Rounded.MenuBook
    "games" -> Icons.Rounded.SportsEsports
    "label" -> Icons.AutoMirrored.Rounded.Label
    else -> null
}
