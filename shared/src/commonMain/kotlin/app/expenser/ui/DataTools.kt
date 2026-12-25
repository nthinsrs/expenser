package app.expenser.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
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
import app.expenser.data.readStart
import app.expenser.domain.ImportFile
import app.expenser.domain.ImportProblem
import app.expenser.domain.ImportReady
import app.expenser.domain.ImportResult
import app.expenser.resources.Res
import app.expenser.resources.auto_done
import app.expenser.resources.auto_failed_now
import app.expenser.resources.auto_file
import app.expenser.resources.auto_file_hint
import app.expenser.resources.auto_folder
import app.expenser.resources.auto_folder_hint
import app.expenser.resources.auto_title
import app.expenser.resources.auto_turn_off
import app.expenser.resources.backup
import app.expenser.resources.backup_done
import app.expenser.resources.backup_failed
import app.expenser.resources.backup_locked_title
import app.expenser.resources.backup_open
import app.expenser.resources.entries_count
import app.expenser.resources.password
import app.expenser.resources.password_body
import app.expenser.resources.password_change
import app.expenser.resources.password_failed
import app.expenser.resources.password_mismatch
import app.expenser.resources.password_remove
import app.expenser.resources.password_removed
import app.expenser.resources.password_repeat
import app.expenser.resources.password_set
import app.expenser.resources.password_short
import app.expenser.resources.password_title
import app.expenser.resources.password_wrong
import app.expenser.resources.photos_count
import app.expenser.resources.restore
import app.expenser.resources.restore_confirm
import app.expenser.resources.restore_done
import app.expenser.resources.restore_done_missing
import app.expenser.resources.restore_done_password
import app.expenser.resources.restore_failed
import app.expenser.resources.restore_from
import app.expenser.resources.restore_merge
import app.expenser.resources.restore_merge_hint
import app.expenser.resources.restore_newer
import app.expenser.resources.restore_replace
import app.expenser.resources.restore_replace_hint
import app.expenser.resources.restore_title
import app.expenser.resources.restore_undone
import app.expenser.resources.restore_unreadable
import app.expenser.resources.save
import app.expenser.resources.save_failed
import app.expenser.resources.undo
import app.expenser.resources.undo_confirm
import app.expenser.resources.undo_restore_body
import app.expenser.resources.undo_restore_title
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** A private copy of everything, written just before a restore or an import so that it can be undone. */
internal const val BEFORE_RESTORE = "before-restore.zip"

/** The copy from before, for as long as the next change can still fail. */
internal const val BEFORE_THAT = "before-restore.old.zip"

/**
 * Keeps a copy of everything, then runs [change], to the end once it has begun. When it fails nothing was changed, and the
 * copy from before the last one that worked is worth keeping. The new copy is in place first, in case the app is ended meanwhile.
 */
internal suspend fun <T> FileAccess.withUndo(repository: ExpenserRepository, change: suspend () -> T): T = withContext(NonCancellable) {
    movePrivate(BEFORE_RESTORE, BEFORE_THAT)
    try {
        writePrivate(BEFORE_RESTORE) { BackupFile.write(repository, it) }
        change()
    } catch (e: Throwable) {
        deletePrivate(BEFORE_RESTORE)
        movePrivate(BEFORE_THAT, BEFORE_RESTORE)
        throw e
    }.also { deletePrivate(BEFORE_THAT) }
}

// Some file apps give a file no type of its own, so anything can be picked; the content is checked.
private val BACKUP_TYPES = listOf("application/zip", "application/octet-stream", "*/*")
private val ANY_TYPE = listOf("*/*")

/** [password] is what it was opened with. On an app that [isEmpty] there is nothing to choose. */
private class Candidate(val file: ReadableFile, val ledger: Ledger, val password: String?, val isEmpty: Boolean)

/** Reads a file to import, off the main thread. */
suspend fun ReadableFile.readImport(): ImportResult {
    // Apart from the threads that everything else runs on: an app that shares a file can keep this waiting.
    val bytes = withContext(Dispatchers.IO) { runCatching { readStart(ImportFile.MAX_BYTES + 1) }.getOrNull() } ?: return ImportProblem.UNREADABLE
    return withContext(Dispatchers.Default) { runCatching { ImportFile.read(bytes) }.getOrDefault(ImportProblem.UNREADABLE) }
}

