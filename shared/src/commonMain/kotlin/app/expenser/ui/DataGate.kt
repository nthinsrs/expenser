package app.expenser.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.KeyOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import app.expenser.resources.cancel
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
                Button(onRetry, Modifier.fillMaxWidth().height(52.dp), shape = MaterialTheme.shapes.medium) { Text(stringResource(Res.string.try_again)) }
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
        Spacer(Modifier.height(16.dp))
        Button(::submit, Modifier.fillMaxWidth().height(52.dp), enabled = password.isNotEmpty() && !checking, shape = MaterialTheme.shapes.medium) {
            Text(stringResource(if (checking) Res.string.password_checking else Res.string.open_data))
        }
    }
}

/** Opening takes a moment only once, when the database of an older version is encrypted. */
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
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(32.dp),
            Arrangement.Center,
            Alignment.CenterHorizontally,
        ) {
            Box(Modifier.size(88.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), Alignment.Center) {
                Icon(icon, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Spacer(Modifier.height(24.dp))
            Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            Text(
                body,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 480.dp),
            )
            Spacer(Modifier.height(32.dp))
            Column(Modifier.widthIn(max = 360.dp)) {
                actions()
                Spacer(Modifier.height(8.dp))
                OutlinedButton({ confirm = true }, Modifier.fillMaxWidth().height(52.dp), shape = MaterialTheme.shapes.medium) {
                    Text(stringResource(Res.string.start_again))
                }
            }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(Res.string.start_again_title)) },
            text = { Text(stringResource(Res.string.start_again_body)) },
            confirmButton = { TextButton({ confirm = false; onStartAgain() }) { Text(stringResource(Res.string.start_again)) } },
            dismissButton = { TextButton({ confirm = false }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
}
