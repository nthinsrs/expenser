package app.expenser.data

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.ConnectivityManager
import android.os.Build
import android.os.SystemClock
import app.expenser.domain.UpdateInfo
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** The one [Updater] of the process, used by the app and by the daily job. */
object AndroidUpdates {
    @Volatile private var instance: Updater? = null

    fun of(context: Context): Updater = instance ?: synchronized(this) {
        instance ?: Updater(versionName(context), AndroidPackages(context.applicationContext)).also { instance = it }
    }

    fun versionName(context: Context): String = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()

    /** The version the owner just asked for, when this is the first run after installing it. */
    fun justAskedFor(context: Context): String? = asked(context).takeIf { it.exists() }?.let { file ->
        file.readText().takeIf { it == versionName(context) }.also { file.delete() }
    }

    /** Android asks the owner once whether this app may install apps; without that it can't update itself. */
    fun mayInstall(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()
}

/** Whether the app is on the screen, and since when it is not. */
object AppInFront {
    val state = MutableStateFlow(false)
    private var leftAt: Long? = null

    fun set(front: Boolean) {
        state.value = front
        leftAt = if (front) null else SystemClock.elapsedRealtime()
    }

    /** Also true when the app was only started for something in the background. */
    fun isAwayFor(ms: Long): Boolean = !state.value && (leftAt?.let { SystemClock.elapsedRealtime() - it >= ms } ?: true)
}

private const val ANSWER_MS = 20_000L

private fun asked(context: Context) = File(context.noBackupFilesDir, "update.asked")

/** Installs through the system's package installer, which itself refuses anything not signed with the key of this app. */
private class AndroidPackages(private val context: Context) : UpdatePackages {
    private val files = UpdateFile(File(context.cacheDir, "update"))

    @get:SuppressLint("MissingPermission") // It is in the app's manifest.
    override val isUnmetered: Boolean
        get() = context.getSystemService(ConnectivityManager::class.java).let { it.activeNetwork != null && !it.isActiveNetworkMetered }

    override suspend fun has(info: UpdateInfo) = files.has(info)
    override suspend fun download(info: UpdateInfo, onProgress: (Int) -> Unit) = files.download(info, onProgress)
    override suspend fun clear() = withContext(Dispatchers.IO) { files.clear() }

    override suspend fun install(info: UpdateInfo, mayAsk: Boolean): InstallResult = withContext(Dispatchers.IO) {
        if (!AndroidUpdates.mayInstall(context)) return@withContext InstallResult.NeedsUser
        val installer = context.packageManager.packageInstaller
        // Left over from an attempt that was interrupted.
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        val id = try {
            installer.createSession(params(info))
        } catch (_: IOException) {
            return@withContext InstallResult.Failed(InstallProblem.NO_SPACE)
        }
        val same = runCatching {
            installer.openSession(id).use { session ->
                session.openWrite("base.apk", 0, info.size).use { out -> files.copy(info, out).also { session.fsync(out) } }
            }
        }.getOrDefault(false)
        if (!same) {
            runCatching { installer.abandonSession(id) }
            files.clear()
            return@withContext InstallResult.Failed(InstallProblem.FAILED)
        }
        if (mayAsk) asked(context).writeText(info.version) else asked(context).delete()
        val answer = CompletableDeferred<Intent?>()
        InstallReceiver.waiting = answer
        installer.openSession(id).use { it.commit(InstallReceiver.sender(context, id)) }
        val first = checkNotNull(answer.await())
        // Stopped without a question means that the system does not allow it.
        if (first.status == PackageInstaller.STATUS_FAILURE_ABORTED) return@withContext InstallResult.Failed(InstallProblem.BLOCKED)
        if (first.status != PackageInstaller.STATUS_PENDING_USER_ACTION) return@withContext first.result
        val question = first.question
        if (!mayAsk || question == null) {
            runCatching { installer.abandonSession(id) }
            return@withContext InstallResult.NeedsUser
        }
        val second = CompletableDeferred<Intent?>()
        InstallReceiver.waiting = second
        context.startActivity(question.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        coroutineScope {
            // The question can be left without an answer, and then nothing more is heard of it.
            val left = launch {
                AppInFront.state.dropWhile { it }.collectLatest { front ->
                    if (front) {
                        delay(ANSWER_MS)
                        second.complete(null)
                    }
                }
            }
            (second.await()?.result ?: InstallResult.Cancelled).also { left.cancel() }
        }
    }

    private fun params(info: UpdateInfo) = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
        setAppPackageName(context.packageName)
        setSize(info.size)
        // The system allows an app to replace itself without a question.
        setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setPackageSource(PackageInstaller.PACKAGE_SOURCE_OTHER)
    }
}

/** Hears from the system how an installation is going. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        waiting?.complete(intent)
    }

    companion object {
        @Volatile internal var waiting: CompletableDeferred<Intent?>? = null

        internal fun sender(context: Context, id: Int) = PendingIntent.getBroadcast(
            context, id, Intent(context, InstallReceiver::class.java),
            // The system fills in the result.
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        ).intentSender
    }
}

private val Intent.status: Int get() = getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)

private val Intent.result: InstallResult
    get() = when (status) {
        PackageInstaller.STATUS_SUCCESS -> InstallResult.Done
        PackageInstaller.STATUS_FAILURE_ABORTED -> InstallResult.Cancelled
        PackageInstaller.STATUS_PENDING_USER_ACTION -> InstallResult.NeedsUser
        PackageInstaller.STATUS_FAILURE_BLOCKED -> InstallResult.Failed(InstallProblem.BLOCKED)
        PackageInstaller.STATUS_FAILURE_STORAGE -> InstallResult.Failed(InstallProblem.NO_SPACE)
        else -> InstallResult.Failed(InstallProblem.FAILED)
    }

private val Intent.question: Intent?
    get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
    else @Suppress("DEPRECATION") getParcelableExtra(Intent.EXTRA_INTENT)