/** Backing up, restoring and importing: the same in Settings and in the setup of a new app. */
@Stable
class DataTools internal constructor(
    private val repository: ExpenserRepository,
    private val files: FileAccess,
    private val snackbar: SnackbarHostState,
    private val scope: CoroutineScope,
) {
    var busy by mutableStateOf(false)
        private set

    /** The day that the last restore or import can be taken back to. */
    var undoFrom by mutableStateOf<LocalDate?>(null)
        private set

    private var candidate by mutableStateOf<Candidate?>(null)
    private var confirmUndo by mutableStateOf(false)
    private var editPassword by mutableStateOf(false)
    private var choosePlace by mutableStateOf(false)

    /** A backup that has to be opened with a password first; the flag says that one was tried. */
    private var lockedFile by mutableStateOf<Pair<ReadableFile, Boolean>?>(null)

    private suspend fun passwordKey() = BackupKey.decode(repository.setting(ExpenserRepository.PASSWORD_KEY))
    private suspend fun autoPlace() = repository.setting(ExpenserRepository.AUTO_TARGET_KEY)?.takeIf { it.isNotEmpty() }

    /** Null when the place is gone or may not be used any more. */
    suspend fun nameOfPlace(place: String): String? = files.automatic.nameOf(place)

    suspend fun refreshUndo() {
        undoFrom = files.readPrivate(BEFORE_RESTORE)?.let { runCatching { BackupFile.inspect(it) }.getOrNull() }?.let { dateOf(it.writtenAt) }
    }

    private suspend fun say(message: StringResource) {
        val text = getString(message)
        // More than a few words take longer to read.
        snackbar.showSnackbar(text, duration = if (text.length > 45) SnackbarDuration.Long else SnackbarDuration.Short)
    }

    /** Runs one backup or restore at a time and explains what went wrong. */
    private fun run(failed: StringResource = Res.string.restore_failed, block: suspend () -> Unit) {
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
                say(failed)
            } finally {
                busy = false
            }
        }
    }

    /** What was chosen is done to the end, also when the screen closes meanwhile. */
    private suspend fun <T> finish(block: suspend () -> T): T = withContext(NonCancellable) { block() }

    fun backUp() = run(failed = Res.string.backup_failed) {
        val key = passwordKey()
        val name = "expenser-backup-${today()}." + AutoBackup.extension(key != null)
        val result = files.save(
            name, if (key == null) "application/zip" else "application/octet-stream",
            onSaved = { repository.putSetting(ExpenserRepository.LAST_BACKUP_KEY, today().toString()) },
        ) { BackupFile.write(repository, it, key) }
        busy = false
        if (result == SaveResult.SAVED) {
            say(Res.string.backup_done)
        } else if (result == SaveResult.FAILED) {
            say(Res.string.backup_failed)
        }
    }

    /** The system's file picker is open, or about to be: a double tap must not open a second one. */
    private var isChoosing = false

    private fun choose(types: List<String>, onChosen: suspend (ReadableFile) -> Unit) {
        if (busy || isChoosing) return
        isChoosing = true
        scope.launch {
            val file = try { files.open(types) } finally { isChoosing = false }
            if (file != null) onChosen(file)
        }
    }

    /** Asks for a backup file. What is in it is shown before anything changes. */
    fun chooseBackup() = choose(BACKUP_TYPES) { open(it, null) }

    /** Asks for a file with entries. [onRead] shows what is in it. */
    fun chooseImport(onRead: (ImportFile) -> Unit) = choose(ANY_TYPE) { file ->
        busy = true
        val result = try { file.readImport() } finally { busy = false }
        when (result) {
            is ImportReady -> onRead(result.file)
            // In the wrong place, but it is clear what it is for.
            ImportProblem.BACKUP -> open(file, null)
            is ImportProblem -> say(result.message)
        }
    }

    fun changePassword() { editPassword = true }
    fun chooseAutomatic() { choosePlace = true }
    fun askUndo() { confirmUndo = true }

    private suspend fun undo() {
        val file = files.readPrivate(BEFORE_RESTORE) ?: return
        finish {
            BackupFile.restore(repository, file, RestoreMode.REPLACE)
            // The copy can be weeks old.
            repository.generateRecurring(today())
            files.deletePrivate(BEFORE_RESTORE)
            refreshUndo()
            // It came with the backup that was taken back.
            if (repository.setting(ExpenserRepository.PASSWORD_RESTORED_KEY) == "1" && repository.isEmpty()) storePassword(null)
        }
        busy = false
        say(Res.string.restore_undone)
    }

    private fun restore(chosen: Candidate, mode: RestoreMode) = run {
        val (result, protects) = finish {
            val result = try {
                files.withUndo(repository) { BackupFile.restore(repository, chosen.file, mode) }
            } finally {
                refreshUndo()
            }
            repository.generateRecurring(today())
            // The data moved to this phone, so what protected it does, too.
            val protects = chosen.isEmpty && chosen.password != null && passwordKey() == null &&
                runCatching { storePassword(chosen.password, isRestored = true) }.isSuccess
            result to protects
        }
        busy = false
        val message = when {
            result.missingReceipts > 0 -> Res.string.restore_done_missing
            protects -> Res.string.restore_done_password
            else -> Res.string.restore_done
        }
        val answer = snackbar.showSnackbar(getString(message), getString(Res.string.undo), duration = SnackbarDuration.Long)
        if (answer == SnackbarResult.ActionPerformed) undo()
    }

    private fun open(file: ReadableFile, password: String?) = run {
        try {
            val plain = BackupFile.unlock(file, passwordKey(), password)
            candidate = Candidate(plain, BackupFile.inspect(plain), password, repository.isEmpty())
        } catch (e: BackupException) {
            if (e.problem != BackupProblem.WRONG_PASSWORD) throw e
            lockedFile = file to (password != null)
        }
    }

    private suspend fun storePassword(password: String?, isRestored: Boolean = false) {
        val key = password?.let { BackupFile.keyFrom(it) }
        files.setDatabasePassword(key)
        repository.putSetting(ExpenserRepository.PASSWORD_KEY, key?.encode().orEmpty())
        repository.putSetting(ExpenserRepository.PASSWORD_RESTORED_KEY, if (isRestored) "1" else "")
    }

    private fun setPassword(password: String?) = run(failed = Res.string.password_failed) {
        finish { storePassword(password) }
        busy = false
        say(if (password != null) Res.string.password_set else Res.string.password_removed)
    }

    private fun startAutomatic(choose: suspend AutomaticBackupAccess.() -> String?) = run(failed = Res.string.auto_failed_now) {
        val places = files.automatic
        val before = autoPlace()
        val place = places.choose() ?: return@run
        val now = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
        val worked = finish {
            val worked = AutoBackup.run(repository, places.target(place), now, always = true) == AutoBackup.Outcome.SAVED
            if (worked) repository.putSetting(ExpenserRepository.AUTO_TARGET_KEY, place)
            (if (worked) before else place)?.takeIf { before != place }?.let(places::release)
            worked
        }
        busy = false
        say(if (worked) Res.string.auto_done else Res.string.auto_failed_now)
    }

    private fun stopAutomatic() = run(failed = Res.string.save_failed) {
        finish {
            val place = autoPlace()
            repository.putSetting(ExpenserRepository.AUTO_TARGET_KEY, "")
            place?.let(files.automatic::release)
        }
    }

    /** What has to be asked along the way. */
    @Composable
    internal fun Dialogs() {
        if (editPassword) {
            val key by repository.settingFlow(ExpenserRepository.PASSWORD_KEY).collectAsState(initial = null)
            PasswordDialog(
                isSet = !key.isNullOrEmpty(),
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
        if (choosePlace) {
            val place by repository.settingFlow(ExpenserRepository.AUTO_TARGET_KEY).collectAsState(initial = null)
            PlaceDialog(
                isOn = !place.isNullOrEmpty(), canTurnOff = !busy,
                onDismiss = { choosePlace = false },
                onFolder = { choosePlace = false; startAutomatic { chooseFolder() } },
                onFile = { choosePlace = false; startAutomatic { chooseFile("expenser-auto.expenser") } },
                onTurnOff = { choosePlace = false; stopAutomatic() },
            )
        }
        candidate?.let { chosen ->
            RestoreDialog(chosen.ledger, canChoose = !chosen.isEmpty, onDismiss = { candidate = null }) { mode ->
                candidate = null
                // Nothing of what was only set up here may win over the backup.
                restore(chosen, if (chosen.isEmpty) RestoreMode.REPLACE else mode)
            }
        }
        if (confirmUndo) {
            ConfirmDialog(
                stringResource(Res.string.undo_restore_title), stringResource(Res.string.undo_restore_body), stringResource(Res.string.undo_confirm),
                onDismiss = { confirmUndo = false },
            ) {
                confirmUndo = false
                run { undo() }
            }
        }
    }
}

/** The tools, with their dialogs over the screen that uses them. */
@Composable
fun rememberDataTools(repository: ExpenserRepository, snackbar: SnackbarHostState): DataTools {
    val files = rememberFileAccess()
    val scope = rememberCoroutineScope()
    val tools = remember(repository, files, snackbar) { DataTools(repository, files, snackbar, scope) }
    tools.Dialogs()
    return tools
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
    FormDialog(stringResource(if (isSet) Res.string.password_change else Res.string.password_title), stringResource(Res.string.save), onDismiss, canConfirm = ready, onConfirm = { onSet(first) }) {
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
}

@Composable
private fun UnlockDialog(tried: Boolean, onDismiss: () -> Unit, onOpen: (String) -> Unit) {
    var password by remember { mutableStateOf("") }
    FormDialog(
        stringResource(Res.string.backup_locked_title), stringResource(Res.string.backup_open), onDismiss,
        canConfirm = password.isNotEmpty(), onConfirm = { onOpen(password) },
    ) {
        PasswordField(
            password, { password = it }, stringResource(Res.string.password),
            error = if (tried && password.isEmpty()) stringResource(Res.string.password_wrong) else null,
            onDone = { if (password.isNotEmpty()) onOpen(password) },
        )
    }
}

@Composable
private fun PlaceDialog(isOn: Boolean, canTurnOff: Boolean, onDismiss: () -> Unit, onFolder: () -> Unit, onFile: () -> Unit, onTurnOff: () -> Unit) {
    FormDialog(
        stringResource(Res.string.auto_title), confirm = if (isOn) stringResource(Res.string.auto_turn_off) else null, onDismiss,
        canConfirm = canTurnOff, onConfirm = onTurnOff,
    ) {
        NavRow(
            stringResource(Res.string.auto_file), stringResource(Res.string.auto_file_hint),
            leading = { SettingIcon(Icons.Rounded.CloudUpload) }, onClick = onFile,
        )
        NavRow(
            stringResource(Res.string.auto_folder), stringResource(Res.string.auto_folder_hint),
            leading = { SettingIcon(Icons.Rounded.Folder) }, onClick = onFolder,
        )
    }
}

@Composable
private fun RestoreDialog(ledger: Ledger, canChoose: Boolean, onDismiss: () -> Unit, onRestore: (RestoreMode) -> Unit) {
    var mode by remember { mutableStateOf(RestoreMode.MERGE) }
    FormDialog(stringResource(Res.string.restore_title), stringResource(Res.string.restore_confirm), onDismiss, onConfirm = { onRestore(mode) }) {
        Text(stringResource(Res.string.restore_from, formatDate(dateOf(ledger.writtenAt))))
        Text("• " + pluralStringResource(Res.plurals.entries_count, ledger.entryCount, ledger.entryCount.toString()))
        if (ledger.receiptCount > 0) {
            Text("• " + pluralStringResource(Res.plurals.photos_count, ledger.receiptCount, ledger.receiptCount.toString()))
        }
        if (canChoose) Column(Modifier.padding(top = 16.dp).selectableGroup()) {
            ModeRow(mode == RestoreMode.MERGE, stringResource(Res.string.restore_merge), stringResource(Res.string.restore_merge_hint)) {
                mode = RestoreMode.MERGE
            }
            ModeRow(mode == RestoreMode.REPLACE, stringResource(Res.string.restore_replace), stringResource(Res.string.restore_replace_hint)) {
                mode = RestoreMode.REPLACE
            }
        }
    }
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
            Note(hint)
        }
    }
}
