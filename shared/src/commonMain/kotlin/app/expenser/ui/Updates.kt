package app.expenser.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import app.expenser.data.ExpenserRepository
import app.expenser.data.InstallProblem
import app.expenser.data.UpdateState
import app.expenser.data.Updater
import app.expenser.resources.Res
import app.expenser.resources.check_updates
import app.expenser.resources.ok
import app.expenser.resources.update_allow_body
import app.expenser.resources.update_allow_button
import app.expenser.resources.update_allow_title
import app.expenser.resources.update_auto
import app.expenser.resources.update_auto_hint
import app.expenser.resources.update_available
import app.expenser.resources.update_banner
import app.expenser.resources.update_blocked
import app.expenser.resources.update_browser
import app.expenser.resources.update_browser_hint
import app.expenser.resources.update_checking
import app.expenser.resources.update_done
import app.expenser.resources.update_downloading
import app.expenser.resources.update_failed
import app.expenser.resources.update_install
import app.expenser.resources.update_installing
import app.expenser.resources.update_later
import app.expenser.resources.update_latest
import app.expenser.resources.update_news
import app.expenser.resources.update_no_space
import app.expenser.resources.update_not_downloaded
import app.expenser.resources.update_not_installed
import app.expenser.resources.update_ready
import app.expenser.resources.update_try_again
import app.expenser.resources.updates_section
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.stringResource

/** The permission to install apps, which Android wants before an app may update itself. */
interface InstallAccess {
    fun isGranted(): Boolean

    /** Opens the system's screen for it. True when it was switched on. */
    suspend fun request(): Boolean
}

@Composable
expect fun rememberInstallAccess(): InstallAccess

/** What the screens need to show and start an update. */
class UpdateControl(
    val state: UpdateState,
    /** The new version was put off for today. */
    val hidden: Boolean,
    /** The version this app was updated to since the last time it was open, with what is new in it. */
    val news: Pair<String, String>?,
    val check: () -> Unit,
    val install: () -> Unit,
    val hide: () -> Unit,
    val dismissNews: () -> Unit,
) {
    /** Whether the month page has something to say about updates. */
    val hasNews: Boolean
        get() = when (state) {
            is UpdateState.Downloading, is UpdateState.Installing -> true
            is UpdateState.Found -> !hidden || news != null
            else -> news != null
        }
}

/** Follows [updater] and shows the one explanation that installing may need. */
@Composable
fun rememberUpdateControl(updater: Updater?, repository: ExpenserRepository, appVersion: String, day: LocalDate): UpdateControl {
    val state by (updater?.state ?: NOTHING).collectAsState()
    val scope = rememberCoroutineScope()
    val store = rememberStoring()
    val access = rememberInstallAccess()
    val stored by repository.settingFlow(ExpenserRepository.UPDATE_NEWS_KEY).collectAsState(initial = null)
    var explain by remember { mutableStateOf(false) }
    // Stored, or it would be forgotten with the app lock and at the next start.
    val later by repository.settingFlow(ExpenserRepository.UPDATE_LATER_KEY).collectAsState(initial = LOADING)
    val offer = "${(state as? UpdateState.Found)?.info?.version} $day"
    val language = currentLanguage()
    // Kept for after the update, when this version of the app is gone.
    LaunchedEffect((state as? UpdateState.Found)?.info, language) {
        // On a full phone only the news is missing later.
        (state as? UpdateState.Found)?.let { runCatching { repository.putSetting(ExpenserRepository.UPDATE_NEWS_KEY, it.info.version + "\n" + it.info.notes(language)) } }
    }
    if (explain) {
        FormDialog(
            stringResource(Res.string.update_allow_title), stringResource(Res.string.update_allow_button),
            onDismiss = { explain = false },
            onConfirm = {
                explain = false
                scope.launch { if (access.request()) updater?.update() }
            },
        ) { Text(stringResource(Res.string.update_allow_body)) }
    }
    return UpdateControl(
        state,
        news = stored?.split('\n', limit = 2)?.takeIf { it.size == 2 && it[0] == appVersion }?.let { it[0] to it[1] },
        hidden = later == LOADING || later == offer,
        check = { scope.launch { updater?.check(fetch = false) } },
        install = { if (access.isGranted()) scope.launch { updater?.update() } else explain = true },
        hide = { store { repository.putSetting(ExpenserRepository.UPDATE_LATER_KEY, offer) } },
        dismissNews = { store { repository.putSetting(ExpenserRepository.UPDATE_NEWS_KEY, "") } },
    )
}

