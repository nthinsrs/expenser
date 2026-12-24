package app.expenser.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.KeyOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.expenser.data.ExpenserRepository
import app.expenser.resources.Res
import app.expenser.resources.data_preparing
import app.expenser.resources.data_unreadable_body
import app.expenser.resources.data_unreadable_title
import app.expenser.resources.enter_password_body
import app.expenser.resources.enter_password_title
import app.expenser.resources.open_data
import app.expenser.resources.password
import app.expenser.resources.password_checking
import app.expenser.resources.password_wrong
import app.expenser.resources.start_again
import app.expenser.resources.start_again_body
import app.expenser.resources.start_again_title
import app.expenser.resources.try_again
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

sealed interface DataState {
    data object Opening : DataState

    /** [encrypted] is false when the database of an older version could not be encrypted yet. */
    class Ready(val repository: ExpenserRepository, val encrypted: Boolean) : DataState

    /** The database came from another phone, or this phone lost its key: the password opens it. */
    class NeedsPassword(val wrong: Boolean) : DataState

    data object Unreadable : DataState
}

/** Shows [content] once the database is open, and a way out when it cannot be opened. */
@Composable
fun DataGate(
    state: DataState,
    onRetry: () -> Unit,
    onPassword: (String) -> Unit,
    onStartAgain: () -> Unit,
    content: @Composable (DataState.Ready) -> Unit,
) {
    when (state) {
        is DataState.Ready -> content(state)
        DataState.Opening -> ExpenserTheme { Preparing() }
        is DataState.NeedsPassword -> ExpenserTheme { EnterPassword(state, onPassword, onStartAgain) }
        DataState.Unreadable -> ExpenserTheme {
            Problem(Icons.Rounded.KeyOff, stringResource(Res.string.data_unreadable_title), stringResource(Res.string.data_unreadable_body), onStartAgain) {
                PrimaryButton(stringResource(Res.string.try_again), onRetry)
            }
        }
    }
}

@Composable
private fun EnterPassword(state: DataState.NeedsPassword, onPassword: (String) -> Unit, onStartAgain: () -> Unit) {
    var password by remember { mutableStateOf("") }
    // Checking takes a second or so. A new state means that the answer is there.
    var checking by remember(state) { mutableStateOf(false) }
    fun submit() {
        if (password.isEmpty() || checking) return
        checking = true
        onPassword(password)
    }
    Problem(Icons.Rounded.Key, stringResource(Res.string.enter_password_title), stringResource(Res.string.enter_password_body), onStartAgain) {
        PasswordField(
            password, { password = it }, stringResource(Res.string.password),
            error = if (state.wrong && !checking) stringResource(Res.string.password_wrong) else null,
            onDone = ::submit,
        )
        PrimaryButton(
            stringResource(if (checking) Res.string.password_checking else Res.string.open_data), ::submit,
            enabled = password.isNotEmpty() && !checking,
        )
    }
}

/** Opening can take a moment: a large database, or one of an older version that is encrypted now. */
@Composable
private fun Preparing() {
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(800)
        slow = true
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        if (!slow) return@Surface
        Column(Modifier.fillMaxSize().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            Spacer(Modifier.height(24.dp))
            Text(stringResource(Res.string.data_preparing), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        }
    }
}

/** A message with something to try, and as a last resort a fresh start. */
@Composable
private fun Problem(icon: ImageVector, title: String, body: String, onStartAgain: () -> Unit, actions: @Composable ColumnScope.() -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    MessageScreen(icon, title, body) {
        actions()
        SecondaryButton(stringResource(Res.string.start_again), { confirm = true })
    }
    if (confirm) {
        ConfirmDialog(
            stringResource(Res.string.start_again_title), stringResource(Res.string.start_again_body), stringResource(Res.string.start_again),
            onDismiss = { confirm = false }, danger = true,
        ) {
            confirm = false
            onStartAgain()
        }
    }
}
