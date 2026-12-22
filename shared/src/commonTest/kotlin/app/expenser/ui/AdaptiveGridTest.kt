package app.expenser.ui

import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

class AdaptiveGridTest {
    @Test fun fitsAsManyCellsAsTheWidthAllows() {
        assertEquals(6, gridColumns(379.dp, 48.dp, 8.dp)) // 411 dp phone
        assertEquals(6, gridColumns(328.dp, 48.dp, 8.dp)) // 360 dp phone, an exact fit
        assertEquals(5, gridColumns(288.dp, 48.dp, 8.dp)) // 320 dp phone
        assertEquals(11, gridColumns(608.dp, 48.dp, 8.dp)) // widest content column
    }

    @Test fun neverBelowOneColumn() {
        assertEquals(1, gridColumns(20.dp, 48.dp, 8.dp))
    }
}
