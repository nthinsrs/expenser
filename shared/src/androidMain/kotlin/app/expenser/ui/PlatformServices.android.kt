package app.expenser.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

private tailrec fun Context.findActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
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
                BiometricManager.from(context).canAuthenticate(ALLOWED) == BiometricManager.BIOMETRIC_SUCCESS

            override fun authenticate(title: String, onResult: (Boolean) -> Unit) {
                val activity = context.findActivity() ?: return onResult(false)
                val prompt = BiometricPrompt(
                    activity,
                    ContextCompat.getMainExecutor(activity),
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onResult(true)
                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = onResult(false)
                    },
                )
                val info = BiometricPrompt.PromptInfo.Builder()
                    .setTitle(title)
                    .setAllowedAuthenticators(ALLOWED)
                    .build()
                prompt.authenticate(info)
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
