package app.expenser.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.SettingsBackupRestore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.expenser.data.AutoBackup
import app.expenser.data.BackupException
import app.expenser.data.BackupFile
import app.expenser.data.BackupKey
import app.expenser.data.BackupProblem
import app.expenser.data.ExpenserRepository
import app.expenser.data.Ledger
import app.expenser.data.ReadableFile
import app.expenser.data.RestoreMode
import app.expenser.resources.Res
import app.expenser.resources.auto_backup
import app.expenser.resources.auto_done
import app.expenser.resources.auto_failed_now
import app.expenser.resources.auto_file
import app.expenser.resources.auto_file_hint
import app.expenser.resources.auto_folder
import app.expenser.resources.auto_folder_hint
import app.expenser.resources.auto_off
import app.expenser.resources.auto_on
import app.expenser.resources.auto_problem
import app.expenser.resources.auto_title
import app.expenser.resources.auto_turn_off
import app.expenser.resources.backup
import app.expenser.resources.backup_done
import app.expenser.resources.backup_failed
import app.expenser.resources.backup_last
import app.expenser.resources.backup_locked_title
import app.expenser.resources.backup_never
import app.expenser.resources.backup_open
import app.expenser.resources.backup_password
import app.expenser.resources.cancel
import app.expenser.resources.data_section
import app.expenser.resources.entries_count
import app.expenser.resources.files_not_encrypted
import app.expenser.resources.files_reports_not_encrypted
import app.expenser.resources.password
import app.expenser.resources.password_body
import app.expenser.resources.password_change
import app.expenser.resources.password_mismatch
import app.expenser.resources.password_off
import app.expenser.resources.password_on
import app.expenser.resources.password_remove
import app.expenser.resources.password_removed
import app.expenser.resources.password_repeat
import app.expenser.resources.password_set
import app.expenser.resources.password_short
import app.expenser.resources.password_title
import app.expenser.resources.password_wrong
import app.expenser.resources.photos_count
import app.expenser.resources.reports
import app.expenser.resources.reports_hint
import app.expenser.resources.restore
import app.expenser.resources.restore_confirm
import app.expenser.resources.restore_done
import app.expenser.resources.restore_done_missing
import app.expenser.resources.restore_failed
import app.expenser.resources.restore_from
import app.expenser.resources.restore_hint
import app.expenser.resources.restore_merge
import app.expenser.resources.restore_merge_hint
import app.expenser.resources.restore_newer
import app.expenser.resources.restore_replace
import app.expenser.resources.restore_replace_hint
import app.expenser.resources.restore_title
import app.expenser.resources.restore_undone
import app.expenser.resources.restore_unreadable
import app.expenser.resources.save
import app.expenser.resources.undo
import app.expenser.resources.undo_restore
import app.expenser.resources.undo_restore_body
import app.expenser.resources.undo_restore_hint
import app.expenser.resources.undo_restore_title
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** A private copy of everything, written just before a restore so that it can be undone. */
private const val BEFORE_RESTORE = "before-restore.zip"

private class Candidate(val file: ReadableFile, val ledger: Ledger)

