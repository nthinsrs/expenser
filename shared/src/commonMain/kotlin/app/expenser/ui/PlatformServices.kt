package app.expenser.ui

import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.Composable
import app.expenser.data.BackupKey
import app.expenser.data.BackupTarget
import app.expenser.data.FileOut
import app.expenser.data.ReadableFile
import app.expenser.domain.Jpeg

enum class SaveResult { SAVED, CANCELLED, FAILED }

/** Files outside the app that the user picks, and the app's own private files. */
interface FileAccess {
    /** Asks where to save, then runs [write] off the main thread. A failed file is removed again. */
    suspend fun save(suggestedName: String, mimeType: String, write: suspend (FileOut) -> Unit): SaveResult

    /** Asks for a backup file. Null when the user cancels. */
    suspend fun openBackup(): ReadableFile?

    /** Replaces a private file only once [write] has finished. */
    suspend fun writePrivate(name: String, write: suspend (FileOut) -> Unit)

    /** Null when there is no such file. */
    suspend fun readPrivate(name: String): ReadableFile?

    suspend fun deletePrivate(name: String)

    /** Keeps a copy of the database key that the owner's password opens, for a new phone. Null removes it. */
    suspend fun setDatabasePassword(key: BackupKey?)

    /** Null where the app cannot run in the background. */
    val automatic: AutomaticBackupAccess?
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
    suspend fun takePhoto(): PhotoResult
    suspend fun choosePhoto(): PhotoResult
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

    suspend fun <T> during(block: suspend () -> T): T {
        open = true
        try {
            return block()
        } finally {
            open = false
        }
    }
}

/** Keeps the app's content out of the system's recent-apps view while [hidden]. Does nothing on desktop. */
@Composable
expect fun HideInRecents(hidden: Boolean)

/** Device authentication: biometrics or screen lock on Android, Windows Hello on desktop. */
interface Authenticator {
    /** Whether the device can authenticate at all. May do a quick check the first time. */
    suspend fun isAvailable(): Boolean

    /** Shows the system prompt. [onResult] is true only on success. */
    fun authenticate(title: String, onResult: (Boolean) -> Unit)
}

@Composable
expect fun rememberAuthenticator(): Authenticator

/** Asks for the permission to show notifications if the system wants that. Desktop has no reminders. */
interface NotificationAccess {
    val supported: Boolean

    /** True when notifications can be shown, after asking the user if necessary. */
    suspend fun request(): Boolean
}

@Composable
expect fun rememberNotificationAccess(): NotificationAccess

/** True on Android (affects a few labels). */
expect val isAndroid: Boolean

/** For a dialog that covers the whole window, on Android behind the system bars as well. */
expect val FullScreenDialog: DialogProperties

/** Reads stored receipt photos for a report. */
expect object ReceiptDecoder {
    /** Width and height. */
    fun size(photo: ByteArray): Pair<Int, Int>

    /** PDF files cannot hold WebP. */
    fun toJpeg(photo: ByteArray, maxEdge: Int): Jpeg
}
