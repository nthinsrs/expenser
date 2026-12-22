package app.expenser.desktop

import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Image
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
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

private val appIcon: BitmapPainter? = Thread.currentThread().contextClassLoader
    .getResourceAsStream("expenser.png")
    ?.use { BitmapPainter(Image.makeFromEncoded(it.readAllBytes()).toComposeImageBitmap()) }

fun main() {
    val repository = ExpenserRepository(createDesktopDatabase())
    application {
        val navigator = remember { Navigator() }
        Window(
            onCloseRequest = ::exitApplication,
            title = "Expenser",
            icon = appIcon,
            state = rememberWindowState(size = DpSize(480.dp, 900.dp)),
            onPreviewKeyEvent = {
                when {
                    it.type != KeyEventType.KeyDown -> false
                    it.key == Key.Escape -> navigator.back()
                    it.key == Key.N && it.isCtrlPressed -> { navigator.newEntry(); true }
                    else -> false
                }
            },
            onKeyEvent = { navigator.keys?.invoke(it) ?: false },
        ) {
            App(repository, navigator, appVersion = System.getProperty("expenser.version").orEmpty())
        }
    }
}
