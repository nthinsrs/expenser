package app.expenser.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.expenser.data.BackupKey
import app.expenser.data.BackupTarget
import app.expenser.data.FileOut
import app.expenser.data.ReadableFile
import app.expenser.domain.Jpeg

enum class SaveResult { SAVED, CANCELLED, FAILED }

/** Files outside the app that the user picks, and the app's own private files. */
interface FileAccess {
    /** Asks where to save, then runs [write] off the main thread, to the end. A failed file is removed again. */
    suspend fun save(suggestedName: String, mimeType: String, onSaved: suspend () -> Unit = {}, write: suspend (FileOut) -> Unit): SaveResult

    /** Asks for a file to read, preferably of one of these types. Null when the user cancels. */
    suspend fun open(mimeTypes: List<String>): ReadableFile?

    /** Replaces a private file only once [write] has finished. */
    suspend fun writePrivate(name: String, write: suspend (FileOut) -> Unit)

    /** Null when there is no such file. */
    suspend fun readPrivate(name: String): ReadableFile?

    suspend fun deletePrivate(name: String)

    /** Takes the place of [to]. Does nothing when there is no [from]. */
    suspend fun movePrivate(from: String, to: String)

    /** Keeps a copy of the database key that the owner's password opens, for a new phone. Null removes it. */
    suspend fun setDatabasePassword(key: BackupKey?)

    val automatic: AutomaticBackupAccess
}

/** Places for automatic backups. A place is remembered as text. */
interface AutomaticBackupAccess {
    /** Asks for a folder, or for one new file that is replaced every time. Null when the user cancels. */
    suspend fun chooseFolder(): String?
    suspend fun chooseFile(suggestedName: String): String?

    /** Null when the place is gone or may not be used any more. */
    suspend fun nameOf(place: String): String?
    fun target(place: String): BackupTarget

    /** Gives up the permission for a place that is no longer used. */
    fun release(place: String)
}

@Composable
expect fun rememberFileAccess(): FileAccess

sealed interface PhotoResult {
    /** Compressed by ReceiptImage. */
    class Picked(val photo: ByteArray) : PhotoResult
    data object Cancelled : PhotoResult
    data object Failed : PhotoResult
}

interface PhotoPicker {
    val hasCamera: Boolean

    /** Both call [onPicked] once there is a photo; making it small enough to store takes a moment. [id] is new for each photo. */
    suspend fun takePhoto(id: String, onPicked: () -> Unit): PhotoResult
    suspend fun choosePhoto(id: String, onPicked: () -> Unit): PhotoResult

    /** The photo that the camera made while nothing waited for it any more. */
    suspend fun takenPhoto(id: String, onPicked: () -> Unit): PhotoResult
}

@Composable
expect fun rememberPhotoPicker(): PhotoPicker

/**
 * Remembers that the app itself opened a system picker or the camera. Coming back from those within a few
 * minutes does not lock the app, which would throw away the entry being typed.
 */
object OwnPicker {
    private var open = false

    val isOpen: Boolean get() = open

    /** The user is choosing where to save a file. */
    var isSaving = false
        private set

    suspend fun <T> whileSaving(block: suspend () -> T): T {
        isSaving = true
        try {
            return block()
        } finally {
            isSaving = false
        }
    }

    suspend fun <T> during(block: suspend () -> T): T {
        open = true
        try {
            return block()
        } finally {
            open = false
        }
    }
}

/** Hands text to other apps. */
interface TextSharing {
    /** Lets the user pick an app for it. False when that is not possible. */
    fun share(text: String): Boolean

    /** True when the system says nothing about it by itself. */
    fun copy(text: String): Boolean
}

@Composable
expect fun rememberTextSharing(): TextSharing

/** Reads a text from the folder licenses/, which comes with the app. */
@Composable
expect fun rememberLicenceReader(): (String) -> String

/** Milliseconds on a clock that also counts while the phone sleeps and that nobody can set. */
expect fun sinceBootMs(): Long

/** Keeps the app's content out of the system's recent-apps view while [hidden]. */
@Composable
expect fun HideInRecents(hidden: Boolean)

/** Device authentication: biometrics or screen lock. */
interface Authenticator {
    /** Whether the device can authenticate at all. May do a quick check the first time. */
    suspend fun isAvailable(): Boolean

    /** Shows the system prompt. [onResult] is true only on success. */
    fun authenticate(title: String, onResult: (Boolean) -> Unit)

    /** Opens the settings of the phone where a screen lock is set. */
    fun openSettings()
}

/** Whether the phone can ask for a fingerprint or its code. Looks again when the user comes back from its settings. Null until known. */
@Composable
fun Authenticator.availability(): Boolean? {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    return produceState<Boolean?>(null, this, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { value = isAvailable() }
    }.value
}

@Composable
expect fun rememberAuthenticator(): Authenticator

/** Asks for the permission to show notifications if the system wants that. */
interface NotificationAccess {
    /** True when notifications can be shown, after asking the user if necessary. */
    suspend fun request(): Boolean

    /** The same without asking. */
    val areAllowed: Boolean
}

/** Looks again when the user comes back from the settings of the phone. */
@Composable
fun NotificationAccess.isAllowed(): Boolean {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    return produceState(true, this, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { value = areAllowed }
    }.value
}

@Composable
expect fun rememberNotificationAccess(): NotificationAccess

/** For a dialog that covers the whole window, behind the system bars as well. */
expect val FullScreenDialog: DialogProperties

/** Reads stored receipt photos for a report. */
expect object ReceiptDecoder {
    /** Width and height. */
    fun size(photo: ByteArray): Pair<Int, Int>

    /** PDF files cannot hold WebP. */
    fun toJpeg(photo: ByteArray, maxEdge: Int): Jpeg

    /** A smaller picture, but with no side below [minEdge]: a whole one takes 10 MB of memory. */
    fun preview(photo: ByteArray, minEdge: Int): ImageBitmap
}
