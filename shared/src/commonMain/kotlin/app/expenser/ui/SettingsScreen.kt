package app.expenser.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.EventRepeat
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoveDown
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import app.expenser.data.ExpenserRepository
import app.expenser.data.UpdateChecker
import app.expenser.data.UpdateResult
import app.expenser.domain.CsvFile
import app.expenser.domain.Keypad
import app.expenser.domain.Money
import app.expenser.domain.UpdateInfo
import app.expenser.resources.Res
import app.expenser.resources.amount
import app.expenser.resources.app_lock
import app.expenser.resources.app_lock_hint
import app.expenser.resources.app_lock_unavailable
import app.expenser.resources.budgets_section
import app.expenser.resources.carry_budget
import app.expenser.resources.carry_budget_hint
import app.expenser.resources.categories
import app.expenser.resources.check_updates
import app.expenser.resources.data_encrypted
import app.expenser.resources.data_not_encrypted
import app.expenser.resources.goals
import app.expenser.resources.goals_hint
import app.expenser.resources.not_set
import app.expenser.resources.notifications_blocked
import app.expenser.resources.overall_budget
import app.expenser.resources.overall_budget_hint
import app.expenser.resources.planning_section
import app.expenser.resources.recurring_entries
import app.expenser.resources.remind_budgets
import app.expenser.resources.remind_budgets_hint
import app.expenser.resources.remind_recurring
import app.expenser.resources.remind_recurring_hint
import app.expenser.resources.reminders_section
import app.expenser.resources.remove_budget
import app.expenser.resources.save
import app.expenser.resources.security_section
import app.expenser.resources.settings
import app.expenser.resources.tags
import app.expenser.resources.tags_hint
import app.expenser.resources.unlock_title
import app.expenser.resources.update_auto
import app.expenser.resources.update_auto_hint
import app.expenser.resources.update_available
import app.expenser.resources.update_checking
import app.expenser.resources.update_failed
import app.expenser.resources.update_latest
import app.expenser.resources.updates_section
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
    onRecurring: () -> Unit,
    onGoals: () -> Unit,
    onTags: () -> Unit,
    onImport: (CsvFile) -> Unit,
    onReports: () -> Unit,
    onUpdateFound: (UpdateInfo) -> Unit = {},
    encrypted: Boolean? = null,
    atData: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val authenticator = rememberAuthenticator()
    val notifications = rememberNotificationAccess()
    val overall by repository.settingFlow(ExpenserRepository.OVERALL_BUDGET_KEY).collectAsState(initial = null)
    val carry by repository.settingFlow(ExpenserRepository.BUDGET_CARRY_KEY).collectAsState(initial = null)
    val lockOn by repository.settingFlow(ExpenserRepository.LOCK_KEY).collectAsState(initial = null)
    val autoUpdate by repository.settingFlow(ExpenserRepository.UPDATE_AUTO_KEY).collectAsState(initial = null)
    var checkState by remember { mutableStateOf<UpdateResult?>(null) }
    var checking by remember { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current
    var editBudget by remember { mutableStateOf(false) }
    var lockAvailable by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(Unit) { lockAvailable = authenticator.isAvailable() }

    val unlockTitle = stringResource(Res.string.unlock_title)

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
                    stringResource(Res.string.overall_budget),
                    subtitle = overall?.toLongOrNull()?.let { moneyCompact(it) } ?: stringResource(Res.string.not_set),
                    leading = { SettingIcon(Icons.Rounded.Savings) },
                    onClick = { editBudget = true },
                )
                Divider()
                SwitchRow(
                    stringResource(Res.string.carry_budget),
                    checked = !carry.isNullOrEmpty(),
                    subtitle = stringResource(Res.string.carry_budget_hint),
                    leading = { SettingIcon(Icons.Rounded.MoveDown) },
                ) { on -> scope.launch { repository.setBudgetCarry(on, today()) } }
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
                val turnOn: (String, Boolean) -> Unit = { key, on ->
                    scope.launch {
                        if (!on || notifications.request()) repository.putSetting(key, if (on) "1" else "0")
                        else snackbar.showSnackbar(getString(Res.string.notifications_blocked))
                    }
                }
                ReminderRow(
                    repository, ExpenserRepository.REMIND_BUDGETS_KEY, Icons.Rounded.Notifications,
                    stringResource(Res.string.remind_budgets), stringResource(Res.string.remind_budgets_hint), turnOn,
                )
                Divider()
                ReminderRow(
                    repository, ExpenserRepository.REMIND_RECURRING_KEY, Icons.Rounded.EventRepeat,
                    stringResource(Res.string.remind_recurring), stringResource(Res.string.remind_recurring_hint), turnOn,
                )
            }
        }
        item("data") { DataSection(repository, snackbar, onReports, onImport) }
        item("security") {
            SectionCard {
                SectionTitle(stringResource(Res.string.security_section))
                val enabled = lockOn == "1"
                SwitchRow(
                    stringResource(Res.string.app_lock),
                    checked = enabled,
                    subtitle = stringResource(if (lockAvailable == false && !enabled) Res.string.app_lock_unavailable else Res.string.app_lock_hint),
                    enabled = enabled || lockAvailable == true,
                    leading = { SettingIcon(Icons.Rounded.Lock) },
                ) { on ->
                    // Turning the lock on or off both require a successful unlock first.
                    authenticator.authenticate(unlockTitle) { ok ->
                        if (ok) scope.launch { repository.putSetting(ExpenserRepository.LOCK_KEY, if (on) "1" else "0") }
                    }
                }
                if (encrypted != null) {
                    Spacer(Modifier.height(4.dp))
                    Note(stringResource(if (encrypted) Res.string.data_encrypted else Res.string.data_not_encrypted))
                }
            }
        }
        item("updates") {
            SectionCard {
                SectionTitle(stringResource(Res.string.updates_section))
                val result = checkState
                NavRow(
                    stringResource(Res.string.check_updates),
                    subtitle = when {
                        checking -> stringResource(Res.string.update_checking)
                        result is UpdateResult.Available -> stringResource(Res.string.update_available, result.info.version)
                        result == UpdateResult.UpToDate -> stringResource(Res.string.update_latest)
                        result == UpdateResult.Failed -> stringResource(Res.string.update_failed)
                        else -> null
                    },
                    leading = { SettingIcon(Icons.Rounded.SystemUpdate) },
                    onClick = {
                        if (checking) return@NavRow
                        if (result is UpdateResult.Available) {
                            uriHandler.openUri(result.info.apkUrl)
                            return@NavRow
                        }
                        checking = true
                        scope.launch {
                            val r = UpdateChecker.check(appVersion)
                            checkState = r
                            checking = false
                            if (r is UpdateResult.Available) onUpdateFound(r.info)
                        }
                    },
                )
                Divider()
                SwitchRow(
                    stringResource(Res.string.update_auto),
                    checked = autoUpdate != "0",
                    subtitle = stringResource(Res.string.update_auto_hint),
                    leading = { SettingIcon(Icons.Rounded.Sync) },
                ) { on -> scope.launch { repository.putSetting(ExpenserRepository.UPDATE_AUTO_KEY, if (on) "1" else "0") } }
            }
        }
        item("version") {
            Note(stringResource(Res.string.version, appVersion))
        }
    }

    if (editBudget) {
        var text by remember { mutableStateOf(overall?.toLongOrNull()?.let { Keypad.fromCents(it) }.orEmpty()) }
        val cents = Money.parseCents(text)
        FormDialog(
            stringResource(Res.string.overall_budget), stringResource(Res.string.save),
            onDismiss = { editBudget = false },
            canConfirm = cents != null && cents > 0,
            onConfirm = {
                scope.launch { repository.setOverallBudget(cents) }
                editBudget = false
            },
        ) {
            AmountField(text, { text = it }, stringResource(Res.string.amount), supporting = stringResource(Res.string.overall_budget_hint))
            if (!overall.isNullOrEmpty()) {
                TextButton(onClick = {
                    scope.launch { repository.setOverallBudget(null) }
                    editBudget = false
                }) { Text(stringResource(Res.string.remove_budget)) }
            }
        }
    }
}

@Composable
private fun ReminderRow(
    repository: ExpenserRepository,
    key: String,
    icon: ImageVector,
    title: String,
    hint: String,
    onChange: (key: String, on: Boolean) -> Unit,
) {
    val value by repository.settingFlow(key).collectAsState(initial = null)
    SwitchRow(title, checked = value == "1", subtitle = hint, leading = { SettingIcon(icon) }) { onChange(key, it) }
}