private val NOTHING = MutableStateFlow<UpdateState>(UpdateState.Idle)

/** At the top of the month: what there is to know about a new version. Nothing most of the time. */
@Composable
fun UpdateBanner(control: UpdateControl) {
    val state = control.state
    val later = stringResource(Res.string.update_later)
    var readNews by remember { mutableStateOf(false) }
    val news = control.news
    if (readNews && news != null) {
        FormDialog(stringResource(Res.string.update_news), stringResource(Res.string.ok), onDismiss = control.dismissNews, dismiss = null, onConfirm = control.dismissNews) {
            Text(news.second)
        }
    }
    when {
        state is UpdateState.Downloading || state is UpdateState.Installing -> Banner(updateText(state).orEmpty())
        state is UpdateState.Found && !control.hidden -> Banner(
            if (state.failed) updateText(state).orEmpty() else stringResource(Res.string.update_banner, state.info.version),
            later to control.hide,
            stringResource(if (state.failed) Res.string.update_try_again else Res.string.update_install) to control.install,
        )
        news != null -> Banner(
            stringResource(Res.string.update_done, news.first),
            stringResource(Res.string.ok) to control.dismissNews,
            stringResource(Res.string.update_news) to { readNews = true },
        )
    }
}

private val UpdateState.failed: Boolean
    get() = this is UpdateState.CheckFailed || (this as? UpdateState.Available)?.failed == true || (this as? UpdateState.Ready)?.problem != null

@Composable
private fun updateText(state: UpdateState): String? = when (state) {
    UpdateState.Idle -> null
    UpdateState.Checking -> stringResource(Res.string.update_checking)
    UpdateState.UpToDate -> stringResource(Res.string.update_latest)
    UpdateState.CheckFailed -> stringResource(Res.string.update_failed)
    is UpdateState.Available -> if (state.failed) stringResource(Res.string.update_not_downloaded) else stringResource(Res.string.update_available, state.info.version)
    is UpdateState.Ready -> when (state.problem) {
        null -> stringResource(Res.string.update_ready, state.info.version)
        InstallProblem.BLOCKED -> stringResource(Res.string.update_blocked)
        InstallProblem.NO_SPACE -> stringResource(Res.string.update_no_space)
        InstallProblem.FAILED -> stringResource(Res.string.update_not_installed)
    }
    is UpdateState.Downloading -> stringResource(Res.string.update_downloading, state.info.version, state.percent.toString())
    is UpdateState.Installing -> stringResource(Res.string.update_installing, state.info.version)
}

/** The updates card in Settings. */
@Composable
fun UpdateSection(repository: ExpenserRepository, control: UpdateControl) {
    val store = rememberStoring()
    val uriHandler = LocalUriHandler.current
    val automatic by repository.settingFlow(ExpenserRepository.UPDATE_AUTO_KEY).collectAsState(initial = null)
    val state = control.state
    val found = state as? UpdateState.Found
    SectionCard {
        SectionTitle(stringResource(Res.string.updates_section))
        NavRow(
            stringResource(if (found == null) Res.string.check_updates else Res.string.update_install),
            subtitle = updateText(state),
            leading = { SettingIcon(Icons.Rounded.SystemUpdate) },
            onClick = if (found == null) control.check else control.install,
        )
        if (found != null && found.info.notes(currentLanguage()).isNotBlank()) {
            Note(found.info.notes(currentLanguage()), Modifier.padding(start = RowIcon + 16.dp, bottom = 12.dp))
        }
        if (found != null && state.failed) {
            Divider()
            NavRow(
                stringResource(Res.string.update_browser),
                subtitle = stringResource(Res.string.update_browser_hint),
                leading = { SettingIcon(Icons.Rounded.Download) },
            ) { runCatching { uriHandler.openUri(found.info.apkUrl) } }
        }
        Divider()
        SwitchRow(
            stringResource(Res.string.update_auto),
            checked = automatic != "0",
            subtitle = stringResource(Res.string.update_auto_hint),
            leading = { SettingIcon(Icons.Rounded.Sync) },
        ) { on -> store { repository.putSetting(ExpenserRepository.UPDATE_AUTO_KEY, if (on) "1" else "0") } }
    }
}
