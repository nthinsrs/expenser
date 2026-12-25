package app.expenser.domain

/** Colour signal for amounts and bars. */
enum class Tone { NORMAL, WARNING, DANGER }

/** [carriedCents] is the part of the budget that was left over from earlier months. */
data class BudgetStatus(val spentCents: Long, val budgetCents: Long, val carriedCents: Long = 0) {
    constructor(spentCents: Long, budget: Budget) : this(spentCents, budget.cents, budget.carriedCents)

    /** Fraction used, may exceed 1. */
    val fraction: Float get() = if (budgetCents <= 0) 0f else spentCents.toFloat() / budgetCents.toFloat()

    /** Amber from 80% used, red only when over the budget. */
    val tone: Tone
        get() = when {
            spentCents > budgetCents -> Tone.DANGER
            spentCents * 10 >= budgetCents * 8 -> Tone.WARNING
            else -> Tone.NORMAL
        }

    val remainingCents: Long get() = budgetCents - spentCents
}

/** One top-level category in a month, with its sub-categories rolled up into it. */
data class CategoryTotal(
    val category: Category,
    val totalCents: Long,
    /** Whole percent of the month's total for the same kind. */
    val percentOfMonth: Int,
    val entryCount: Int,
    val budget: BudgetStatus?,
)

/** What the month header is allowed to show. */
sealed interface Headline {
    val spentCents: Long

    /** No income recorded this month: show spending only. Never a balance, never a negative number. */
    data class SpentOnly(override val spentCents: Long) : Headline

    /** Income recorded: show income, spent and what is left. */
    data class WithIncome(
        val incomeCents: Long,
        override val spentCents: Long,
    ) : Headline {
        val leftCents: Long get() = incomeCents - spentCents

        /** Amber when below 10% of income, red only when negative. */
        val leftTone: Tone
            get() = when {
                leftCents < 0 -> Tone.DANGER
                leftCents * 10 < incomeCents -> Tone.WARNING
                else -> Tone.NORMAL
            }
    }

    companion object {
        fun of(spentCents: Long, incomeCents: Long, hasIncomeEntries: Boolean): Headline =
            if (!hasIncomeEntries) SpentOnly(spentCents) else WithIncome(incomeCents, spentCents)
    }
}

data class MonthSummary(
    val spentCents: Long,
    val incomeCents: Long,
    val hasIncome: Boolean,
    /** The budget for all spending. */
    val overall: BudgetStatus?,
    val expenseRows: List<CategoryTotal>,
    val incomeRows: List<CategoryTotal>,
) {
    val headline: Headline get() = Headline.of(spentCents, incomeCents, hasIncome)
}

/** Everything the page of a month shows. */
class MonthOverview(
    val summary: MonthSummary,
    val categories: List<Category>,
    val hasEntries: Boolean,
    /** The rest is only there for the month it is now. */
    val forecast: Forecast? = null,
    val favourites: List<Favourite> = emptyList(),
    /** Those that are not reached yet. */
    val goals: List<Goal> = emptyList(),
)

object MonthAggregator {

    /** Stands in for a category that no longer exists. */
    fun unknownCategory(id: String, kind: Kind) = Category(id, "?", null, kind, 0xFF9E9E9E, "other")

    /** The top-level category id an entry rolls up into. */
    fun rootId(categoryId: String, byId: Map<String, Category>): String =
        byId[categoryId]?.parentId?.takeIf { byId.containsKey(it) } ?: categoryId

    /** Whether something in [categoryId] belongs to the category [id], or to one of its sub-categories. */
    fun isIn(categoryId: String, id: String, byId: Map<String, Category>) = categoryId == id || rootId(categoryId, byId) == id

    /**
     * Aggregates one month. [entries] must already be limited to the month and exclude deleted rows.
     * Sub-category totals roll up into their parent. Income never counts toward budgets.
     */
    fun summarize(categories: List<Category>, entries: List<Entry>, budgets: MonthBudgets): MonthSummary {
        val byId = categories.associateBy { it.id }
        val expenses = entries.filter { it.kind == Kind.EXPENSE }
        val incomes = entries.filter { it.kind == Kind.INCOME }
        val spent = expenses.sumOf { it.amountCents }
        val income = incomes.sumOf { it.amountCents }

        val expenseRows = rows(expenses, spent, byId, Kind.EXPENSE, budgets.byCategory)
        val incomeRows = rows(incomes, income, byId, Kind.INCOME, emptyMap())
        return MonthSummary(spent, income, incomes.isNotEmpty(), budgets.overall?.let { BudgetStatus(spent, it) }, expenseRows, incomeRows)
    }

    private fun rows(
        entries: List<Entry>,
        monthTotal: Long,
        byId: Map<String, Category>,
        kind: Kind,
        budgets: Map<String, Budget>,
    ): List<CategoryTotal> {
        val grouped = entries.groupBy { rootId(it.categoryId, byId) }
        // A category with a budget is listed even when nothing was spent.
        val budgetedIds = budgets.keys.filter { byId[it]?.archived == false }
        val ids = (grouped.keys + budgetedIds).distinct()
        return ids.map { id ->
            val list = grouped[id].orEmpty()
            val total = list.sumOf { it.amountCents }
            val category = byId[id] ?: unknownCategory(id, kind)
            CategoryTotal(
                category = category,
                totalCents = total,
                percentOfMonth = Money.percent(total, monthTotal),
                entryCount = list.size,
                budget = budgets[id]?.let { BudgetStatus(total, it) },
            )
        }.sortedWith(compareByDescending<CategoryTotal> { it.totalCents }.thenBy { it.category.sortOrder })
    }

    /**
     * What each sub-category comes to, for [entries] that all roll up into [rootId], largest first. The entries that are in none
     * of them stand under the top-level category itself. Empty when everything is in one place.
     */
    fun partsOf(rootId: String, categories: List<Category>, entries: List<Entry>): List<CategoryTotal> {
        val byId = categories.associateBy { it.id }
        val root = byId[rootId] ?: return emptyList()
        val total = entries.sumOf { it.amountCents }
        val groups = entries.groupBy { it.categoryId }
        if (groups.size < 2) return emptyList()
        return groups.map { (id, list) ->
            val cents = list.sumOf { it.amountCents }
            CategoryTotal(byId[id] ?: root, cents, Money.percent(cents, total), list.size, budget = null)
        }.sortedWith(compareByDescending<CategoryTotal> { it.totalCents }.thenBy { it.category.sortOrder })
    }

    /** The [entries] of one category and its sub-categories, newest first. */
    fun entriesOf(categoryId: String, categories: List<Category>, entries: List<Entry>): List<Entry> {
        val byId = categories.associateBy { it.id }
        return entries.filter { isIn(it.categoryId, categoryId, byId) }.sortedByDescending { it.date }
    }
}