/** Reports, backup and restore in Settings. */
@Composable
fun DataSection(repository: ExpenserRepository, snackbar: SnackbarHostState, onReports: () -> Unit) {
    val scope = rememberCoroutineScope()
    val files = rememberFileAccess()
    val lastBackup by repository.settingFlow(ExpenserRepository.LAST_BACKUP_KEY).collectAsState(initial = "")
    var busy by remember { mutableStateOf(false) }
    var candidate by remember { mutableStateOf<Candidate?>(null) }
    var undoFrom by remember { mutableStateOf<LocalDate?>(null) }
    var confirmUndo by remember { mutableStateOf(false) }
    val passwordKey by repository.settingFlow(ExpenserRepository.PASSWORD_KEY).collectAsState(initial = null)
    val autoPlace by repository.settingFlow(ExpenserRepository.AUTO_TARGET_KEY).collectAsState(initial = null)
    val autoFailed by repository.settingFlow(ExpenserRepository.AUTO_FAILED_KEY).collectAsState(initial = null)
    var autoName by remember { mutableStateOf<String?>("") }
    LaunchedEffect(autoPlace) { autoName = autoPlace?.takeIf { it.isNotEmpty() }?.let { files.automatic?.nameOf(it) } }
    val hasPassword = !passwordKey.isNullOrEmpty()
    var editPassword by remember { mutableStateOf(false) }
    var choosePlace by remember { mutableStateOf(false) }
    /** A backup that has to be opened with a password first; the flag says that one was tried. */
    var lockedFile by remember { mutableStateOf<Pair<ReadableFile, Boolean>?>(null) }

    suspend fun refreshUndo() {
        undoFrom = files.readPrivate(BEFORE_RESTORE)?.let { runCatching { BackupFile.inspect(it) }.getOrNull() }?.let { dateOf(it.writtenAt) }
    }
    LaunchedEffect(Unit) { refreshUndo() }

    suspend fun say(message: StringResource) {
        snackbar.showSnackbar(getString(message))
    }

    /** Runs one backup or restore at a time and explains what went wrong. */
    fun run(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: BackupException) {
                busy = false
                say(
                    when (e.problem) {
                        BackupProblem.NEWER_VERSION -> Res.string.restore_newer
                        BackupProblem.WRONG_PASSWORD -> Res.string.password_wrong
                        BackupProblem.UNREADABLE -> Res.string.restore_unreadable
                    },
                )
            } catch (_: Exception) {
                busy = false
                say(Res.string.restore_failed)
            } finally {
                busy = false
            }
        }
    }

    suspend fun undo() {
        val file = files.readPrivate(BEFORE_RESTORE) ?: return
        BackupFile.restore(repository, file, RestoreMode.REPLACE)
        files.deletePrivate(BEFORE_RESTORE)
        refreshUndo()
        busy = false
        say(Res.string.restore_undone)
    }

    fun restore(chosen: Candidate, mode: RestoreMode) = run {
        files.writePrivate(BEFORE_RESTORE) { BackupFile.write(repository, it) }
        val result = try {
            BackupFile.restore(repository, chosen.file, mode)
        } catch (e: Exception) {
            // Nothing was changed, so there is nothing to undo.
            files.deletePrivate(BEFORE_RESTORE)
            throw e
        } finally {
            refreshUndo()
        }
        repository.generateRecurring(today())
        busy = false
        val message = if (result.missingReceipts > 0) Res.string.restore_done_missing else Res.string.restore_done
        val answer = snackbar.showSnackbar(getString(message), getString(Res.string.undo), duration = SnackbarDuration.Long)
        if (answer == SnackbarResult.ActionPerformed) undo()
    }

    fun open(file: ReadableFile, password: String?) = run {
        try {
            val plain = BackupFile.unlock(file, BackupKey.decode(passwordKey), password)
            candidate = Candidate(plain, BackupFile.inspect(plain))
        } catch (e: BackupException) {
            if (e.problem != BackupProblem.WRONG_PASSWORD) throw e
            lockedFile = file to (password != null)
        }
    }

    fun setPassword(password: String?) = run {
        val key = password?.let { BackupFile.keyFrom(it) }
        files.setDatabasePassword(key)
        repository.putSetting(ExpenserRepository.PASSWORD_KEY, key?.encode().orEmpty())
        busy = false
        say(if (key != null) Res.string.password_set else Res.string.password_removed)
    }

    fun startAutomatic(places: AutomaticBackupAccess, choose: suspend () -> String?) = run {
        val place = choose() ?: return@run
        val now = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
        if (AutoBackup.run(repository, places.target(place), now, always = true) == AutoBackup.Outcome.SAVED) {
            autoPlace?.takeIf { it.isNotEmpty() && it != place }?.let(places::release)
            repository.putSetting(ExpenserRepository.AUTO_TARGET_KEY, place)
            busy = false
            say(Res.string.auto_done)
        } else {
            if (place != autoPlace) places.release(place)
            busy = false
            say(Res.string.auto_failed_now)
        }
    }

    SectionCard(Modifier.widthIn(max = 640.dp)) {
        SectionLabel(stringResource(Res.string.data_section))
        NavRow(
            stringResource(Res.string.reports),
            subtitle = stringResource(Res.string.reports_hint),
            leading = { SettingIcon(Icons.Rounded.Description) },
            onClick = onReports,
        )
        Divider()
        NavRow(
            stringResource(Res.string.backup),
            subtitle = when (val last = lastBackup) {
                "" -> null
                null -> stringResource(Res.string.backup_never)
                else -> stringResource(Res.string.backup_last, formatDate(LocalDate.parse(last)))
            },
            leading = { SettingIcon(Icons.Rounded.Save) },
            onClick = {
                run {
                    val key = BackupKey.decode(passwordKey)
                    val name = "expenser-backup-${today()}." + AutoBackup.extension(key != null)
                    val result = files.save(name, if (key == null) "application/zip" else "application/octet-stream") { BackupFile.write(repository, it, key) }
                    busy = false
                    if (result == SaveResult.SAVED) {
                        repository.putSetting(ExpenserRepository.LAST_BACKUP_KEY, today().toString())
                        say(Res.string.backup_done)
                    } else if (result == SaveResult.FAILED) {
                        say(Res.string.backup_failed)
                    }
                }
            },
        )
        files.automatic?.let {
            val on = !autoPlace.isNullOrEmpty()
            Divider()
            NavRow(
                stringResource(Res.string.auto_backup),
                subtitle = when {
                    !on -> stringResource(Res.string.auto_off)
                    autoFailed == "1" || autoName == null -> stringResource(Res.string.auto_problem)
                    else -> stringResource(Res.string.auto_on, autoName.orEmpty())
                },
                leading = { SettingIcon(Icons.Rounded.CloudUpload) },
                onClick = { choosePlace = true },
            )
        }
        Divider()
        NavRow(
            stringResource(Res.string.backup_password),
            subtitle = stringResource(if (hasPassword) Res.string.password_on else Res.string.password_off),
            leading = { SettingIcon(Icons.Rounded.Key) },
            onClick = { editPassword = true },
        )
        Divider()
        NavRow(
            stringResource(Res.string.restore),
            subtitle = stringResource(Res.string.restore_hint),
            leading = { SettingIcon(Icons.Rounded.Restore) },
            onClick = {
                if (!busy) scope.launch { files.openBackup()?.let { open(it, null) } }
            },
        )
        undoFrom?.let { date ->
            Divider()
            NavRow(
                stringResource(Res.string.undo_restore),
                subtitle = stringResource(Res.string.undo_restore_hint, formatDate(date)),
                leading = { SettingIcon(Icons.Rounded.SettingsBackupRestore) },
                onClick = { confirmUndo = true },
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(if (hasPassword) Res.string.files_reports_not_encrypted else Res.string.files_not_encrypted),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp))
    }

    if (editPassword) {
        PasswordDialog(
            isSet = hasPassword,
            onDismiss = { editPassword = false },
            onRemove = { editPassword = false; setPassword(null) },
            onSet = { editPassword = false; setPassword(it) },
        )
    }
    lockedFile?.let { (file, tried) ->
        UnlockDialog(tried, onDismiss = { lockedFile = null }) { password ->
            lockedFile = null
            open(file, password)
        }
    }
    files.automatic?.takeIf { choosePlace }?.let { places ->
        PlaceDialog(
            isOn = !autoPlace.isNullOrEmpty(),
            onDismiss = { choosePlace = false },
            onFolder = { choosePlace = false; startAutomatic(places) { places.chooseFolder() } },
            onFile = { choosePlace = false; startAutomatic(places) { places.chooseFile("expenser-auto.expenser") } },
            onTurnOff = {
                choosePlace = false
                scope.launch {
                    autoPlace?.let(places::release)
                    repository.putSetting(ExpenserRepository.AUTO_TARGET_KEY, "")
                }
            },
        )
    }

    candidate?.let { chosen ->
        RestoreDialog(chosen.ledger, onDismiss = { candidate = null }) { mode ->
            candidate = null
            restore(chosen, mode)
        }
    }
    if (confirmUndo) {
        AlertDialog(
            onDismissRequest = { confirmUndo = false },
            title = { Text(stringResource(Res.string.undo_restore_title)) },
            text = { Text(stringResource(Res.string.undo_restore_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmUndo = false
                    run { undo() }
                }) { Text(stringResource(Res.string.undo_restore)) }
            },
            dismissButton = { TextButton(onClick = { confirmUndo = false }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
}

private fun dateOf(epochMs: Long): LocalDate = Instant.fromEpochMilliseconds(epochMs).toLocalDateTime(TimeZone.currentSystemDefault()).date

private const val MIN_PASSWORD = 8

@Composable
private fun PasswordDialog(isSet: Boolean, onDismiss: () -> Unit, onRemove: () -> Unit, onSet: (String) -> Unit) {
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    val ready = first.length >= MIN_PASSWORD && first == second
    // From the first character that is different, so the message does not show while typing.
    val differs = !first.startsWith(second)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (isSet) Res.string.password_change else Res.string.password_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(Res.string.password_body))
                Spacer(Modifier.height(16.dp))
                PasswordField(first, { first = it }, stringResource(Res.string.password), supporting = stringResource(Res.string.password_short))
                Spacer(Modifier.height(8.dp))
                PasswordField(
                    second, { second = it }, stringResource(Res.string.password_repeat),
                    error = if (differs) stringResource(Res.string.password_mismatch) else null,
                    onDone = { if (ready) onSet(first) },
                )
                if (isSet) TextButton(onClick = onRemove) { Text(stringResource(Res.string.password_remove)) }
            }
        },
        confirmButton = { TextButton(onClick = { onSet(first) }, enabled = ready) { Text(stringResource(Res.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

@Composable
private fun UnlockDialog(tried: Boolean, onDismiss: () -> Unit, onOpen: (String) -> Unit) {
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.backup_locked_title)) },
        text = {
            PasswordField(
                password, { password = it }, stringResource(Res.string.password),
                error = if (tried && password.isEmpty()) stringResource(Res.string.password_wrong) else null,
                onDone = { if (password.isNotEmpty()) onOpen(password) },
            )
        },
        confirmButton = { TextButton(onClick = { onOpen(password) }, enabled = password.isNotEmpty()) { Text(stringResource(Res.string.backup_open)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

@Composable
private fun PlaceDialog(isOn: Boolean, onDismiss: () -> Unit, onFolder: () -> Unit, onFile: () -> Unit, onTurnOff: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.auto_title)) },
        text = {
            Column {
                NavRow(
                    stringResource(Res.string.auto_file), stringResource(Res.string.auto_file_hint),
                    leading = { SettingIcon(Icons.Rounded.CloudUpload) }, onClick = onFile,
                )
                NavRow(
                    stringResource(Res.string.auto_folder), stringResource(Res.string.auto_folder_hint),
                    leading = { SettingIcon(Icons.Rounded.Folder) }, onClick = onFolder,
                )
            }
        },
        confirmButton = { if (isOn) TextButton(onClick = onTurnOff) { Text(stringResource(Res.string.auto_turn_off)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

@Composable
private fun RestoreDialog(ledger: Ledger, onDismiss: () -> Unit, onRestore: (RestoreMode) -> Unit) {
    var mode by remember { mutableStateOf(RestoreMode.MERGE) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.restore_title)) },
        text = {
            Column(Modifier.selectableGroup()) {
                Text(stringResource(Res.string.restore_from, formatDate(dateOf(ledger.writtenAt))))
                Text("• " + pluralStringResource(Res.plurals.entries_count, ledger.entryCount, ledger.entryCount.toString()))
                if (ledger.receiptCount > 0) {
                    Text("• " + pluralStringResource(Res.plurals.photos_count, ledger.receiptCount, ledger.receiptCount.toString()))
                }
                Spacer(Modifier.height(16.dp))
                ModeRow(mode == RestoreMode.MERGE, stringResource(Res.string.restore_merge), stringResource(Res.string.restore_merge_hint)) {
                    mode = RestoreMode.MERGE
                }
                ModeRow(mode == RestoreMode.REPLACE, stringResource(Res.string.restore_replace), stringResource(Res.string.restore_replace_hint)) {
                    mode = RestoreMode.REPLACE
                }
            }
        },
        confirmButton = { TextButton(onClick = { onRestore(mode) }) { Text(stringResource(Res.string.restore_confirm)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

@Composable
private fun ModeRow(selected: Boolean, title: String, hint: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, onClick = null, modifier = Modifier.padding(end = 16.dp))
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            Text(hint, style = MaterialTheme.typography.bodySmall)
        }
    }
}
