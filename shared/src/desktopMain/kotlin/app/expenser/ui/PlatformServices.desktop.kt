package app.expenser.ui

import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities

actual val isAndroid: Boolean = false

/**
 * Windows Hello through the WinRT UserConsentVerifier, called from Windows PowerShell.
 * No extra native libraries; if PowerShell or Hello is unavailable, the lock cannot be enabled.
 */
private object WindowsHello {
    private const val PRELUDE = """
${'$'}ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Runtime.WindowsRuntime
${'$'}asTask = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object { ${'$'}_.Name -eq 'AsTask' -and ${'$'}_.GetParameters().Count -eq 1 -and ${'$'}_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1' })[0]
function Await(${'$'}op, [Type]${'$'}t) { ${'$'}task = ${'$'}asTask.MakeGenericMethod(${'$'}t).Invoke(${'$'}null, @(${'$'}op)); ${'$'}task.Wait(-1) | Out-Null; ${'$'}task.Result }
${'$'}v = [Windows.Security.Credentials.UI.UserConsentVerifier,Windows.Security.Credentials.UI,ContentType=WindowsRuntime]
"""

    private fun run(script: String, timeoutSeconds: Long): String? = runCatching {
        if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) return null
        val p = ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-Command", PRELUDE + script)
            .redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText().trim()
        if (!p.waitFor(timeoutSeconds, TimeUnit.SECONDS)) { p.destroyForcibly(); null } else out
    }.getOrNull()

    fun available(): Boolean =
        run("(Await (${'$'}v::CheckAvailabilityAsync()) ([Windows.Security.Credentials.UI.UserConsentVerifierAvailability])).ToString()", 20)
            ?.lines()?.lastOrNull()?.trim() == "Available"

    fun verify(message: String): Boolean {
        val safe = message.replace("'", "''")
        return run("(Await (${'$'}v::RequestVerificationAsync('$safe')) ([Windows.Security.Credentials.UI.UserConsentVerificationResult])).ToString()", 180)
            ?.lines()?.lastOrNull()?.trim() == "Verified"
    }
}

@Composable
actual fun rememberAuthenticator(): Authenticator = remember {
    object : Authenticator {
        private var cached: Boolean? = null

        override suspend fun isAvailable(): Boolean =
            cached ?: withContext(Dispatchers.IO) { WindowsHello.available() }.also { cached = it }

        override fun authenticate(title: String, onResult: (Boolean) -> Unit) {
            Thread {
                val ok = WindowsHello.verify(title)
                SwingUtilities.invokeLater { onResult(ok) }
            }.apply { isDaemon = true }.start()
        }
    }
}

@Composable
actual fun HideInRecents(hidden: Boolean) = Unit

@Composable
actual fun rememberNotificationAccess(): NotificationAccess = remember {
    // Nothing runs on Windows while the app is closed, so there would be nobody to send a reminder.
    object : NotificationAccess {
        override val supported = false
        override suspend fun request() = false
    }
}

actual val FullScreenDialog = DialogProperties(usePlatformDefaultWidth = false)
