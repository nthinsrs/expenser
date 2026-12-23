package app.expenser

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.util.Log
import androidx.core.net.toUri
import app.expenser.data.AndroidData
import app.expenser.data.AutoBackup
import app.expenser.data.DocumentTarget
import app.expenser.data.ExpenserRepository
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/** The automatic backup. The system runs it once a day at a good moment, also after a restart. */
class BackupJob : JobService() {
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        running = CoroutineScope(Dispatchers.Default).launch {
            try {
                val repository = AndroidData.open(this@BackupJob)
                val place = repository?.setting(ExpenserRepository.AUTO_TARGET_KEY).orEmpty()
                if (repository != null && place.isNotEmpty()) {
                    val now = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
                    AutoBackup.run(repository, DocumentTarget(this@BackupJob, place.toUri()), now)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("Expenser", "The automatic backup failed", e)
            }
            jobFinished(params, false)
        }
        return true
    }

    /** The system needs the phone for something else; true asks it to start this job again later. */
    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return true
    }

    companion object {
        private const val ID = 1
        private const val DAY_MS = 24L * 60 * 60 * 1000

        fun schedule(context: Context, on: Boolean) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            when {
                !on -> scheduler.cancel(ID)
                scheduler.getPendingJob(ID) == null -> scheduler.schedule(
                    JobInfo.Builder(ID, ComponentName(context, BackupJob::class.java))
                        .setPeriodic(DAY_MS)
                        .setRequiresBatteryNotLow(true)
                        .setPersisted(true)
                        .build(),
                )
            }
        }
    }
}
