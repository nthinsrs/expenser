package app.expenser.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BudgetsTest {
    private val food = Category("food", "Food", null, Kind.EXPENSE, 0, "x", monthlyBudgetCents = 10_000)
    private val snacks = Category("snacks", "Snacks", "food", Kind.EXPENSE, 0, "x")
    private val pets = Category("pets", "Pets", null, Kind.EXPENSE, 0, "x")
    private val cats = listOf(food, snacks, pets)
    private val oct = MonthKey(2026, 10)
    private val nov = MonthKey(2026, 11)
    private val dec = MonthKey(2026, 12)

    private fun of(
        month: MonthKey, past: List<PastBudget> = emptyList(), from: MonthKey? = oct, spent: Map<MonthKey, Map<String, Long>> = emptyMap(),
        overall: Long? = 50_000,
    ) = Budgets.of(month, cats, overall, past, from, current = dec, spent = spent)

    @Test fun withoutCarryingEveryMonthIsTheSame() {
        val b = of(dec, from = null, spent = mapOf(nov to mapOf("food" to 1L)))
        assertEquals(mapOf("food" to Budget(10_000)), b.byCategory)
        assertEquals(Budget(50_000), b.overall)
    }

    @Test fun whatIsLeftAddsUpAndSubCategoriesCount() {
        val spent = mapOf(oct to mapOf("food" to 5_000L, "snacks" to 2_000L), nov to mapOf("food" to 12_000L, "pets" to 1_000L))
        assertEquals(Budget(10_000, 3_000), of(nov, spent = spent).byCategory["food"])
        assertEquals(Budget(10_000, 1_000), of(dec, spent = spent).byCategory["food"])
        assertEquals(Budget(50_000, 43_000 + 50_000 - 13_000), of(dec, spent = spent).overall)
    }

    @Test fun overspendingIsNotCarried() {
        val spent = mapOf(oct to mapOf("food" to 25_000L), nov to mapOf("food" to 9_000L))
        assertEquals(Budget(10_000, 0), of(nov, spent = spent).byCategory["food"])
        assertEquals(Budget(10_000, 1_000), of(dec, spent = spent).byCategory["food"])
    }

    @Test fun onlyFromTheChosenMonthAndNotIntoTheFuture() {
        assertEquals(0, of(oct).byCategory["food"]?.carriedCents)
        assertEquals(10_000, of(dec, from = nov).byCategory["food"]?.carriedCents)
        assertEquals(0, of(MonthKey(2027, 1)).byCategory["food"]?.carriedCents)
    }

    @Test fun aChangedBudgetLeavesEarlierMonthsAlone() {
        val past = listOf(PastBudget("food", nov, 4_000), PastBudget("food", MonthKey(2026, 9), 1_000), PastBudget(Budgets.OVERALL, oct, null))
        assertEquals(1_000, of(MonthKey(2026, 8), past, from = null).byCategory["food"]?.cents)
        assertEquals(4_000, of(oct, past, from = null).byCategory["food"]?.cents)
        assertEquals(10_000, of(dec, past, from = null).byCategory["food"]?.cents)
        assertNull(of(oct, past).overall)
        // October had none, so only November can leave something.
        assertEquals(Budget(50_000, 50_000), of(dec, past).overall)
        assertEquals(Budget(10_000, 4_000 + 4_000), of(dec, past).byCategory["food"])
        // A budget that was removed is still there for the months that had it.
        assertEquals(700, of(nov, listOf(PastBudget("pets", nov, 700)), from = null).byCategory["pets"]?.cents)
        assertNull(of(dec, listOf(PastBudget("pets", nov, 700)), from = null).byCategory["pets"])
    }
}
