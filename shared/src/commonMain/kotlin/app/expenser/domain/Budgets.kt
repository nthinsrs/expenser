package app.expenser.domain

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

    fun of(
        month: MonthKey,
        categories: List<Category>,
        overallCents: Long?,
        past: List<PastBudget> = emptyList(),
        /** The month from which unused budget moves on to the next one, or null when it does not. */
        carryFrom: MonthKey? = null,
        /** Later months than this one start without anything carried over: this month is not finished. */
        current: MonthKey = month,
        /** Expenses per month and category. Only needed with [carryFrom]. */
        spent: Map<MonthKey, Map<String, Long>> = emptyMap(),
    ): MonthBudgets {
        val byId = categories.associateBy { it.id }
        val pastOf = past.groupBy { it.categoryId }

        fun budget(id: String, now: Long?, spentIn: (MonthKey) -> Long): Budget? {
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
            budget(c.id, c.monthlyBudgetCents) { spentByRoot[it]?.get(c.id) ?: 0 }?.let { c.id to it }
        }
        return MonthBudgets(budget(OVERALL, overallCents) { spent[it]?.values?.sum() ?: 0 }, byCategory.toMap())
    }
}
