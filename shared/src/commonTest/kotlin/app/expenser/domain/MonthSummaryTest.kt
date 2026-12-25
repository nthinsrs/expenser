package app.expenser.domain

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MonthSummaryTest {
    private val transport = Category("t", "Transport", null, Kind.EXPENSE, 0, "transport", monthlyBudgetCents = 10_000)
    private val fuel = Category("f", "Fuel", "t", Kind.EXPENSE, 0, "fuel")
    private val parking = Category("p", "Parking", "t", Kind.EXPENSE, 0, "parking")
    private val groceries = Category("g", "Groceries", null, Kind.EXPENSE, 0, "groceries")
    private val health = Category("h", "Health", null, Kind.EXPENSE, 0, "health", monthlyBudgetCents = 5_000)
    private val pay = Category("pay", "Pay", null, Kind.INCOME, 0, "pay")
    private val cats = listOf(transport, fuel, parking, groceries, health, pay)

    private var n = 0
    private fun e(cents: Long, cat: Category, kind: Kind = cat.kind) =
        Entry("e${n++}", cents, kind, cat.id, "", LocalDate(2026, 12, 3))

    @Test fun subCategoriesRollUpIntoParent() {
        val s = MonthAggregator.summarize(cats, listOf(e(4_000, fuel), e(1_500, parking), e(500, transport), e(2_000, groceries)), Budgets.of(MonthKey(2026, 12), cats, null))
        assertEquals(8_000, s.spentCents)
        val t = s.expenseRows.first { it.category.id == "t" }
        assertEquals(6_000, t.totalCents)
        assertEquals(3, t.entryCount)
        assertEquals(75, t.percentOfMonth)
        assertTrue(s.expenseRows.none { it.category.id == "f" || it.category.id == "p" })
        assertEquals(listOf("t", "g", "h"), s.expenseRows.map { it.category.id }) // sorted by total, budgeted empty last
    }

    @Test fun aNewCategoryGetsAColourOfItsOwn() {
        val red = groceries.copy(id = "r", colour = 1)
        val blue = red.copy(id = "b", colour = 2)
        fun colour(others: List<Category>, parent: Category? = null) = Category.colourFor(Kind.EXPENSE, parent, others, listOf(1, 2, 3))
        assertEquals(3, colour(listOf(red, blue)))
        assertEquals(2, colour(listOf(red, blue.copy(archived = true), pay.copy(colour = 3))))
        assertEquals(1, colour(listOf(red, blue, red.copy(id = "g", colour = 3))), "from the start again")
        assertEquals(2, colour(listOf(red), blue))
    }

    @Test fun aCategoryShowsWhatItsPartsCost() {
        fun parts(vararg entries: Entry) = MonthAggregator.partsOf("t", cats, entries.toList()).map { Triple(it.category.id, it.totalCents, it.percentOfMonth) }
        assertEquals(
            listOf(Triple("f", 6_000L, 60), Triple("p", 2_500L, 25), Triple("t", 1_500L, 15)),
            parts(e(4_000, fuel), e(1_500, transport), e(2_500, parking), e(2_000, fuel)),
        )
        assertEquals(emptyList(), parts(e(4_000, fuel), e(2_000, fuel)), "the total says the same")
        assertEquals(emptyList(), parts())
    }

    @Test fun budgetedCategoryShownEvenWhenEmpty() {
        val s = MonthAggregator.summarize(cats, listOf(e(2_000, groceries)), Budgets.of(MonthKey(2026, 12), cats, null))
        val h = s.expenseRows.first { it.category.id == "h" }
        assertEquals(0, h.totalCents)
        assertEquals(Tone.NORMAL, assertNotNull(h.budget).tone)
    }

    @Test fun budgetTones() {
        assertEquals(Tone.NORMAL, BudgetStatus(7_999, 10_000).tone)
        assertEquals(Tone.WARNING, BudgetStatus(8_000, 10_000).tone)
        assertEquals(Tone.WARNING, BudgetStatus(10_000, 10_000).tone)
        assertEquals(Tone.DANGER, BudgetStatus(10_001, 10_000).tone)
    }

    @Test fun incomeNeverCountsTowardBudgets() {
        // An income entry filed under an expense category must not consume its budget.
        val s = MonthAggregator.summarize(cats, listOf(e(9_000, transport, Kind.INCOME), e(1_000, fuel)), Budgets.of(MonthKey(2026, 12), cats, null))
        val t = s.expenseRows.first { it.category.id == "t" }
        assertEquals(1_000, t.totalCents)
        val budget = assertNotNull(t.budget)
        assertEquals(1_000, budget.spentCents)
        assertEquals(Tone.NORMAL, budget.tone)
        assertEquals(1_000, s.spentCents)
        assertEquals(9_000, s.incomeCents)
        assertTrue(s.incomeRows.all { it.budget == null })
    }

    @Test fun entriesForRootIncludeSubCategories() {
        val list = listOf(e(4_000, fuel), e(1_500, parking), e(2_000, groceries))
        assertEquals(listOf(fuel, parking).map { it.id }.toSet(), MonthAggregator.entriesOf("t", cats, list).map { it.categoryId }.toSet())
        assertEquals(listOf(fuel.id), MonthAggregator.entriesOf(fuel.id, cats, list).map { it.categoryId })
    }

    @Test fun orphanEntryIsKeptNotDropped() {
        val orphan = Entry("x", 700, Kind.EXPENSE, "missing", "", LocalDate(2026, 12, 1))
        val s = MonthAggregator.summarize(cats, listOf(orphan), Budgets.of(MonthKey(2026, 12), cats, null))
        assertEquals(700, s.spentCents)
        assertEquals(700, s.expenseRows.first { it.category.id == "missing" }.totalCents)
    }
}

