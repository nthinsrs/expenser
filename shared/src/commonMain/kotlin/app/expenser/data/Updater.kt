package app.expenser.data

import app.expenser.domain.UpdateInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data object CheckFailed : UpdateState

    /** There is a new version. */
    sealed interface Found : UpdateState {
        val info: UpdateInfo
    }

    data class Available(override val info: UpdateInfo, val failed: Boolean = false) : Found
    data class Downloading(override val info: UpdateInfo, val percent: Int) : Found

    /** Downloaded and checked. */
    data class Ready(override val info: UpdateInfo, val problem: InstallProblem? = null) : Found
    data class Installing(override val info: UpdateInfo) : Found
}

enum class InstallProblem { BLOCKED, NO_SPACE, FAILED }

sealed interface InstallResult {
    data object Done : InstallResult
    data object Cancelled : InstallResult

    /** The system wants to ask the owner first. */
    data object NeedsUser : InstallResult
    data class Failed(val problem: InstallProblem) : InstallResult
}

/** The file of a new version on this device, and the system's installer. */
interface UpdatePackages {
    /** Whether a download costs nothing extra. */
    val isUnmetered: Boolean

    /** True when the file is there and is exactly the one that [info] announces. */
    suspend fun has(info: UpdateInfo): Boolean

    /** True once the whole file is there and has been checked. [onProgress] gets percents. */
    suspend fun download(info: UpdateInfo, onProgress: (Int) -> Unit): Boolean

    /**
     * Replaces this app. On success the system ends the app, so usually nothing is returned.
     * Unless [mayAsk], [InstallResult.NeedsUser] is returned instead of showing the system's question.
     */
    suspend fun install(info: UpdateInfo, mayAsk: Boolean): InstallResult

    /** Removes files of versions that are installed or no longer offered. */
    suspend fun clear()
}

/** Finds, downloads and installs new versions of this app. There is one for the whole app. */
class Updater(
    private val currentVersion: String,
    private val packages: UpdatePackages,
    private val find: suspend (String) -> UpdateResult = UpdateChecker::check,
) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()
    private val busy = Mutex()

    /** Looks for a new version. With [fetch] it is downloaded right away where that costs nothing. */
    suspend fun check(fetch: Boolean) = once {
        val before = _state.value
        if (before !is UpdateState.Found) _state.value = UpdateState.Checking
        _state.value = when (val result = find(currentVersion)) {
            is UpdateResult.Available -> if (packages.has(result.info)) UpdateState.Ready(result.info) else UpdateState.Available(result.info)
            UpdateResult.UpToDate -> UpdateState.UpToDate.also { packages.clear() }
            // Without a connection, what was found before still counts.
            UpdateResult.Failed -> before as? UpdateState.Found ?: UpdateState.CheckFailed
        }
        (_state.value as? UpdateState.Available)?.let { if (fetch && packages.isUnmetered) download(it.info) }
    }

    /** Downloads the version that was found, if that has not been done, and installs it. */
    suspend fun update() = once {
        val info = (_state.value as? UpdateState.Found)?.info ?: return@once
        if (!packages.has(info) && !download(info)) return@once
        _state.value = UpdateState.Installing(info)
        AutoBackup.running.withLock { install(info, mayAsk = true) }
    }

    /** Installs what is ready, but only if the system lets that happen without a question. For the caller to hold [AutoBackup.running]. */
    suspend fun installQuietly() = once {
        (_state.value as? UpdateState.Ready)?.let { install(it.info, mayAsk = false) }
    }

    private suspend fun download(info: UpdateInfo): Boolean {
        _state.value = UpdateState.Downloading(info, 0)
        val done = packages.download(info) { _state.value = UpdateState.Downloading(info, it) }
        _state.value = if (done) UpdateState.Ready(info) else UpdateState.Available(info, failed = true)
        return done
    }

    private suspend fun install(info: UpdateInfo, mayAsk: Boolean) {
        _state.value = UpdateState.Installing(info)
        val result = packages.install(info, mayAsk)
        _state.value = UpdateState.Ready(info, (result as? InstallResult.Failed)?.problem)
    }

    /** One thing at a time; a second request while something is going on is dropped. */
    private suspend fun once(block: suspend () -> Unit) {
        if (!busy.tryLock()) return
        val before = _state.value
        try {
            block()
        } finally {
            // Stopped halfway: nothing is going on any more.
            when (val now = _state.value) {
                UpdateState.Checking -> _state.value = before
                is UpdateState.Downloading -> _state.value = UpdateState.Available(now.info)
                is UpdateState.Installing -> _state.value = UpdateState.Ready(now.info)
                else -> Unit
            }
            busy.unlock()
        }
    }
}
