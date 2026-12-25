package app.expenser.data

import android.content.Context
import android.util.Log
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import app.expenser.db.ExpenserDatabase
import app.expenser.ui.BEFORE_RESTORE
import app.expenser.ui.BEFORE_THAT
import app.expenser.ui.DataState
import app.expenser.ui.today
import java.io.File
import java.io.PushbackInputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.zetetic.database.DatabaseErrorHandler
import net.zetetic.database.sqlcipher.SQLiteDatabase
import net.zetetic.database.sqlcipher.SQLiteOpenHelper

/**
 * One database connection for the whole process, so the app, the widget and the reminders see each other's changes.
 * The database is encrypted with SQLCipher; see [DatabaseKey] for the key.
 */
object AndroidData {
    private const val TAG = "Expenser"
    private const val ENCRYPTED = "ledger.db"

    /** The unencrypted database of versions before 0.4.0. */
    private const val PLAIN = "expenser.db"

    /** Enough for a few photos or thousands of entries. */
    private const val ROOM = 4L * 1024 * 1024

    private val mutex = Mutex()
    private val current = MutableStateFlow<DataState>(DataState.Opening)
    private var fileKey: BackupKey? = null

    val state: StateFlow<DataState> = current.asStateFlow()

    /**
     * Opens the database, or returns null when that is not possible; [state] then says so to the app.
     * [password] is needed once after moving to a new phone.
     */
    suspend fun open(context: Context, password: String? = null): ExpenserRepository? = mutex.withLock {
        (current.value as? DataState.Ready)?.let { return it.repository }
        withContext(Dispatchers.IO) {
            val app = context.applicationContext
            val keys = DatabaseKey(app)
            val repository = try {
                if (password != null) recover(app, keys, password)
                openNow(app, keys).also {
                    matchPassword(keys, it.repository)
                    current.value = it
                }.repository
            } catch (e: Exception) {
                val wrong = (e as? BackupException)?.problem == BackupProblem.WRONG_PASSWORD
                if (!wrong) Log.e(TAG, "The database cannot be opened", e)
                current.value = if (keys.canRecover) DataState.NeedsPassword(wrong) else DataState.Unreadable
                null
            }
            // The app is still busy with its first picture. Later this would hold up the month on screen.
            repository?.also { runCatching { it.startDay(today()) }.onFailure { e -> Log.e(TAG, "The start of the day failed", e) } }
        }
    }

    /** Takes the database key out of its copy that the password opens, and locks it to this phone. */
    private fun recover(context: Context, keys: DatabaseKey, password: String) {
        System.loadLibrary("sqlcipher")
        val key = keys.recover(password)
        open(context, ENCRYPTED, password(key)).close()
        keys.store(key)
    }

    /** With a password the database can be opened on another phone; null goes back to this phone only. */
    suspend fun setPassword(context: Context, password: BackupKey?): Unit = mutex.withLock {
        withContext(Dispatchers.IO) { fileKey?.let { DatabaseKey(context).setRecovery(it.key, password) } }
    }

    /** The copy of the key can be missing, or be from another password, when the app was stopped at a bad moment. */
    private suspend fun matchPassword(keys: DatabaseKey, repository: ExpenserRepository) {
        val key = fileKey ?: return
        runCatching { keys.setRecovery(key.key, BackupKey.decode(repository.setting(ExpenserRepository.PASSWORD_KEY))) }
            .onFailure { Log.e(TAG, "The password copy of the key could not be written", it) }
    }

    /** For a database that cannot be opened any more: puts it aside, without deleting it, and begins an empty one. */
    suspend fun startAgain(context: Context) {
        mutex.withLock {
            if (current.value is DataState.Ready) return
            withContext(Dispatchers.IO) { setAside(context.applicationContext) }
            current.value = DataState.Opening
        }
        open(context)
    }

    /** The key for the app's private files next to the database. Null on a phone that cannot keep keys. */
    internal suspend fun fileKey(context: Context): BackupKey? {
        open(context)
        return fileKey
    }

    private fun openNow(context: Context, keys: DatabaseKey): DataState.Ready {
        System.loadLibrary("sqlcipher")
        dropLeftovers(context)
        val encrypted = context.getDatabasePath(ENCRYPTED)
        val plain = context.getDatabasePath(PLAIN)

        if (encrypted.exists() && plain.exists() && runCatching { open(context, ENCRYPTED, password(keys.load())).close() }.isFailure) {
            // The old database is only deleted once the new one has been opened, so nothing was added to the new one yet.
            setAside(context)
        }
        val key = if (encrypted.exists()) keys.load() else try {
            runCatching { keys.load() }.getOrElse { keys.setAside(stamp()); keys.create() }
        } catch (e: Exception) {
            // Some phones have a broken Keystore. Settings then says that the data is not encrypted.
            Log.e(TAG, "This phone cannot keep a key", e)
            return ready(open(context, PLAIN, ByteArray(0)), encrypted = false)
        }
        fileKey = BackupKey(key, ByteArray(BackupKey.SALT_BYTES), iterations = 0)

        if (!encrypted.exists() && plain.exists()) {
            try {
                encryptCopy(plain, encrypted, password(key))
            } catch (e: Exception) {
                // A full disk, for example. The entries matter more than the encryption; the next start tries again.
                Log.e(TAG, "The database could not be encrypted", e)
                return ready(open(context, PLAIN, ByteArray(0)), encrypted = false)
            }
        }
        val database = open(context, ENCRYPTED, password(key))
        if (plain.exists()) context.deleteDatabase(PLAIN)
        sealPrivateFiles(context)
        return ready(database, encrypted = true)
    }

