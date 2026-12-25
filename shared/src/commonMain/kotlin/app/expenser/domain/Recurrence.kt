package app.expenser.domain

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlinx.serialization.Serializable

/** How often a recurring entry repeats. Stored in recurring.rule as "FREQ=…;INTERVAL=…". */
@Serializable
data class RecurrenceRule(val frequency: Frequency, val interval: Int = 1) {
    enum class Frequency { WEEKLY, MONTHLY, YEARLY }

    init {
        require(interval in 1..52)
    }

    /** The usual number of days from one entry to the next. */
    val days: Int
        get() = interval * when (frequency) {
            Frequency.WEEKLY -> 7
            Frequency.MONTHLY -> 30
            Frequency.YEARLY -> 365
        }

    fun encode(): String = "FREQ=${frequency.name};INTERVAL=$interval"

    companion object {
        fun parse(rule: String): RecurrenceRule? {
            val parts = rule.split(';').mapNotNull {
                val kv = it.split('=', limit = 2)
                if (kv.size == 2) kv[0].trim().uppercase() to kv[1].trim().uppercase() else null
            }.toMap()
            val freq = parts["FREQ"]?.let { f -> Frequency.entries.firstOrNull { it.name == f } } ?: return null
            val interval = parts["INTERVAL"]?.toIntOrNull() ?: 1
            return if (interval in 1..52) RecurrenceRule(freq, interval) else null
        }
    }
}

data class Recurring(
    val id: String,
    val amountCents: Long,
    val kind: Kind,
    val categoryId: String,
    val description: String,
    val rule: RecurrenceRule,
    val startDate: LocalDate,
    val endDate: LocalDate? = null,
    val paused: Boolean = false,
)

object Recurrence {

    /**
     * Occurrence dates from the start date up to and including [until] (and the end date if set).
     * Monthly and yearly rules keep the start day, clamped to the last day of shorter months
     * (a rule starting Jan 31 falls on Feb 28/29, then Mar 31).
     */
    fun occurrences(rule: RecurrenceRule, start: LocalDate, end: LocalDate?, until: LocalDate): List<LocalDate> {
        val last = if (end != null && end < until) end else until
        if (last < start) return emptyList()
        val out = mutableListOf<LocalDate>()
        var n = 0
        while (true) {
            val d = nth(rule, start, n)
            if (d > last) break
            out += d
            n++
            if (n > 5000) break // safety net for absurd ranges
        }
        return out
    }

    private fun nth(rule: RecurrenceRule, start: LocalDate, n: Int): LocalDate = when (rule.frequency) {
        RecurrenceRule.Frequency.WEEKLY -> start.plus(n * 7 * rule.interval, DateTimeUnit.DAY)
        RecurrenceRule.Frequency.MONTHLY -> addMonthsClamped(start, n * rule.interval)
        RecurrenceRule.Frequency.YEARLY -> addMonthsClamped(start, n * 12 * rule.interval)
    }

    fun addMonthsClamped(start: LocalDate, months: Int): LocalDate {
        val target = MonthKey(start.year, start.month.number).plus(months)
        val day = minOf(start.day, target.lastDay.day)
        return LocalDate(target.year, target.month, day)
    }

    /** The entries a rule should have produced [after] a day and up to [until], with deterministic ids. Paused rules produce none. */
    fun dueEntries(r: Recurring, until: LocalDate, after: LocalDate? = null): List<Entry> {
        if (r.paused) return emptyList()
        return occurrences(r.rule, r.startDate, r.endDate, until).filter { after == null || it > after }.map { date ->
            Entry(
                id = Uuid5.forOccurrence(r.id, date.toString()),
                amountCents = r.amountCents,
                kind = r.kind,
                categoryId = r.categoryId,
                description = r.description,
                date = date,
                recurringId = r.id,
            )
        }
    }

    /**
     * The days before [today] that saving a rule adds entries for. A new one fills in the past from its start. One that was
     * saved before, with [savedStart], leaves the past alone, whatever changed: only an earlier start fills in the time before
     * the old one. The last half interval of that is left out, or a start corrected by a few days would add a second entry.
     */
    fun pastDates(rule: RecurrenceRule, start: LocalDate, end: LocalDate?, savedStart: LocalDate?, today: LocalDate): List<LocalDate> {
        val until = savedStart?.let { minOf(it.minus(rule.days / 2, DateTimeUnit.DAY), today) } ?: today
        return occurrences(rule, start, end, until.minus(1, DateTimeUnit.DAY))
    }

    /** The split purchases that began as a recurring entry. All their parts belong to it, but only the first one says so. */
    fun splitPurchases(entries: List<Entry>): Set<String> = entries.mapNotNullTo(HashSet()) { e -> e.splitId?.takeIf { e.recurringId != null } }

    /** Next occurrence on or after [from], or null if the rule has ended. */
    fun nextOccurrence(r: Recurring, from: LocalDate): LocalDate? = nextOccurrence(r.rule, r.startDate, r.endDate, from)

    fun nextOccurrence(rule: RecurrenceRule, start: LocalDate, end: LocalDate?, from: LocalDate): LocalDate? {
        // A rule that has not started yet is searched from its start, however far ahead that is.
        val horizon = maxOf(from, start).plus(400 * rule.interval, DateTimeUnit.DAY)
        return occurrences(rule, start, end, horizon).firstOrNull { from.daysUntil(it) >= 0 }
    }
}

/** What the active recurring expenses cost. */
data class RecurringTotals(val yearCents: Long, val count: Int) {
    val monthCents: Long get() = (yearCents + 6) / 12

    companion object {
        /** Paused and ended ones cost nothing any more. */
        fun of(recurring: List<Recurring>, today: LocalDate): RecurringTotals {
            val active = recurring.filter { it.kind == Kind.EXPENSE && it.isActive(today) }
            return RecurringTotals(active.sumOf { it.yearCents }, active.size)
        }
    }
}

fun Recurring.isActive(today: LocalDate): Boolean = !paused && Recurrence.nextOccurrence(this, today) != null

/** The cost of a normal year, whatever the interval. */
val Recurring.yearCents: Long
    get() {
        val perYear = when (rule.frequency) {
            RecurrenceRule.Frequency.WEEKLY -> 52
            RecurrenceRule.Frequency.MONTHLY -> 12
            RecurrenceRule.Frequency.YEARLY -> 1
        }
        return (amountCents * perYear + rule.interval / 2) / rule.interval
    }
