package app.expenser.ui

import androidx.compose.runtime.Composable

/** Saves text to a file the user picks. [onResult] gets true when written, false on failure, null if cancelled. */
fun interface FileExporter {
    fun export(suggestedName: String, mimeType: String, content: String, onResult: (Boolean?) -> Unit)
}

@Composable
expect fun rememberFileExporter(): FileExporter

/** Device authentication: biometrics or screen lock on Android, Windows Hello on desktop. */
interface Authenticator {
    /** Whether the device can authenticate at all. May do a quick check the first time. */
    suspend fun isAvailable(): Boolean

    /** Shows the system prompt. [onResult] is true only on success. */
    fun authenticate(title: String, onResult: (Boolean) -> Unit)
}

@Composable
expect fun rememberAuthenticator(): Authenticator

/** True on Android (affects a few labels). */
expect val isAndroid: Boolean
