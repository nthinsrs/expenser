package app.expenser.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK
import android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.os.PersistableBundle
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.DialogProperties

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private const val ALLOWED = BIOMETRIC_WEAK or DEVICE_CREDENTIAL

@Composable
actual fun rememberAuthenticator(): Authenticator {
    val context = LocalContext.current
    return remember(context) {
        object : Authenticator {
            override suspend fun isAvailable(): Boolean =
                context.getSystemService(BiometricManager::class.java).canAuthenticate(ALLOWED) == BiometricManager.BIOMETRIC_SUCCESS

            override fun authenticate(title: String, onResult: (Boolean) -> Unit) {
                val answer = object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onResult(true)
                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = onResult(false)
                }
                BiometricPrompt.Builder(context).setTitle(title).setAllowedAuthenticators(ALLOWED).build()
                    .authenticate(CancellationSignal(), context.mainExecutor, answer)
            }

            override fun openSettings() {
                runCatching { context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) }
            }
        }
    }
}

@Composable
actual fun rememberTextSharing(): TextSharing {
    val context = LocalContext.current
    return remember(context) {
        object : TextSharing {
            override fun share(text: String): Boolean = runCatching {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                // This app takes text files, so the system would list it, too.
                val self = ComponentName(context.packageName, "app.expenser.ShareActivity")
                context.startActivity(Intent.createChooser(send, null).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(self)))
            }.isSuccess

            override fun copy(text: String): Boolean {
                val clip = ClipData.newPlainText(null, text)
                // Keeps the amounts out of the preview of what was copied.
                clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
                return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
            }
        }
    }
}

@Composable
actual fun rememberLicenceReader(): (String) -> String {
    val assets = LocalContext.current.assets
    return { name -> assets.open(name).use { it.readBytes().decodeToString() } }
}

actual fun sinceBootMs(): Long = SystemClock.elapsedRealtime()

@Composable
actual fun HideInRecents(hidden: Boolean) {
    val activity = LocalContext.current.findActivity() ?: return
    DisposableEffect(activity, hidden) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            activity.setRecentsScreenshotEnabled(!hidden)
        } else if (hidden) {
            // Before Android 13 there is no switch for the recent-apps picture alone; this one also blocks screenshots.
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose {}
    }
}

actual val FullScreenDialog = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
