package app.expenser.domain

import kotlinx.datetime.LocalDate
import kotlin.math.ceil

/**
 * What the current month will probably come to.
 *
 * - [spentCents]: expenses up to and including today.
 * - [plannedCents]: expenses dated later this month, and recurring ones still to come.
 * - [usualCents]: the everyday spending to expect on the days after today, or null when too little is known.
 * - [availableCents]: the overall budget, or the month's income without one; null without either.
 */
data class Forecast(
    val spentCents: Long,
    val plannedCents: Long,
    val usualCents: Long?,
    val availableCents: Long?,
    val fromBudget: Boolean,
    /** Today included. */
    val daysLeft: Int,
) {
    /** To the dollar: more would claim a precision that a forecast does not have. Null when nothing is left to forecast. */
    val totalCents: Long?
        get() = usualCents?.takeIf { daysLeft > 1 }?.let { (spentCents + plannedCents + it + 50) / 100 * 100 }

    /** What can still be spent on each of the days left, rounded down to the dollar from ten dollars up. Null when nothing is left. */
    val perDayCents: Long?
        get() {
            val left = (availableCents ?: return null) - spentCents - plannedCents
            val perDay = left / daysLeft
            return if (perDay <= 0) null else if (perDay >= 1000) perDay / 100 * 100 else perDay
        }

    /** Something is left so far, but what is still planned takes all of it. */
    val isAllPlanned: Boolean get() = perDayCents == null && availableCents != null && spentCents < availableCents

    companion object {
        /** Earlier months that the everyday spending is taken from. */
        const val MONTHS_BACK = 3
        private const val MIN_DAYS_WITHOUT_HISTORY = 10

        fun of(
            today: LocalDate,
            /** The entries of this month and of the [MONTHS_BACK] before it. */
            entries: List<Entry>,
            /** The date of the very first entry: a month that was only partly recorded says nothing. */
            firstEntry: LocalDate?,
            recurring: List<Recurring>,
            /** With what was carried over from earlier months. */
            overallBudgetCents: Long?,
            /** The ids of recurring entries to come that will not be added. */
            skipped: Set<String> = emptySet(),
        ): Forecast {
            val month = MonthKey.of(today)
            val lastDay = month.lastDay
            val current = entries.filter { it.date in month.firstDay..lastDay }
            val known = current.mapTo(HashSet()) { it.id }
            // The entry that a recurring one was made from has an id of its own.
            fun isHere(r: Recurring) = current.any { it.recurringId == r.id && it.date == r.startDate }
            val coming = recurring.flatMap { r ->
                Recurrence.dueEntries(r, lastDay).filter { it.date > today && it.id !in known && it.id !in skipped && !(it.date == r.startDate && isHere(r)) }
            } + current.filter { it.date > today }
            val spent = current.filter { it.kind == Kind.EXPENSE && it.date <= today }.sumOf { it.amountCents }

            // One-off purchases already planned for later are part of the usual spending, not on top of it.
            val plannedByHand = coming.filter { it.kind == Kind.EXPENSE && it.recurringId == null }.sumOf { it.amountCents }
            val usual = usualPerDay(month, today, entries, firstEntry)
                ?.let { ((it * (lastDay.day - today.day)).toLong() - plannedByHand).coerceAtLeast(0) }

            val income = (current.filter { it.date <= today } + coming).filter { it.kind == Kind.INCOME }.sumOf { it.amountCents }
            val budget = overallBudgetCents?.takeIf { it > 0 }
            return Forecast(
                spentCents = spent,
                plannedCents = coming.filter { it.kind == Kind.EXPENSE }.sumOf { it.amountCents },
                usualCents = usual,
                availableCents = budget ?: income.takeIf { it > 0 },
                fromBudget = budget != null,
                daysLeft = lastDay.day - today.day + 1,
            )
        }

        /** Everyday spending is everything that does not repeat by itself. */
        private fun usualPerDay(month: MonthKey, today: LocalDate, entries: List<Entry>, firstEntry: LocalDate?): Double? {
            val splits = Recurrence.splitPurchases(entries)
            val everyday = entries.filter { it.kind == Kind.EXPENSE && it.recurringId == null && it.splitId !in splits }
            // The same days of earlier months: many people spend more at the start or the end of a month.
            val earlier = (1..MONTHS_BACK).mapNotNull { back ->
                val m = month.plus(-back)
                val days = m.lastDay.day - today.day
                val inMonth = everyday.filter { it.date in m.firstDay..m.lastDay }
                if (firstEntry == null || firstEntry > LocalDate(m.year, m.month, 5) || inMonth.isEmpty() || days <= 0) return@mapNotNull null
                inMonth.filter { it.date.day > today.day }.sumOf { it.amountCents }.toDouble() / days
            }.sorted()
            // The middle one, so that a single expensive month does not count for more than it should.
            if (earlier.isNotEmpty()) return (earlier[(earlier.size - 1) / 2] + earlier[earlier.size / 2]) / 2

            val since = maxOf(month.firstDay, firstEntry ?: return null)
            val days = today.day - since.day + 1
            if (days < MIN_DAYS_WITHOUT_HISTORY) return null
            val perDay = everyday.filter { it.date in since..today }.groupBy { it.date }.map { (_, day) -> day.sumOf { it.amountCents } }
            // Without the most expensive days: a new fridge is not bought every week.
            val left = perDay.sortedDescending().drop(ceil(days * 0.1).toInt())
            return left.sum().toDouble() / days
        }
    }
}
