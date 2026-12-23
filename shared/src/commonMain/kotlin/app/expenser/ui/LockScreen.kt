package app.expenser.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import app.expenser.resources.Res
import app.expenser.resources.app_lock_unavailable
import app.expenser.resources.locked
import app.expenser.resources.settings
import app.expenser.resources.unlock
import app.expenser.resources.unlock_title
import org.jetbrains.compose.resources.stringResource

/** Covers the whole app until the user authenticates. Prompts automatically once. */
@Composable
fun LockScreen(onUnlocked: () -> Unit) {
    val authenticator = rememberAuthenticator()
    val title = stringResource(Res.string.unlock_title)
    val prompt = { authenticator.authenticate(title) { ok -> if (ok) onUnlocked() } }
    val available = authenticator.availability()
    LaunchedEffect(available) { if (available == true) prompt() }
    // Without a screen lock on the phone there is nothing to unlock with.
    val without = available == false
    MessageScreen(
        Icons.Rounded.Lock, title = stringResource(Res.string.locked),
        body = if (without) stringResource(Res.string.app_lock_unavailable) else null,
    ) {
        if (without) PrimaryButton(stringResource(Res.string.settings), authenticator::openSettings)
        else PrimaryButton(stringResource(Res.string.unlock), prompt)
    }
}
