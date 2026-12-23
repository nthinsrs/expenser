package app.expenser.domain

import kotlinx.datetime.LocalDate

data class MonthTotal(val month: MonthKey, val spentCents: Long, val incomeCents: Long)

/** [previousCents] covers the same days of the month before; see [Trends.changes]. */
data class CategoryChange(val category: Category, val currentCents: Long, val previousCents: Long) {
    val differenceCents: Long get() = currentCents - previousCents
}

/** Two stretches of days being compared, both inclusive. */
data class Comparison(
    val current: ClosedRange<LocalDate>,
    val previous: ClosedRange<LocalDate>,
    val changes: List<CategoryChange>,
) {
    val currentCents: Long get() = changes.sumOf { it.currentCents }
    val previousCents: Long get() = changes.sumOf { it.previousCents }
}

object Trends {
    /** Totals of the [count] months ending with [last], oldest first. Months without entries are zero. */
    fun months(entries: List<Entry>, last: MonthKey, count: Int): List<MonthTotal> {
        val byMonth = entries.groupBy { MonthKey.of(it.date) }
        return (count - 1 downTo 0).map { back ->
            val month = last.plus(-back)
            val list = byMonth[month].orEmpty()
            MonthTotal(
                month,
                spentCents = list.filter { it.kind == Kind.EXPENSE }.sumOf { it.amountCents },
                incomeCents = list.filter { it.kind == Kind.INCOME }.sumOf { it.amountCents },
            )
        }
    }

    /**
     * Average spending per month. Leaves out the current month, which is not over yet, and the months
     * that were not recorded from the start. Null when that leaves no month at all.
     */
    fun averageSpent(months: List<MonthTotal>, firstEntry: LocalDate?, today: LocalDate): Long? {
        if (firstEntry == null) return null
        val first = MonthKey.of(firstEntry).plus(if (firstEntry.day > 5) 1 else 0)
        val full = months.filter { it.month >= first && it.month < MonthKey.of(today) }
        return if (full.isEmpty()) null else Money.divRound(full.sumOf { it.spentCents }, full.size.toLong())
    }

    /**
     * What each top-level category cost in [month] compared with the month before, biggest change first.
     * For the current month only the same number of days is compared, so that a month that has just
     * started does not look cheap.
     */
    fun changes(categories: List<Category>, entries: List<Entry>, month: MonthKey, today: LocalDate): Comparison {
        val before = month.plus(-1)
        val current = month.firstDay..(if (month.contains(today)) today else month.lastDay)
        val previousEnd = if (current.endInclusive == month.lastDay) before.lastDay
        else LocalDate(before.year, before.month, minOf(today.day, before.lastDay.day))
        val previous = before.firstDay..previousEnd

        val byId = categories.associateBy { it.id }
        fun totals(range: ClosedRange<LocalDate>) = entries
            .filter { it.kind == Kind.EXPENSE && it.date in range }
            .groupBy { MonthAggregator.rootId(it.categoryId, byId) }
            .mapValues { (_, list) -> list.sumOf { it.amountCents } }

        val now = totals(current)
        val then = totals(previous)
        val changes = (now.keys + then.keys).map { id ->
            CategoryChange(byId[id] ?: MonthAggregator.unknownCategory(id, Kind.EXPENSE), now[id] ?: 0, then[id] ?: 0)
        }.sortedWith(
            compareByDescending<CategoryChange> { kotlin.math.abs(it.differenceCents) }
                .thenByDescending { it.currentCents }
                .thenBy { it.category.sortOrder },
        )
        return Comparison(current, previous, changes)
    }

    /** Rounded axis steps from 0 up to at least [maxCents]: 1, 2, 2.5 or 5 times a power of ten dollars. */
    fun axisSteps(maxCents: Long, steps: Int = 4): List<Long> {
        val raw = maxOf(maxCents, 100L)
        var unit = 100L
        while (true) {
            for (step in listOf(unit, unit * 2, unit * 5 / 2, unit * 5)) {
                // 2.5 dollars would put cents on the axis.
                if (step % 100 != 0L) continue
                if (step * steps >= raw) {
                    val needed = ((raw + step - 1) / step).toInt()
                    return (0..needed).map { it * step }
                }
            }
            unit *= 10
        }
    }
}
