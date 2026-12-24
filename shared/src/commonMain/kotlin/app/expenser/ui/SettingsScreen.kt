package app.expenser.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.EditCalendar
import androidx.compose.material.icons.rounded.EventRepeat
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import app.expenser.data.ExpenserRepository
import app.expenser.domain.ImportFile
import app.expenser.resources.Res
import app.expenser.resources.app_lock
import app.expenser.resources.app_lock_hint
import app.expenser.resources.app_lock_unavailable
import app.expenser.resources.budgets
import app.expenser.resources.budgets_hint
import app.expenser.resources.budgets_section
import app.expenser.resources.categories
import app.expenser.resources.data_encrypted
import app.expenser.resources.data_not_encrypted
import app.expenser.resources.goals
import app.expenser.resources.goals_hint
import app.expenser.resources.notifications_blocked
import app.expenser.resources.planning_section
import app.expenser.resources.recurring_entries
import app.expenser.resources.remind_budgets
import app.expenser.resources.remind_budgets_hint
import app.expenser.resources.remind_missing
import app.expenser.resources.remind_missing_hint
import app.expenser.resources.remind_recurring
import app.expenser.resources.remind_recurring_hint
import app.expenser.resources.reminders_section
import app.expenser.resources.security_section
import app.expenser.resources.settings
import app.expenser.resources.tags
import app.expenser.resources.tags_hint
import app.expenser.resources.version
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

@Composable
fun SettingsScreen(
    repository: ExpenserRepository,
    appVersion: String,
    onBack: () -> Unit,
    onCategories: () -> Unit,
    onBudgets: () -> Unit,
    onRecurring: () -> Unit,
    onGoals: () -> Unit,
    onTags: () -> Unit,
    onImport: (ImportFile) -> Unit,
    onReports: () -> Unit,
    updates: UpdateControl? = null,
    encrypted: Boolean? = null,
    atData: Boolean = false,
) {
    val snackbar = remember { SnackbarHostState() }
    val tools = rememberDataTools(repository, snackbar)

    ListScreen(stringResource(Res.string.settings), onBack, snackbar = snackbar, state = rememberLazyListState(if (atData) 3 else 0)) {
        item("budgets") {
            SectionCard {
                SectionTitle(stringResource(Res.string.budgets_section))
                NavRow(
                    stringResource(Res.string.categories),
                    leading = { SettingIcon(Icons.Rounded.Category) },
                    onClick = onCategories,
                )
                Divider()
                NavRow(
                    stringResource(Res.string.budgets),
                    subtitle = stringResource(Res.string.budgets_hint),
                    leading = { SettingIcon(Icons.Rounded.Savings) },
                    onClick = onBudgets,
                )
            }
        }
        item("planning") {
            SectionCard {
                SectionTitle(stringResource(Res.string.planning_section))
                NavRow(
                    stringResource(Res.string.recurring_entries),
                    leading = { SettingIcon(Icons.Rounded.Repeat) },
                    onClick = onRecurring,
                )
                Divider()
                NavRow(
                    stringResource(Res.string.goals),
                    subtitle = stringResource(Res.string.goals_hint),
                    leading = { SettingIcon(Icons.Rounded.Flag) },
                    onClick = onGoals,
                )
                Divider()
                NavRow(
                    stringResource(Res.string.tags),
                    subtitle = stringResource(Res.string.tags_hint),
                    leading = { SettingIcon(Icons.AutoMirrored.Rounded.Label) },
                    onClick = onTags,
                )
            }
        }
        item("reminders") {
            SectionCard {
                SectionTitle(stringResource(Res.string.reminders_section))
                BudgetAlertsRow(repository, snackbar)
                Divider()
                ReminderRow(
                    repository, snackbar, ExpenserRepository.REMIND_RECURRING_KEY, Icons.Rounded.EventRepeat,
                    stringResource(Res.string.remind_recurring), stringResource(Res.string.remind_recurring_hint),
                )
                Divider()
                ReminderRow(
                    repository, snackbar, ExpenserRepository.REMIND_MISSING_KEY, Icons.Rounded.EditCalendar,
                    stringResource(Res.string.remind_missing), stringResource(Res.string.remind_missing_hint),
                )
            }
        }
        item("data") { DataSection(repository, tools, onReports, onImport) }
        item("security") {
            SectionCard {
                SectionTitle(stringResource(Res.string.security_section))
                AppLockRow(repository)
                if (encrypted != null) {
                    Spacer(Modifier.height(4.dp))
                    Note(stringResource(if (encrypted) Res.string.data_encrypted else Res.string.data_not_encrypted))
                }
            }
        }
        if (updates != null) item("updates") { UpdateSection(repository, updates) }
        item("version") {
            Note(stringResource(Res.string.version, appVersion))
        }
    }
}

@Composable
fun AppLockRow(repository: ExpenserRepository) {
    val scope = rememberCoroutineScope()
    val authenticator = rememberAuthenticator()
    val value by repository.settingFlow(ExpenserRepository.LOCK_KEY).collectAsState(initial = null)
    val available = authenticator.availability()
    val title = stringResource(Res.string.app_lock)
    val isOn = value == "1"
    SwitchRow(
        title,
        checked = isOn,
        subtitle = stringResource(if (available == false && !isOn) Res.string.app_lock_unavailable else Res.string.app_lock_hint),
        enabled = isOn || available == true,
        leading = { SettingIcon(Icons.Rounded.Lock) },
    ) { on ->
        // Turning the lock on or off both require a successful unlock first.
        authenticator.authenticate(title) { ok ->
            if (ok) scope.launch { repository.putSetting(ExpenserRepository.LOCK_KEY, if (on) "1" else "0") }
        }
    }
}

@Composable
fun BudgetAlertsRow(repository: ExpenserRepository, snackbar: SnackbarHostState) = ReminderRow(
    repository, snackbar, ExpenserRepository.REMIND_BUDGETS_KEY, Icons.Rounded.Notifications,
    stringResource(Res.string.remind_budgets), stringResource(Res.string.remind_budgets_hint),
)

@Composable
private fun ReminderRow(repository: ExpenserRepository, snackbar: SnackbarHostState, key: String, icon: ImageVector, title: String, hint: String) {
    val scope = rememberCoroutineScope()
    val notifications = rememberNotificationAccess()
    val value by repository.settingFlow(key).collectAsState(initial = null)
    val isBlocked = value == "1" && !notifications.isAllowed()
    SwitchRow(title, checked = value == "1", subtitle = if (isBlocked) stringResource(Res.string.notifications_blocked) else hint, leading = { SettingIcon(icon) }) { on ->
        scope.launch {
            if (!on || notifications.request()) repository.putSetting(key, if (on) "1" else "0")
            else snackbar.showSnackbar(getString(Res.string.notifications_blocked))
        }
    }
}
