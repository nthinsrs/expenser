package app.expenser.ui

import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.expenser.resources.Res
import app.expenser.resources.move_down
import app.expenser.resources.move_up
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * Rows in a card that can be put in another order by their handle. The card is in [list], which scrolls along
 * at its edges. [row] puts the modifier it gets on the part that is tapped, so that a screen reader offers the
 * same moves there, and shows the handle. [onOrder] gets the new order once a row is let go.
 */
@Composable
internal fun <T> ReorderableRows(
    items: List<T>,
    id: (T) -> String,
    list: LazyListState,
    onOrder: (List<String>) -> Unit,
    row: @Composable (item: T, first: Boolean, actions: Modifier, handle: @Composable () -> Unit) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val heights = remember { HashMap<String, Int>() }
    val ids = items.map(id)
    val onDone by rememberUpdatedState(onOrder)
    val order = remember(list) {
        RowOrder(heights, list, scope, onSwap = { haptics.performHapticFeedback(HapticFeedbackType.SegmentTick) }) { onDone(it) }
    }
    order.sync(ids)
    val edge = with(LocalDensity.current) { 72.dp.toPx() }
    LaunchedEffect(order, order.dragged != null) { if (order.dragged != null) order.scrollAlong(edge) }
    val byId = items.associateBy(id)
    val up = stringResource(Res.string.move_up)
    val down = stringResource(Res.string.move_down)
    Column {
        order.ids.forEachIndexed { i, rowId ->
            val item = byId[rowId] ?: return@forEachIndexed
            key(rowId) {
                val lifted = order.dragged == rowId
                Box(
                    Modifier
                        .zIndex(if (lifted) 1f else 0f)
                        .onSizeChanged { heights[rowId] = it.height }
                        .graphicsLayer { translationY = order.offsetOf(rowId) }
                        .then(if (lifted) Modifier.lifted(MaterialTheme.colorScheme.surfaceContainerHighest) else Modifier),
                ) {
                    val actions = Modifier.semantics {
                        customActions = listOfNotNull(
                            CustomAccessibilityAction(up) { order.move(rowId, -1) }.takeIf { i > 0 },
                            CustomAccessibilityAction(down) { order.move(rowId, +1) }.takeIf { i < order.ids.lastIndex },
                        )
                    }
                    row(item, i == 0, actions) {
                        if (order.ids.size > 1) {
                            DragHandle(order, rowId) { haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) }
                        }
                    }
                }
            }
        }
    }
}

/** A background that is wider than the row, as far as the card has room. */
private fun Modifier.lifted(color: Color) = drawBehind {
    val more = 12.dp.toPx()
    drawRoundRect(color, Offset(-more, 0f), Size(size.width + 2 * more, size.height), CornerRadius(16.dp.toPx()))
}

@Composable
private fun DragHandle(order: RowOrder, rowId: String, onStart: () -> Unit) {
    var place by remember { mutableStateOf<LayoutCoordinates?>(null) }
    Box(
        Modifier
            .size(48.dp)
            .onGloballyPositioned { place = it }
            .pointerInput(order, rowId) {
                detectVerticalDragGestures(
                    onDragStart = { at ->
                        onStart()
                        order.start(rowId, place?.takeIf { it.isAttached }?.localToRoot(at)?.y ?: 0f)
                    },
                    onDragEnd = order::drop,
                    onDragCancel = order::drop,
                ) { change, by ->
                    change.consume()
                    order.drag(by)
                }
            },
        Alignment.Center,
    ) { Icon(Icons.Rounded.DragHandle, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
}

/** The order of some rows, and how far each one is from its place while one of them is dragged. */
@Stable
private class RowOrder(
    private val heights: Map<String, Int>,
    private val list: LazyListState,
    private val scope: CoroutineScope,
    private val onSwap: () -> Unit,
    private val onDone: (List<String>) -> Unit,
) {
    var ids by mutableStateOf(emptyList<String>())
        private set
    var dragged by mutableStateOf<String?>(null)
        private set

    /** How far the finger has pulled the row from its place. */
    private var pulled by mutableFloatStateOf(0f)
    private var finger = 0f
    private val shifts = mutableStateMapOf<String, Float>()
    private val moving = HashMap<String, Job>()
    private var saved = emptyList<String>()

    /** The order as it is stored. Usually the one just chosen here; any other one ends what was going on. */
    fun sync(stored: List<String>) {
        if (stored == saved) return
        saved = stored
        if (stored == ids) return
        ids = stored
        dragged = null
        moving.values.forEach { it.cancel() }
        moving.clear()
        shifts.clear()
    }

    fun offsetOf(id: String): Float {
        if (id != dragged) return shifts[id] ?: 0f
        // The first and the last row have nowhere further to go.
        val i = ids.indexOf(id)
        return pulled.coerceIn(if (i == 0) 0f else -Float.MAX_VALUE, if (i == ids.lastIndex) 0f else Float.MAX_VALUE)
    }

    fun start(id: String, y: Float) {
        moving.remove(id)?.cancel()
        shifts.remove(id)
        dragged = id
        pulled = 0f
        finger = y
    }

    fun drag(by: Float) {
        finger += by
        pull(by)
    }

    fun drop() {
        val id = dragged ?: return
        val from = offsetOf(id)
        dragged = null
        slide(id, from)
        save()
    }

    /** One place up or down, without dragging. False when there is no such place. */
    fun move(id: String, by: Int): Boolean {
        val from = ids.indexOf(id)
        if (from < 0 || from + by !in ids.indices) return false
        ids = ids.toMutableList().apply { add(from + by, removeAt(from)) }
        save()
        return true
    }

    /** Scrolls the list for as long as the finger is near its top or bottom. */
    suspend fun scrollAlong(edge: Float) {
        while (true) {
            withFrameNanos { }
            val info = list.layoutInfo
            val above = info.beforeContentPadding + edge - finger
            val below = finger - (info.viewportSize.height - edge)
            val speed = when {
                above > 0 -> -above.coerceAtMost(edge) / edge
                below > 0 -> below.coerceAtMost(edge) / edge
                else -> 0f
            }
            // The row stays under the finger while the others go past.
            if (speed != 0f) pull(list.scrollBy(speed * edge / SCROLL_FRAMES))
        }
    }

    private fun pull(by: Float) {
        val id = dragged ?: return
        pulled += by
        val own = heights[id] ?: return
        while (true) {
            val i = ids.indexOf(id)
            val step = if (pulled > 0) 1 else -1
            val other = ids.getOrNull(i + step) ?: return
            val height = heights[other] ?: return
            if (pulled * step <= height / 2f) return
            ids = ids.toMutableList().apply { add(i + step, removeAt(i)) }
            pulled -= step * height
            slide(other, step * own + (shifts[other] ?: 0f))
            onSwap()
        }
    }

    /** Brings a row to its place from [from] pixels away. */
    private fun slide(id: String, from: Float) {
        moving.remove(id)?.cancel()
        shifts[id] = from
        moving[id] = scope.launch {
            animate(from, 0f) { value, _ -> shifts[id] = value }
            shifts.remove(id)
        }
    }

    private fun save() {
        if (ids != saved) onDone(ids)
    }

    private companion object {
        /** Frames to scroll by the height of the edge at full speed. */
        const val SCROLL_FRAMES = 8
    }
}
