package app.expenser.ui

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

actual val isAndroid: Boolean = true

@Composable
actual fun rememberFileExporter(): FileExporter {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<Pair<String, (Boolean?) -> Unit>?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        val (content, callback) = pending ?: return@rememberLauncherForActivityResult
        pending = null
        if (uri == null) {
            callback(null)
            return@rememberLauncherForActivityResult
        }
        val ok = runCatching {
            context.contentResolver.openOutputStream(uri)?.use { it.write(("\uFEFF" + content).toByteArray(Charsets.UTF_8)) } != null
        }.getOrDefault(false)
        callback(ok)
    }
    return remember(launcher) {
        FileExporter { name, _, content, onResult ->
            pending = content to onResult
            launcher.launch(name)
        }
    }
}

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
        }
    }
}