class HeadlineRuleTest {
    @Test fun noIncomeShowsSpentOnly() {
        val h = Headline.of(spentCents = 120_000, incomeCents = 0, hasIncomeEntries = false)
        val spentOnly = assertIs<Headline.SpentOnly>(h)
        assertEquals(120_000, spentOnly.spentCents)
    }

    @Test fun noIncomeNeverProducesBalanceEvenWhenSummarized() {
        val cat = Category("g", "G", null, Kind.EXPENSE, 0, "x")
        val s = MonthAggregator.summarize(listOf(cat), listOf(Entry("1", 5_000, Kind.EXPENSE, "g", "", LocalDate(2026, 1, 2))), MonthBudgets.NONE)
        assertIs<Headline.SpentOnly>(s.headline)
        assertNull((s.headline as? Headline.WithIncome)?.leftCents)
    }

    @Test fun withIncomeShowsLeft() {
        val h = assertIs<Headline.WithIncome>(Headline.of(spentCents = 50_000, incomeCents = 200_000, hasIncomeEntries = true))
        assertEquals(150_000, h.leftCents)
        assertEquals(Tone.NORMAL, h.leftTone)
    }

    @Test fun leftIsAmberBelowTenPercent() {
        val atTen = assertIs<Headline.WithIncome>(Headline.of(90_000, 100_000, true))
        assertEquals(Tone.NORMAL, atTen.leftTone) // exactly 10% left is not "below"
        val below = assertIs<Headline.WithIncome>(Headline.of(90_001, 100_000, true))
        assertEquals(Tone.WARNING, below.leftTone)
        val zero = assertIs<Headline.WithIncome>(Headline.of(100_000, 100_000, true))
        assertEquals(Tone.WARNING, zero.leftTone)
    }

    @Test fun leftIsRedOnlyWhenNegative() {
        val h = assertIs<Headline.WithIncome>(Headline.of(100_001, 100_000, true))
        assertEquals(-1, h.leftCents)
        assertEquals(Tone.DANGER, h.leftTone)
    }
}

class MonthKeyTest {
    @Test fun arithmetic() {
        assertEquals(MonthKey(2027, 1), MonthKey(2026, 12).plus(1))
        assertEquals(MonthKey(2025, 12), MonthKey(2026, 1).plus(-1))
        assertEquals(LocalDate(2028, 2, 29), MonthKey(2028, 2).lastDay)
        assertEquals(-13, MonthKey(2026, 12).monthsUntil(MonthKey(2025, 11)))
    }
}
