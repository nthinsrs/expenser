package app.expenser.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.expenser.data.FileOut
import app.expenser.data.ReadableFile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException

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

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? = intent?.data.takeIf { resultCode == Activity.RESULT_OK }
}

@Composable
actual fun rememberFileAccess(): FileAccess {
    val context = LocalContext.current.applicationContext
    val creating = remember { Asking<NewFile, Uri?>() }
    val opening = remember { Asking<Array<String>, Uri?>() }
    val create = rememberLauncherForActivityResult(CreateFile) { creating.answer(it) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { opening.answer(it) }
    return remember(context, create, open) {
        object : FileAccess {
            override suspend fun save(suggestedName: String, mimeType: String, write: suspend (FileOut) -> Unit): SaveResult {
                val uri = runCatching { creating.ask(create, NewFile(suggestedName, mimeType)) }
                    .getOrElse { return it.asFailure() } ?: return SaveResult.CANCELLED
                return withContext(Dispatchers.IO) {
                    try {
                        (context.contentResolver.openOutputStream(uri, "wt") ?: throw FileNotFoundException()).use { write(it) }
                        SaveResult.SAVED
                    } catch (e: Exception) {
                        runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
                        e.asFailure()
                    }
                }
            }

            override suspend fun openBackup(): ReadableFile? {
                // Some file apps give a zip no type of its own, so anything can be picked; the content is checked.
                val uri = opening.ask(open, arrayOf("application/zip", "application/octet-stream", "*/*")) ?: return null
                return ReadableFile { context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException() }
            }

            override suspend fun writePrivate(name: String, write: suspend (FileOut) -> Unit) = withContext(Dispatchers.IO) {
                val part = File(context.filesDir, "$name.part")
                part.outputStream().use { write(it) }
                check(part.renameTo(File(context.filesDir, name)))
            }

            override suspend fun readPrivate(name: String): ReadableFile? = withContext(Dispatchers.IO) {
                File(context.filesDir, name).takeIf { it.exists() }?.let { file -> ReadableFile { file.inputStream() } }
            }

            override suspend fun deletePrivate(name: String) {
                withContext(Dispatchers.IO) { File(context.filesDir, name).delete() }
            }
        }
    }
}

/** Cancellation has to keep travelling up; everything else is a failed save. */
private fun Throwable.asFailure(): SaveResult = if (this is kotlinx.coroutines.CancellationException) throw this else SaveResult.FAILED
