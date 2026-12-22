package app.expenser.domain

import kotlinx.datetime.LocalDate

/** A budget in one month. [carriedCents] was left over from the months before and comes on top. */
data class Budget(val baseCents: Long, val carriedCents: Long = 0) {
    val cents: Long get() = baseCents + carriedCents
}

/** The budgets that apply in one month. */
data class MonthBudgets(val overall: Budget?, val byCategory: Map<String, Budget>) {
    companion object {
        val NONE = MonthBudgets(null, emptyMap())
    }
}

/** What the budget of [categoryId] was up to and including [until], before it was changed. Null: there was none. */
data class PastBudget(val categoryId: String, val until: MonthKey, val amountCents: Long?)

object Budgets {
    /** Stands for a category id in the budget that covers all spending. */
    const val OVERALL = "overall"

    /** From when a budget carries over after its form was saved. Something that was on already keeps its start. */
    fun carryStart(before: MonthKey?, on: Boolean, today: LocalDate): MonthKey? = if (on) before ?: MonthKey.of(today) else null

    private const val USUAL_MONTHS = 6

    /**
     * What a month usually costs, for every top-level category and for all spending ([OVERALL]): the middle one of the last
     * full months, so that one expensive month does not count for more than it should. Only with two such months or more.
     */
    fun usual(categories: List<Category>, entries: List<Entry>, today: LocalDate): Map<String, Long> {
        val byId = categories.associateBy { it.id }
        val first = entries.minOfOrNull { it.date } ?: return emptyMap()
        // A month that was only partly recorded says nothing.
        val since = MonthKey.of(first).let { if (first.day > 5) it.plus(1) else it }
        val months = (1..USUAL_MONTHS).map { MonthKey.of(today).plus(-it) }.filter { it >= since }
        if (months.size < 2) return emptyMap()
        val spent = entries.filter { it.kind == Kind.EXPENSE && MonthKey.of(it.date) in months }
        fun middle(list: List<Entry>): Long {
            val sums = list.groupBy { MonthKey.of(it.date) }.mapValues { (_, e) -> e.sumOf { it.amountCents } }
            val sorted = months.map { sums[it] ?: 0 }.sorted()
            val cents = (sorted[(sorted.size - 1) / 2] + sorted[sorted.size / 2]) / 2
            // Rounded: it is a suggestion, not a sum.
            val step = if (cents >= 100_000) 5_000 else if (cents >= 10_000) 1_000 else 500
            return (cents + step / 2) / step * step
        }
        return (spent.groupBy { MonthAggregator.rootId(it.categoryId, byId) } + (OVERALL to spent)).mapValues { (_, list) -> middle(list) }.filterValues { it > 0 }
    }

    fun of(
        month: MonthKey,
        categories: List<Category>,
        overallCents: Long?,
        past: List<PastBudget> = emptyList(),
        /** The month from which unused budget moves on to the next one, for the overall budget. The others have it in their category. */
        overallCarryFrom: MonthKey? = null,
        /** Later months than this one start without anything carried over: this month is not finished. */
        current: MonthKey = month,
        /** Expenses per month and category. Only needed for what is carried over. */
        spent: Map<MonthKey, Map<String, Long>> = emptyMap(),
    ): MonthBudgets {
        val byId = categories.associateBy { it.id }
        val pastOf = past.groupBy { it.categoryId }

        fun budget(id: String, now: Long?, carryFrom: MonthKey?, spentIn: (MonthKey) -> Long): Budget? {
            fun base(m: MonthKey): Long? {
                val change = pastOf[id].orEmpty().filter { it.until >= m }.minByOrNull { it.until }
                return (if (change != null) change.amountCents else now)?.takeIf { it > 0 }
            }
            val base = base(month) ?: return null
            var carried = 0L
            if (carryFrom != null && month <= current) {
                var m: MonthKey = carryFrom
                while (m < month) {
                    // Overspending is not carried over: every month starts with at least its own budget.
                    carried = base(m)?.let { (it + carried - spentIn(m)).coerceAtLeast(0) } ?: 0
                    m = m.plus(1)
                }
            }
            return Budget(base, carried)
        }

        val spentByRoot = spent.mapValues { (_, cents) ->
            cents.entries.groupBy({ MonthAggregator.rootId(it.key, byId) }, { it.value }).mapValues { it.value.sum() }
        }
        val byCategory = categories.filter { it.kind == Kind.EXPENSE && it.parentId == null }.mapNotNull { c ->
            budget(c.id, c.monthlyBudgetCents, c.carryFrom) { spentByRoot[it]?.get(c.id) ?: 0 }?.let { c.id to it }
        }
        return MonthBudgets(budget(OVERALL, overallCents, overallCarryFrom) { spent[it]?.values?.sum() ?: 0 }, byCategory.toMap())
    }
}