    private fun ready(helper: SQLiteOpenHelper, encrypted: Boolean) =
        DataState.Ready(
            ExpenserRepository(ExpenserDatabase(DatabaseDriver(helper)), hasRoom = { File(helper.writableDatabase.path!!).usableSpace > ROOM }),
            encrypted,
        )

    private fun open(context: Context, name: String, password: ByteArray): SQLiteOpenHelper {
        val helper = OpenHelper(context, name, password)
        try {
            // Reads the first page, which fails with the wrong key, and brings the tables up to date.
            helper.writableDatabase
        } catch (e: Exception) {
            helper.close()
            throw e
        }
        return helper
    }

    /** SQLCipher's way to pass a finished key instead of a password that still has to be turned into one. */
    private fun password(key: ByteArray): ByteArray = "x'${key.joinToString("") { "%02x".format(it) }}'".encodeToByteArray()

    /** Writes an encrypted copy and compares every row before it gets its final name. */
    private fun encryptCopy(plain: File, encrypted: File, password: ByteArray) {
        val part = File(encrypted.path + ".part")
        SQLiteDatabase.deleteDatabase(part)
        // The flags also count for the attached copy, which has to be created.
        val flags = SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.CREATE_IF_NECESSARY
        SQLiteDatabase.openDatabase(plain.path, ByteArray(0), null, flags, KEEP_DAMAGED, null).use { db ->
            fun one(sql: String): String = db.rawQuery(sql, emptyArray<String>()).use { if (it.moveToFirst()) it.getString(0).orEmpty() else "" }
            val attach = { db.execSQL("ATTACH DATABASE ? AS copy KEY ?", arrayOf(part.path, password.decodeToString())) }
            attach()
            one("SELECT sqlcipher_export('copy')")
            db.execSQL("PRAGMA copy.user_version = ${db.version}")
            db.execSQL("DETACH DATABASE copy")

            // Read back from the file.
            attach()
            check(one("PRAGMA copy.integrity_check") == "ok")
            val tables = db.rawQuery("SELECT name FROM main.sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%'", emptyArray<String>())
                .use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
            check("entry" in tables)
            tables.forEach { t ->
                check(one("SELECT count(*) FROM main.\"$t\"") == one("SELECT count(*) FROM copy.\"$t\"")) { "Rows missing in $t" }
                check(one("SELECT count(*) FROM (SELECT * FROM main.\"$t\" EXCEPT SELECT * FROM copy.\"$t\")") == "0") { "Rows differ in $t" }
            }
            db.execSQL("DETACH DATABASE copy")
        }
        check(part.renameTo(encrypted))
    }

    /** What was being written when the app was stopped. */
    private fun dropLeftovers(context: Context) {
        context.filesDir.listFiles { file -> file.extension == "part" }.orEmpty().forEach { it.delete() }
        // In the middle of a restore or an import. Without a new copy it had not begun yet.
        val old = File(context.filesDir, BEFORE_THAT)
        val new = File(context.filesDir, BEFORE_RESTORE)
        if (new.exists()) old.delete() else old.renameTo(new)
    }

    /** Private copies written by versions before 0.4.0 were not encrypted. */
    private fun sealPrivateFiles(context: Context) {
        val key = fileKey ?: return
        context.filesDir.listFiles { file -> file.extension == "zip" }.orEmpty().forEach { file ->
            runCatching {
                if (PushbackInputStream(file.inputStream(), 8).use { Sealed.isSealed(it) }) return@forEach
                val part = File(file.path + ".part")
                file.inputStream().use { input -> Sealed.writer(part.outputStream(), key).use { input.copyTo(it) } }
                check(part.renameTo(file))
            }.onFailure { file.delete() }
        }
    }

    private fun setAside(context: Context) {
        val stamp = stamp()
        val database = context.getDatabasePath(ENCRYPTED)
        // A journal left behind would be applied to the new database.
        listOf("", "-journal", "-wal", "-shm").forEach { suffix ->
            val file = File(database.path + suffix)
            if (file.exists()) check(file.renameTo(File(database.parentFile, "unreadable-$stamp.db$suffix")))
        }
        DatabaseKey(context).setAside(stamp)
    }

    private fun stamp(): String = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))

    /** The library's own handler deletes a damaged database. This one leaves it alone and reports the problem. */
    private val KEEP_DAMAGED = DatabaseErrorHandler { _, e -> throw e }

    private class OpenHelper(context: Context, name: String, password: ByteArray) : SQLiteOpenHelper(
        context, name, password, null, ExpenserDatabase.Schema.version.toInt(), 0, KEEP_DAMAGED, null, false,
    ) {
        override fun onCreate(db: SQLiteDatabase) {
            ExpenserDatabase.Schema.create(AndroidSqliteDriver(db))
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            ExpenserDatabase.Schema.migrate(AndroidSqliteDriver(db), oldVersion.toLong(), newVersion.toLong())
        }
    }
}
