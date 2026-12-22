package app.expenser.ui

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.expenser.domain.Category
import app.expenser.domain.Favourite
import app.expenser.resources.Res
import app.expenser.resources.add_entry
import app.expenser.resources.favourite_change
import app.expenser.resources.favourite_front
import app.expenser.resources.more_options
import app.expenser.resources.remove_favourite
import org.jetbrains.compose.resources.stringResource

/** Entries to add again with one tap. Holding one opens its menu. */
@Composable
fun FavouriteChips(
    favourites: List<Favourite>,
    categories: List<Category>,
    onAdd: (Favourite) -> Unit,
    onChange: (Favourite) -> Unit,
    onMoveToFront: (Favourite) -> Unit,
    onRemove: (Favourite) -> Unit,
) {
    val byId = remember(categories) { categories.filter { !it.archived }.associateBy { it.id } }
    // The first ones are used most; a favourite moved to the front should be seen there.
    val state = rememberLazyListState()
    LaunchedEffect(favourites.firstOrNull()?.id) { state.animateScrollToItem(0) }
    LazyRow(Modifier.contentWidth(), state = state, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(favourites.filter { it.categoryId in byId }, key = { it.id }) { f ->
            val category = byId.getValue(f.categoryId)
            var menu by remember { mutableStateOf(false) }
            Box(Modifier.animateItem()) {
                Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Row(
                        Modifier
                            .combinedClickable(
                                onClickLabel = stringResource(Res.string.add_entry),
                                onLongClickLabel = stringResource(Res.string.more_options),
                                onLongClick = { menu = true },
                                onClick = { onAdd(f) },
                            )
                            .heightIn(min = 48.dp).padding(start = 8.dp, end = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CategoryBadge(category, size = 32.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            f.name(category), style = MaterialTheme.typography.labelLarge,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 160.dp),
                        )
                        if (f.amountCents != null) {
                            Spacer(Modifier.width(8.dp))
                            Text(
                                money(f.amountCents),
                                style = MaterialTheme.typography.labelLarge.merge(Tabular),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    MenuItem(stringResource(Res.string.favourite_change), { Icon(Icons.Rounded.Edit, null) }) { menu = false; onChange(f) }
                    if (f != favourites.first()) {
                        MenuItem(stringResource(Res.string.favourite_front), { Icon(Icons.Rounded.VerticalAlignTop, null) }) { menu = false; onMoveToFront(f) }
                    }
                    MenuItem(stringResource(Res.string.remove_favourite), { Icon(Icons.Rounded.DeleteOutline, null) }) { menu = false; onRemove(f) }
                }
            }
        }
    }
}

@Composable
private fun Favourite.name(category: Category): String = description.ifBlank { category.displayName() }
