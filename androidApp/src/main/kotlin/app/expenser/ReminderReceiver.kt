package app.expenser

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobScheduler
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.expenser.data.AndroidData
import app.expenser.data.AndroidUpdates
import app.expenser.data.ExpenserRepository
import app.expenser.domain.MonthKey
import app.expenser.domain.Reminder
import app.expenser.ui.UnfinishedPhotos
import app.expenser.ui.budgetText
import app.expenser.ui.loadCategoryNames
import app.expenser.ui.missingText
import app.expenser.ui.today
import app.expenser.ui.upcomingText
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlinx.coroutines.flow.first

/**
 * Runs once a day, around nine in the morning, and shows the reminders that are due. The alarm is inexact,
 * so it needs no special permission. Everything happens on the device.
 */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            // A restart ends all alarms.
            Intent.ACTION_BOOT_COMPLETED -> {
                schedule(context)
                // The phone was off or still locked at nine. What was already shown is not shown again.
                if (LocalTime.now() >= TIME) runAsync {
                    remind(context)
                    SpendingWidget.refresh(context)
                }
            }
            Intent.ACTION_LOCALE_CHANGED -> runAsync { SpendingWidget.refresh(context) }
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                schedule(context)
                // Up to 0.14.1 a daily job installed updates, and Android could ask about that in the middle of something else.
                context.getSystemService(JobScheduler::class.java).cancel(OLD_UPDATE_JOB)
                // The system closed the app to update it and does not let it open again by itself.
                AndroidUpdates.justAskedFor(context)?.let { updated(context, it) }
            }
            ACTION_REMIND -> {
                schedule(context)
                // Nothing that is still open can come back.
                if (context.getSystemService(ActivityManager::class.java).appTasks.isEmpty()) UnfinishedPhotos.keepOnly(context, null)
                runAsync {
                    remind(context)
                    SpendingWidget.refresh(context)
                }
            }
        }
    }

    companion object {
        private const val ACTION_REMIND = "app.expenser.action.REMIND"
        private const val CHANNEL = "reminders"
        private const val UPDATE_CHANNEL = "updates"
        private const val OLD_UPDATE_JOB = 2
        const val UPDATED = "updated"

        /** The same for all of them, so that a new one takes the place of the last. */
        const val MISSING = "missing"
        private val TIME = LocalTime.of(9, 0)

        fun schedule(context: Context) {
            val now = ZonedDateTime.now()
            val todayAt = now.with(TIME)
            val next = if (todayAt > now) todayAt else todayAt.plusDays(1)
            // The alarm of today can come up to an hour late. That of tomorrow has another number, so it does not take its place.
            val number = (next.toLocalDate().toEpochDay() % 2).toInt()
            val intent = Intent(context, ReminderReceiver::class.java).setAction(ACTION_REMIND)
            val pending = PendingIntent.getBroadcast(context, number, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            context.getSystemService(AlarmManager::class.java)
                .setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.toInstant().toEpochMilli(), pending)
        }

        private fun updated(context: Context, version: String) {
            val manager = context.getSystemService(NotificationManager::class.java)
            if (!manager.areNotificationsEnabled()) return
            manager.createNotificationChannel(
                NotificationChannel(UPDATE_CHANNEL, context.getString(R.string.updates), NotificationManager.IMPORTANCE_DEFAULT),
            )
            show(context, manager, UPDATED, context.getString(R.string.updated, version), context.getString(R.string.updated_open), UPDATE_CHANNEL)
        }

        private suspend fun remind(context: Context) {
            val repository = AndroidData.open(context) ?: return
            val day = today()
            // Entries due today belong in the totals even if the app has not been opened.
            repository.generateRecurring(day)
            val due = buildList {
                if (repository.setting(ExpenserRepository.REMIND_BUDGETS_KEY) == "1") addAll(repository.budgetReminders(MonthKey.of(day)))
                if (repository.setting(ExpenserRepository.REMIND_RECURRING_KEY) == "1") addAll(repository.upcomingReminders(day))
                if (repository.setting(ExpenserRepository.REMIND_MISSING_KEY) == "1") repository.missingReminder(day)?.let(::add)
            }
            val new = repository.notYetReminded(due)
            val manager = context.getSystemService(NotificationManager::class.java)
            if (new.isEmpty() || !manager.areNotificationsEnabled()) return

            val language = context.resources.configuration.locales[0].language
            val hideAmounts = repository.setting(ExpenserRepository.LOCK_KEY) == "1"
            val names = loadCategoryNames()
            val categories = repository.categories.first()
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.reminders), NotificationManager.IMPORTANCE_DEFAULT),
            )
            new.forEach { reminder ->
                val (title, text) = when (reminder) {
                    is Reminder.Budget -> budgetText(reminder, language, names, hideAmounts) to null
                    is Reminder.Upcoming -> upcomingText(reminder, language, categories, hideAmounts)
                    is Reminder.Missing -> missingText(reminder, language)
                }
                if (reminder is Reminder.Missing) show(context, manager, MISSING, title, text, action = MainActivity.ACTION_NEW_EXPENSE)
                else show(context, manager, reminder.key, title, text)
            }
            repository.markReminded(new)
        }

        @SuppressLint("MissingPermission") // Checked with areNotificationsEnabled above.
        private fun show(
            context: Context,
            manager: NotificationManager,
            key: String,
            title: String,
            text: String?,
            channel: String = CHANNEL,
            /** What a tap does. */
            action: String = Intent.ACTION_MAIN,
        ) {
            val notification = Notification.Builder(context, channel)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(open(context, action))
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setAutoCancel(true)
                .build()
            manager.notify(key, 1, notification)
        }
    }
}
