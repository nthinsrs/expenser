package app.expenser.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.expenser.domain.Category
import app.expenser.domain.Keypad
import app.expenser.domain.Money
import app.expenser.resources.Res
import app.expenser.resources.amount
import app.expenser.resources.remove_part
import app.expenser.resources.split_add
import app.expenser.resources.split_available
import app.expenser.resources.split_edit
import app.expenser.resources.split_less_than
import app.expenser.resources.split_rest
import app.expenser.resources.split_title
import app.expenser.resources.split_too_much
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.stringResource

/** One category's share of a purchase, apart from the main category, which gets the rest. */
@Serializable
data class SplitPart(val id: String, val categoryId: String, val cents: Long)

/** What the purchase is made of: the main category with what is left, then the other parts. */
@Composable
fun SplitCard(
    main: Category?,
    restCents: Long?,
    parts: List<SplitPart>,
    categories: List<Category>,
    onEdit: (SplitPart) -> Unit,
    onRemove: (SplitPart) -> Unit,
    onAdd: () -> Unit,
) {
    val byId = categories.associateBy { it.id }
    SectionCard {
        SectionTitle(stringResource(Res.string.split_title))
        PartRow(main, stringResource(Res.string.split_rest), restCents?.takeIf { it > 0 }, onClick = null, onRemove = null)
        parts.forEach { part ->
            Divider()
            PartRow(byId[part.categoryId], null, part.cents, { onEdit(part) }, { onRemove(part) })
        }
        if (restCents != null && restCents <= 0) {
            Text(
                stringResource(Res.string.split_too_much),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        }
        TextButton(onClick = onAdd) {
            Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(Res.string.split_add))
        }
    }
}

@Composable
private fun PartRow(category: Category?, note: String?, cents: Long?, onClick: (() -> Unit)?, onRemove: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (category != null) CategoryBadge(category) else Spacer(Modifier.size(RowIcon))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(category?.displayName().orEmpty(), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (note != null) Note(note)
        }
        Spacer(Modifier.width(12.dp))
        Text(cents?.let { money(it) } ?: "–", style = MaterialTheme.typography.titleMedium.merge(Tabular))
        if (onRemove != null) {
            IconButton(onClick = onRemove) { Icon(Icons.Rounded.Close, stringResource(Res.string.remove_part)) }
        } else {
            Spacer(Modifier.width(48.dp))
        }
    }
}

/** Adds a part, or changes [part]. [availableCents] is what the main category still has. */
@Composable
fun PartSheet(
    part: SplitPart?,
    availableCents: Long,
    categories: List<Category>,
    onDismiss: () -> Unit,
    onSave: (categoryId: String, cents: Long) -> Unit,
) {
    var amount by remember { mutableStateOf(part?.let { Keypad.fromCents(it.cents) }.orEmpty()) }
    var categoryId by remember { mutableStateOf(part?.categoryId) }
    var openParentId by remember { mutableStateOf(categories.firstOrNull { it.id == part?.categoryId }?.parentId) }
    val cents = Money.parseCents(amount)
    val tooMuch = cents != null && cents >= availableCents
    FormSheet(
        title = stringResource(if (part == null) Res.string.split_add else Res.string.split_edit),
        onDismiss = onDismiss,
        canSave = cents != null && cents > 0 && !tooMuch && categoryId != null,
        onSave = { onSave(categoryId!!, cents!!) },
    ) {
        AmountField(
            amount, { amount = it }, stringResource(Res.string.amount),
            supporting = stringResource(if (tooMuch) Res.string.split_less_than else Res.string.split_available, money(availableCents)),
            isError = tooMuch,
        )
        CategoryPicker(categories, categoryId, openParentId, onOpenParent = { openParentId = it }, onSelect = { categoryId = it })
    }
}
