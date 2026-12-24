package app.expenser.domain

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus

sealed interface Reminder {
    /** Identifies the reminder, so that it is shown once only. */
    val key: String

    /** A budget that is 80% used, or exceeded. [category] is null for the overall budget. */
    data class Budget(val category: Category?, val status: BudgetStatus, val month: MonthKey) : Reminder {
        val exceeded: Boolean get() = status.tone == Tone.DANGER
        override val key: String get() = "budget:${category?.id ?: "all"}:${month.firstDay}:${if (exceeded) 100 else 80}"
    }

    /** A recurring entry that will be added on [date]. */
    data class Upcoming(val recurring: Recurring, val date: LocalDate) : Reminder {
        override val key: String get() = "due:${recurring.id}:$date"
    }

    /** Nothing was added for days. [since] is the day of the last entry. */
    data class Missing(val since: LocalDate) : Reminder {
        override val key: String get() = "missing:$since"
    }
}

object Reminders {
    /** Budgets that need attention in [month]: overall first, then by how full they are. */
    fun budgets(categories: List<Category>, monthEntries: List<Entry>, budgets: MonthBudgets, month: MonthKey): List<Reminder.Budget> {
        val summary = MonthAggregator.summarize(categories, monthEntries, budgets)
        val overall = summary.overall?.let { Reminder.Budget(null, it, month) }
        val rows = summary.expenseRows
            .mapNotNull { row -> row.budget?.let { Reminder.Budget(row.category, it, month) } }
            .sortedByDescending { it.status.fraction }
        return (listOfNotNull(overall) + rows).filter { it.status.tone != Tone.NORMAL }
    }

    /** Recurring entries that fall on the day after [today]. */
    fun upcoming(recurring: List<Recurring>, today: LocalDate): List<Reminder.Upcoming> {
        val tomorrow = today.plus(1, DateTimeUnit.DAY)
        return recurring.filter { !it.paused && Recurrence.nextOccurrence(it, tomorrow) == tomorrow }.map { Reminder.Upcoming(it, tomorrow) }
    }

    /**
     * After two whole days without an entry, given the date of the [last] one that did not add itself. A statement ends some
     * days before it is imported, so the day that entries were [changed] on counts too.
     */
    fun missing(last: LocalDate?, changed: LocalDate?, today: LocalDate): Reminder.Missing? {
        fun isLongAgo(day: LocalDate) = day.daysUntil(today) > 2
        // A change in the future was made while the phone had the wrong date.
        return last?.takeIf { isLongAgo(it) && (changed == null || changed > today || isLongAgo(changed)) }?.let(Reminder::Missing)
    }

    /**
     * The budgets that one new expense pushed over 80% or over the limit, given the month [before] and
     * [after] it. Used for the message shown right after saving.
     */
    fun crossed(before: List<Reminder.Budget>, after: List<Reminder.Budget>): List<Reminder.Budget> {
        val known = before.map { it.key }.toSet()
        return after.filter { it.key !in known }
    }
}
