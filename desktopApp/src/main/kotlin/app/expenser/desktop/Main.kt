package app.expenser.desktop

import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import app.expenser.data.ExpenserRepository
import app.expenser.data.createDesktopDatabase
import app.expenser.ui.App
import app.expenser.ui.Navigator

fun main() {
    val repository = ExpenserRepository(createDesktopDatabase())
    application {
        val navigator = remember { Navigator() }
        Window(
            onCloseRequest = ::exitApplication,
            title = "Expenser",
            state = rememberWindowState(size = DpSize(480.dp, 900.dp)),
            onPreviewKeyEvent = {
                if (it.type == KeyEventType.KeyDown && it.key == Key.Escape) navigator.back() else false
            },
        ) {
            App(repository, navigator)
        }
    }
}
