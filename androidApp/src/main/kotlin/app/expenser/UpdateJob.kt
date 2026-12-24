package app.expenser

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.util.Log
import app.expenser.data.AndroidData
import app.expenser.data.AndroidUpdates
import app.expenser.data.AppInFront
import app.expenser.data.AutoBackup
import app.expenser.data.ExpenserRepository
import app.expenser.data.UpdateState
import app.expenser.ui.OwnPicker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock

/** Once a day, over Wi-Fi: looks for a new version, downloads it and, while the app is not being used, installs it. */
class UpdateJob : JobService() {
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        running = CoroutineScope(Dispatchers.Default).launch {
            try {
                update()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("Expenser", "The daily update failed", e)
            }
            jobFinished(params, false)
        }
        return true
    }

    private suspend fun update() {
        val repository = AndroidData.open(this) ?: return
        if (repository.setting(ExpenserRepository.UPDATE_AUTO_KEY) == "0") return
        val updater = AndroidUpdates.of(this)
        updater.check(fetch = true)
        val ready = updater.state.value as? UpdateState.Ready ?: return
        AutoBackup.running.withLock {
            // An entry that is only half typed would be lost.
            if (!AppInFront.isAwayFor(AWAY_MS) || OwnPicker.isOpen) return
            val language = resources.configuration.locales[0].language
            // On a full phone only the news is missing.
            runCatching { repository.putSetting(ExpenserRepository.UPDATE_NEWS_KEY, ready.info.version + "\n" + ready.info.notes(language)) }
            updater.installQuietly()
        }
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return true
    }

    companion object {
        private const val ID = 2
        private const val DAY_MS = 24L * 60 * 60 * 1000
        private const val AWAY_MS = 30L * 60 * 1000

        fun schedule(context: Context, on: Boolean) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            when {
                !on -> scheduler.cancel(ID)
                scheduler.getPendingJob(ID) == null -> scheduler.schedule(
                    JobInfo.Builder(ID, ComponentName(context, UpdateJob::class.java))
                        .setPeriodic(DAY_MS)
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
                        .setRequiresBatteryNotLow(true)
                        .setPersisted(true)
                        .build(),
                )
            }
        }
    }
}
