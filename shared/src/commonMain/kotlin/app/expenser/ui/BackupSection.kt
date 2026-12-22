package app.expenser.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.SettingsBackupRestore
import androidx.compose.material3.AlertDialog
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
import app.expenser.data.BackupException
import app.expenser.data.BackupFile
import app.expenser.data.BackupProblem
import app.expenser.data.ExpenserRepository
import app.expenser.data.Ledger
import app.expenser.data.ReadableFile
import app.expenser.data.RestoreMode
import app.expenser.resources.Res
import app.expenser.resources.backup
import app.expenser.resources.backup_done
import app.expenser.resources.backup_failed
import app.expenser.resources.backup_last
import app.expenser.resources.backup_never
import app.expenser.resources.cancel
import app.expenser.resources.data_section
import app.expenser.resources.entries_count
import app.expenser.resources.files_not_encrypted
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
import app.expenser.resources.undo
import app.expenser.resources.undo_restore
import app.expenser.resources.undo_restore_body
import app.expenser.resources.undo_restore_hint
import app.expenser.resources.undo_restore_title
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
                say(if (e.problem == BackupProblem.NEWER_VERSION) Res.string.restore_newer else Res.string.restore_unreadable)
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
                    val result = files.save("expenser-backup-${today()}.zip", "application/zip") { BackupFile.write(repository, it) }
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
        Divider()
        NavRow(
            stringResource(Res.string.restore),
            subtitle = stringResource(Res.string.restore_hint),
            leading = { SettingIcon(Icons.Rounded.Restore) },
            onClick = { run { files.openBackup()?.let { candidate = Candidate(it, BackupFile.inspect(it)) } } },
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
            stringResource(Res.string.files_not_encrypted),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
