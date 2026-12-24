package app.expenser.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(InternalComposeUiApi::class)
class FormScreenTest {
    /** A photo that is being taken would be lost if the form were built again. */
    @Test fun turningThePhoneKeepsWhatIsInTheForm() {
        var size by mutableStateOf(DpSize(400.dp, 800.dp))
        var isBeside = false
        val events = mutableListOf<String>()
        val scene = ImageComposeScene(900, 900) {
            ExpenserTheme {
                Box(Modifier.requiredSize(size)) {
                    FormScreen("Form", {}, canSave = true, rememberSaver(), {}, aboveSave = { beside -> isBeside = beside }) {
                        DisposableEffect(Unit) {
                            events += "in"
                            onDispose { events += "out" }
                        }
                        Text("Field")
                    }
                }
            }
        }
        try {
            var time = 0L
            fun settle() = repeat(5) { scene.render(time); time += 50_000_000L }
            settle()
            assertEquals(false, isBeside)
            size = DpSize(800.dp, 400.dp)
            settle()
            assertEquals(true to listOf("in"), isBeside to events.toList())
        } finally {
            scene.close()
        }
    }
}
