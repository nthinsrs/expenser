package app.expenser.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import app.expenser.resources.Res
import app.expenser.resources.locked
import app.expenser.resources.unlock
import app.expenser.resources.unlock_title
import org.jetbrains.compose.resources.stringResource

/** Covers the whole app until the user authenticates. Prompts automatically once. */
@Composable
fun LockScreen(onUnlocked: () -> Unit) {
    val authenticator = rememberAuthenticator()
    val title = stringResource(Res.string.unlock_title)
    val prompt = { authenticator.authenticate(title) { ok -> if (ok) onUnlocked() } }
    LaunchedEffect(Unit) { prompt() }
    MessageScreen(Icons.Rounded.Lock, title = stringResource(Res.string.locked)) {
        PrimaryButton(stringResource(Res.string.unlock), prompt)
    }
}
