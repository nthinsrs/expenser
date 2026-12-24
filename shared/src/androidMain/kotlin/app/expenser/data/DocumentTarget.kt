package app.expenser.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.File
import java.io.FileNotFoundException
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * A folder or a file the user picked in the system's file picker. The app keeps the permission for exactly that
 * place; it has no access to other files. The files app of a cloud service does the uploading.
 */
class DocumentTarget(private val context: Context, private val uri: Uri) : BackupTarget {
    private val resolver = context.contentResolver
    override val isFolder: Boolean = DocumentsContract.isTreeUri(uri)
    private val self: Uri = if (isFolder) DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri)) else uri

    suspend fun displayName(): String? = withContext(Dispatchers.IO) {
        runCatching {
            resolver.query(self, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()
    }

    override suspend fun names(): List<String> = withContext(Dispatchers.IO) { if (isFolder) children().map { it.first } else emptyList() }

    override suspend fun write(name: String, write: suspend (FileOut) -> Unit) = withContext(Dispatchers.IO) {
        if (!isFolder) return@withContext replace(write)
        val type = if (name.endsWith(".zip")) "application/zip" else "application/octet-stream"
        val file = DocumentsContract.createDocument(resolver, self, type, name) ?: throw FileNotFoundException()
        try {
            empty(file).use { write(it) }
        } catch (e: Throwable) {
            runCatching { DocumentsContract.deleteDocument(resolver, file) }
            throw e
        }
    }

    /** Opening the file empties it, and it can be the only backup there is. So the new one is finished before that. */
    private suspend fun replace(write: suspend (FileOut) -> Unit) {
        val key = AndroidData.fileKey(context)
        val part = File.createTempFile("automatic", ".part", context.filesDir)
        try {
            part.outputStream().let { if (key != null) Sealed.writer(it, key) else it }.use { write(it) }
            withContext(NonCancellable) {
                part.inputStream().let { if (key != null) Sealed.reader(it) { _, _ -> key } else it }.use { done -> empty(self).use { done.copyTo(it) } }
            }
        } finally {
            part.delete()
        }
    }

    private fun empty(file: Uri): OutputStream = resolver.openOutputStream(file, "wt") ?: throw FileNotFoundException()

    override suspend fun read(name: String): ReadableFile? = withContext(Dispatchers.IO) {
        find(name)?.let { file -> ReadableFile { resolver.openInputStream(file) ?: throw FileNotFoundException() } }
    }

    override suspend fun delete(name: String) {
        withContext(Dispatchers.IO) { if (isFolder) find(name)?.let { DocumentsContract.deleteDocument(resolver, it) } }
    }

    private fun find(name: String): Uri? = if (isFolder) children().firstOrNull { it.first == name }?.second else self

    private fun children(): List<Pair<String, Uri>> {
        val all = DocumentsContract.buildChildDocumentsUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
        val columns = arrayOf(Document.COLUMN_DISPLAY_NAME, Document.COLUMN_DOCUMENT_ID)
        return resolver.query(all, columns, null, null, null)?.use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0) to DocumentsContract.buildDocumentUriUsingTree(uri, c.getString(1))) }
        }.orEmpty()
    }

    companion object {
        private const val ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

        fun keepAccess(context: Context, uri: Uri) = context.contentResolver.takePersistableUriPermission(uri, ACCESS)

        fun release(context: Context, uri: Uri) {
            // Already gone when the user took it back or deleted the place.
            runCatching { context.contentResolver.releasePersistableUriPermission(uri, ACCESS) }
        }
    }
}
