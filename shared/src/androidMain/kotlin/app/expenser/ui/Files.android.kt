package app.expenser.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.Settings
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import app.expenser.data.AndroidData
import app.expenser.data.AndroidUpdates
import app.expenser.data.BackupKey
import app.expenser.data.BackupTarget
import app.expenser.data.DocumentTarget
import app.expenser.data.FileOut
import app.expenser.data.ReadableFile
import app.expenser.data.Sealed
import java.io.File
import java.io.FileNotFoundException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** Turns an activity-result launcher into a suspending call. One request at a time. */
internal class Asking<I, O> {
    private var waiting: CompletableDeferred<O>? = null

    fun answer(value: O) {
        waiting?.complete(value)
        waiting = null
    }

    suspend fun ask(launcher: ManagedActivityResultLauncher<I, O>, input: I): O = OwnPicker.during {
        val deferred = CompletableDeferred<O>()
        waiting = deferred
        launcher.launch(input)
        deferred.await()
    }
}

private class NewFile(val name: String, val mimeType: String)

/** The built-in CreateDocument fixes the type when it is registered; this one takes it with each request. */
private object CreateFile : ActivityResultContract<NewFile, Uri?>() {
    override fun createIntent(context: Context, input: NewFile): Intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
        .addCategory(Intent.CATEGORY_OPENABLE)
        .setType(input.mimeType)
        .putExtra(Intent.EXTRA_TITLE, input.name)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? = intent?.data.takeIf { resultCode == Activity.RESULT_OK }
}

@Composable
actual fun rememberFileAccess(): FileAccess {
    val context = LocalContext.current.applicationContext
    val creating = remember { Asking<NewFile, Uri?>() }
    val opening = remember { Asking<Array<String>, Uri?>() }
    val choosing = remember { Asking<Uri?, Uri?>() }
    val create = rememberLauncherForActivityResult(CreateFile) { creating.answer(it) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { opening.answer(it) }
    val choose = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { choosing.answer(it) }
    return remember(context, create, open, choose) {
        object : FileAccess {
            override suspend fun save(suggestedName: String, mimeType: String, onSaved: suspend () -> Unit, write: suspend (FileOut) -> Unit): SaveResult {
                val uri = runCatching { OwnPicker.whileSaving { creating.ask(create, NewFile(suggestedName, mimeType)) } }
                    .getOrElse { return it.asFailure() } ?: return SaveResult.CANCELLED
                // From here on it is finished, also when the screen closes.
                return withContext(Dispatchers.IO + NonCancellable) {
                    try {
                        (context.contentResolver.openOutputStream(uri, "wt") ?: throw FileNotFoundException()).use { write(it) }
                        onSaved()
                        SaveResult.SAVED
                    } catch (e: Exception) {
                        runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
                        e.asFailure()
                    }
                }
            }

            override suspend fun open(mimeTypes: List<String>): ReadableFile? {
                val uri = opening.ask(open, mimeTypes.toTypedArray()) ?: return null
                return ReadableFile { context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException() }
            }

            // Encrypted like the database itself.
            override suspend fun writePrivate(name: String, write: suspend (FileOut) -> Unit) = withContext(Dispatchers.IO) {
                val part = File(context.filesDir, "$name.part")
                val key = AndroidData.fileKey(context)
                try {
                    part.outputStream().let { if (key != null) Sealed.writer(it, key) else it }.use { write(it) }
                } catch (e: Throwable) {
                    // Half a file would take the last of the space.
                    part.delete()
                    throw e
                }
                check(part.renameTo(File(context.filesDir, name)))
            }

            override suspend fun readPrivate(name: String): ReadableFile? = withContext(Dispatchers.IO) {
                val key = AndroidData.fileKey(context)
                File(context.filesDir, name).takeIf { it.exists() }?.let { file ->
                    ReadableFile { file.inputStream().let { if (key != null) Sealed.reader(it) { _, _ -> key } else it } }
                }
            }

            override suspend fun deletePrivate(name: String) {
                withContext(Dispatchers.IO) { File(context.filesDir, name).delete() }
            }

            override suspend fun movePrivate(from: String, to: String) {
                withContext(Dispatchers.IO) { File(context.filesDir, from).renameTo(File(context.filesDir, to)) }
            }

            override suspend fun setDatabasePassword(key: BackupKey?) = AndroidData.setPassword(context, key)

            override val automatic = object : AutomaticBackupAccess {
                override suspend fun chooseFolder(): String? = keep(choosing.ask(choose, null))

                override suspend fun chooseFile(suggestedName: String): String? =
                    keep(creating.ask(create, NewFile(suggestedName, "application/octet-stream")))

                private fun keep(uri: Uri?): String? = uri?.let {
                    DocumentTarget.keepAccess(context, it)
                    it.toString()
                }

                override suspend fun nameOf(place: String): String? = DocumentTarget(context, place.toUri()).displayName()
                override fun target(place: String): BackupTarget = DocumentTarget(context, place.toUri())
                override fun release(place: String) = DocumentTarget.release(context, place.toUri())
            }
        }
    }
}

/** Cancellation has to keep travelling up; everything else is a failed save. */
private fun Throwable.asFailure(): SaveResult = if (this is kotlinx.coroutines.CancellationException) throw this else SaveResult.FAILED

@Composable
actual fun rememberInstallAccess(): InstallAccess {
    val context = LocalContext.current.applicationContext
    val asking = remember { Asking<Intent, ActivityResult>() }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { asking.answer(it) }
    return remember(context, launcher) {
        object : InstallAccess {
            override fun isGranted() = AndroidUpdates.mayInstall(context)

            override suspend fun request(): Boolean {
                val screen = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())
                runCatching { asking.ask(launcher, screen) }
                return isGranted()
            }
        }
    }
}
