package app.expenser

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import app.expenser.data.AndroidData
import app.expenser.data.ExpenserRepository
import app.expenser.domain.Money
import app.expenser.domain.MonthKey
import app.expenser.ui.today
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Home-screen widget: what was spent this month, and a button to add an expense. */
class SpendingWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = runAsync { refresh(context) }

    companion object {
        suspend fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val widgets = ComponentName(context, SpendingWidget::class.java)
            if (manager.getAppWidgetIds(widgets).isEmpty()) return
            val repository = AndroidData.open(context) ?: return
            manager.updateAppWidget(widgets, build(context, repository))
        }

        private suspend fun build(context: Context, repository: ExpenserRepository): RemoteViews {
            val language = context.resources.configuration.locales[0].language
            val locked = repository.setting(ExpenserRepository.LOCK_KEY) == "1"
            val spent = repository.spentIn(MonthKey.of(today()))
            val budget = repository.budgets(MonthKey.of(today())).first().overall?.cents
            return RemoteViews(context.packageName, R.layout.spending_widget).apply {
                // The launcher would take these from the layout in its own language.
                setTextViewText(R.id.widget_label, context.getString(R.string.widget_spent))
                setContentDescription(R.id.widget_add, context.getString(R.string.new_expense))
                setTextViewText(R.id.widget_amount, if (locked) context.getString(R.string.widget_hidden) else Money.format(spent, language))
                setViewVisibility(R.id.widget_budget, if (budget == null || locked) View.GONE else View.VISIBLE)
                if (budget != null) setTextViewText(R.id.widget_budget, context.getString(R.string.widget_budget, Money.formatCompact(budget, language)))
                setOnClickPendingIntent(android.R.id.background, open(context, Intent.ACTION_MAIN))
                setOnClickPendingIntent(R.id.widget_add, open(context, MainActivity.ACTION_NEW_EXPENSE))
            }
        }
    }
}

/** An intent for the running activity, or for a new one. */
internal fun open(context: Context, action: String): PendingIntent = PendingIntent.getActivity(
    context,
    0,
    Intent(context, MainActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
)

/** Keeps the receiver alive while [block] runs; the system allows about ten seconds. */
internal fun BroadcastReceiver.runAsync(block: suspend () -> Unit) {
    val pending = goAsync()
    CoroutineScope(Dispatchers.Default).launch {
        try {
            block()
        } catch (e: Exception) {
            Log.e("Expenser", "Work in the background failed", e)
        } finally {
            pending.finish()
        }
    }
}
