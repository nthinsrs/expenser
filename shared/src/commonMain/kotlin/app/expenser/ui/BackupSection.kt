package app.expenser.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.SettingsBackupRestore
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.expenser.data.ExpenserRepository
import app.expenser.domain.ImportFile
import app.expenser.resources.Res
import app.expenser.resources.auto_backup
import app.expenser.resources.auto_off
import app.expenser.resources.auto_on
import app.expenser.resources.auto_problem
import app.expenser.resources.backup
import app.expenser.resources.backup_last
import app.expenser.resources.backup_never
import app.expenser.resources.backup_password
import app.expenser.resources.data_section
import app.expenser.resources.files_not_encrypted
import app.expenser.resources.files_reports_not_encrypted
import app.expenser.resources.import_from
import app.expenser.resources.import_from_hint
import app.expenser.resources.password_off
import app.expenser.resources.password_on
import app.expenser.resources.reports
import app.expenser.resources.reports_hint
import app.expenser.resources.restore
import app.expenser.resources.restore_hint
import app.expenser.resources.undo_restore
import app.expenser.resources.undo_restore_hint
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.stringResource

/** Reports, backup and import in Settings. */
@Composable
fun DataSection(repository: ExpenserRepository, tools: DataTools, onReports: () -> Unit, onImport: (ImportFile) -> Unit) {
    val lastBackup by repository.settingFlow(ExpenserRepository.LAST_BACKUP_KEY).collectAsState(initial = "")
    val passwordKey by repository.settingFlow(ExpenserRepository.PASSWORD_KEY).collectAsState(initial = null)
    val hasPassword = !passwordKey.isNullOrEmpty()
    LaunchedEffect(tools) { tools.refreshUndo() }

    SectionCard {
        SectionTitle(stringResource(Res.string.data_section))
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
            onClick = tools::backUp,
        )
        Divider()
        AutoBackupRow(repository, tools)
        Divider()
        NavRow(
            stringResource(Res.string.backup_password),
            subtitle = stringResource(if (hasPassword) Res.string.password_on else Res.string.password_off),
            leading = { SettingIcon(Icons.Rounded.Key) },
            onClick = tools::changePassword,
        )
        Divider()
        RestoreRow(tools)
        Divider()
        ImportFileRow(tools, onImport)
        tools.undoFrom?.let { date ->
            Divider()
            NavRow(
                stringResource(Res.string.undo_restore),
                subtitle = stringResource(Res.string.undo_restore_hint, formatDate(date)),
                leading = { SettingIcon(Icons.Rounded.SettingsBackupRestore) },
                onClick = tools::askUndo,
            )
        }
        Spacer(Modifier.height(8.dp))
        Note(stringResource(if (hasPassword) Res.string.files_reports_not_encrypted else Res.string.files_not_encrypted))
        BusyLine(tools)
    }
}

@Composable
fun BusyLine(tools: DataTools) {
    if (tools.busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp))
}

@Composable
fun AutoBackupRow(repository: ExpenserRepository, tools: DataTools) {
    val place by repository.settingFlow(ExpenserRepository.AUTO_TARGET_KEY).collectAsState(initial = null)
    val failed by repository.settingFlow(ExpenserRepository.AUTO_FAILED_KEY).collectAsState(initial = null)
    var name by remember { mutableStateOf<String?>("") }
    LaunchedEffect(place) { name = place?.takeIf { it.isNotEmpty() }?.let { tools.nameOfPlace(it) } }
    NavRow(
        stringResource(Res.string.auto_backup),
        subtitle = when {
            place.isNullOrEmpty() -> stringResource(Res.string.auto_off)
            failed == "1" || name == null -> stringResource(Res.string.auto_problem)
            else -> stringResource(Res.string.auto_on, name.orEmpty())
        },
        leading = { SettingIcon(Icons.Rounded.CloudUpload) },
        onClick = tools::chooseAutomatic,
    )
}

@Composable
fun RestoreRow(tools: DataTools) = NavRow(
    stringResource(Res.string.restore),
    subtitle = stringResource(Res.string.restore_hint),
    leading = { SettingIcon(Icons.Rounded.Restore) },
    onClick = tools::chooseBackup,
)

@Composable
fun ImportFileRow(tools: DataTools, onImport: (ImportFile) -> Unit) = NavRow(
    stringResource(Res.string.import_from),
    subtitle = stringResource(Res.string.import_from_hint),
    leading = { SettingIcon(Icons.Rounded.FileOpen) },
) { tools.chooseImport(onImport) }
