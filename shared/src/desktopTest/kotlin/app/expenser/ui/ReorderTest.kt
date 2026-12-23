package app.expenser.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReorderTest {
    private var saved by mutableStateOf(emptyList<String>())
    private val orders = mutableListOf<List<String>>()
    private val list = LazyListState()

    /** Rows of 60 pixels with their handle at the right, on a screen of 400 by 600. */
    private fun rows(count: Int, use: (send: (PointerEventType, Float) -> Unit, settle: (Int) -> Unit) -> Unit) {
        saved = ('a'..'z').take(count).map { it.toString() }
        val scene = ImageComposeScene(400, 600) {
            ExpenserTheme {
                LazyColumn(Modifier.fillMaxWidth(), state = list) {
                    item {
                        ReorderableRows(saved, { it }, list, onOrder = { orders += it; saved = it }) { _, _, _, handle ->
                            Box(Modifier.fillMaxWidth().height(60.dp), Alignment.CenterEnd) { handle() }
                        }
                    }
                }
            }
        }
        try {
            var time = 0L
            fun settle(frames: Int) = repeat(frames) { scene.render(time); time += 16_000_000L; Thread.sleep(1) }
            settle(5)
            use({ type, y -> scene.sendPointerEvent(type, Offset(376f, y)); settle(2) }, ::settle)
        } finally {
            scene.close()
        }
    }

    @Test fun aRowGoesWhereItIsLetGo() = rows(5) { send, settle ->
        // From the first row to the middle of the third.
        send(PointerEventType.Press, 30f)
        for (y in 40..160 step 10) send(PointerEventType.Move, y.toFloat())
        assertEquals(emptyList(), orders, "nothing is stored on the way")
        send(PointerEventType.Release, 160f)
        assertEquals(listOf(listOf("b", "c", "a", "d", "e")), orders)
        settle(60)
        // And back up past the first one, further than there is room.
        send(PointerEventType.Press, 150f)
        for (y in 140 downTo -40 step 10) send(PointerEventType.Move, y.toFloat())
        send(PointerEventType.Release, -40f)
        assertEquals(listOf("a", "b", "c", "d", "e"), orders.last())
        assertEquals(2, orders.size)
    }

    @Test fun aRowPutBackChangesNothing() = rows(5) { send, _ ->
        send(PointerEventType.Press, 90f)
        for (y in 100..200 step 10) send(PointerEventType.Move, y.toFloat())
        for (y in 200 downTo 90 step 10) send(PointerEventType.Move, y.toFloat())
        send(PointerEventType.Release, 90f)
        assertEquals(emptyList(), orders)
    }

    @Test fun theListScrollsAlongAtItsEdge() = rows(20) { send, settle ->
        send(PointerEventType.Press, 30f)
        for (y in 40..590 step 50) send(PointerEventType.Move, y.toFloat())
        settle(200)
        send(PointerEventType.Release, 590f)
        assertTrue(!list.canScrollForward, "the end of the list is reached")
        assertEquals("a", orders.single().last())
        assertEquals(('b'..'t').map { it.toString() }, orders.single().dropLast(1), "the others keep their order")
    }
}
