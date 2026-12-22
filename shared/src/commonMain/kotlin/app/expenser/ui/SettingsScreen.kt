package app.expenser.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.EventRepeat
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.expenser.data.ExpenserRepository
import app.expenser.data.UpdateChecker
import app.expenser.data.UpdateResult
import app.expenser.domain.Keypad
import app.expenser.domain.Money
import app.expenser.domain.UpdateInfo
import app.expenser.resources.Res
import app.expenser.resources.app_lock
import app.expenser.resources.app_lock_hint_android
import app.expenser.resources.app_lock_hint_desktop
import app.expenser.resources.app_lock_unavailable
import app.expenser.resources.budgets_section
import app.expenser.resources.cancel
import app.expenser.resources.categories
import app.expenser.resources.check_updates
import app.expenser.resources.clear
import app.expenser.resources.data_encrypted
import app.expenser.resources.data_not_encrypted
import app.expenser.resources.not_set
import app.expenser.resources.notifications_blocked
import app.expenser.resources.overall_budget
import app.expenser.resources.overall_budget_hint
import app.expenser.resources.recurring_entries
import app.expenser.resources.remind_budgets
import app.expenser.resources.remind_budgets_hint
import app.expenser.resources.remind_recurring
import app.expenser.resources.remind_recurring_hint
import app.expenser.resources.reminders_section
import app.expenser.resources.save
import app.expenser.resources.security_section
import app.expenser.resources.settings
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
    val lockOn by repository.settingFlow(ExpenserRepository.LOCK_KEY).collectAsState(initial = null)
    val autoUpdate by repository.settingFlow(ExpenserRepository.UPDATE_AUTO_KEY).collectAsState(initial = null)
    var checkState by remember { mutableStateOf<UpdateResult?>(null) }
    var checking by remember { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current
    var editBudget by remember { mutableStateOf(false) }
    var lockAvailable by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(Unit) { lockAvailable = authenticator.isAvailable() }

    val unlockTitle = stringResource(Res.string.unlock_title)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = { BackTopBar(stringResource(Res.string.settings), onBack) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            // The reminders come before the data where there are any.
            state = rememberLazyListState(if (!atData) 0 else if (notifications.supported) 2 else 1),
            contentPadding = PaddingValues(16.dp, padding.calculateTopPadding() + 4.dp, 16.dp, padding.calculateBottomPadding() + 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item("budgets") {
                SectionCard(Modifier.widthIn(max = 640.dp)) {
                    SectionLabel(stringResource(Res.string.budgets_section))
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
                    NavRow(
                        stringResource(Res.string.recurring_entries),
                        leading = { SettingIcon(Icons.Rounded.Repeat) },
                        onClick = onRecurring,
                    )
                }
            }
            if (notifications.supported) {
                item("reminders") {
                    SectionCard(Modifier.widthIn(max = 640.dp)) {
                        SectionLabel(stringResource(Res.string.reminders_section))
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
            }
            item("data") { DataSection(repository, snackbar, onReports) }
            item("security") {
                SectionCard(Modifier.widthIn(max = 640.dp)) {
                    SectionLabel(stringResource(Res.string.security_section))
                    val enabled = lockOn == "1"
                    NavRow(
                        stringResource(Res.string.app_lock),
                        subtitle = when {
                            lockAvailable == false && !enabled -> stringResource(Res.string.app_lock_unavailable)
                            isAndroid -> stringResource(Res.string.app_lock_hint_android)
                            else -> stringResource(Res.string.app_lock_hint_desktop)
                        },
                        leading = { SettingIcon(Icons.Rounded.Lock) },
                        trailing = {
                            Switch(
                                checked = enabled,
                                enabled = enabled || lockAvailable == true,
                                onCheckedChange = null,
                            )
                        },
                        onClick = {
                            if (!enabled && lockAvailable != true) return@NavRow
                            // Turning the lock on or off both require a successful unlock first.
                            authenticator.authenticate(unlockTitle) { ok ->
                                if (ok) scope.launch { repository.putSetting(ExpenserRepository.LOCK_KEY, if (enabled) "0" else "1") }
                            }
                        },
                    )
                    if (encrypted != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(if (encrypted) Res.string.data_encrypted else Res.string.data_not_encrypted),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            item("updates") {
                SectionCard(Modifier.widthIn(max = 640.dp)) {
                    SectionLabel(stringResource(Res.string.updates_section))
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
                                uriHandler.openUri(if (isAndroid) result.info.apkUrl else result.info.msiUrl ?: result.info.apkUrl)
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
                    val auto = autoUpdate != "0"
                    NavRow(
                        stringResource(Res.string.update_auto),
                        subtitle = stringResource(Res.string.update_auto_hint),
                        leading = { SettingIcon(Icons.Rounded.Sync) },
                        trailing = { Switch(checked = auto, onCheckedChange = null) },
                        onClick = { scope.launch { repository.putSetting(ExpenserRepository.UPDATE_AUTO_KEY, if (auto) "0" else "1") } },
                    )
                }
            }
            item("version") {
                Text(
                    stringResource(Res.string.version, appVersion),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    if (editBudget) {
        var text by remember { mutableStateOf(overall?.toLongOrNull()?.let { Keypad.fromCents(it) }.orEmpty()) }
        val cents = Money.parseCents(text)
        AlertDialog(
            onDismissRequest = { editBudget = false },
            title = { Text(stringResource(Res.string.overall_budget)) },
            text = { AmountField(text, { text = it }, stringResource(Res.string.overall_budget), supporting = stringResource(Res.string.overall_budget_hint)) },
            confirmButton = {
                TextButton(enabled = cents != null && cents > 0, onClick = {
                    scope.launch { repository.putSetting(ExpenserRepository.OVERALL_BUDGET_KEY, cents.toString()) }
                    editBudget = false
                }) { Text(stringResource(Res.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    if (overall != null) scope.launch { repository.putSetting(ExpenserRepository.OVERALL_BUDGET_KEY, "") }
                    editBudget = false
                }) { Text(stringResource(if (overall.isNullOrEmpty()) Res.string.cancel else Res.string.clear)) }
            },
        )
    }
}

@Composable
internal fun SectionLabel(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(bottom = 4.dp))
}

@Composable
internal fun Divider() = HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

@Composable
internal fun SettingIcon(icon: ImageVector) {
    Box(
        Modifier.size(40.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(22.dp)) }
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
    val on = value == "1"
    NavRow(
        title,
        subtitle = hint,
        leading = { SettingIcon(icon) },
        trailing = { Switch(checked = on, onCheckedChange = null) },
        onClick = { onChange(key, !on) },
    )
}
