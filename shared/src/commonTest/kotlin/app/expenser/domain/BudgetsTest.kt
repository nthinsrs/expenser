package app.expenser.domain

import kotlinx.datetime.LocalDate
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
    ) = Budgets.of(month, cats.map { it.copy(carryFrom = from) }, overall, past, from, current = dec, spent = spent)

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

    @Test fun everyBudgetHasItsOwnChoice() {
        val two = listOf(food.copy(carryFrom = nov), pets.copy(monthlyBudgetCents = 2_000))
        val b = Budgets.of(dec, two, 50_000, current = dec, spent = mapOf(oct to mapOf("food" to 1L), nov to mapOf("food" to 4_000L)))
        assertEquals(mapOf("food" to Budget(10_000, 6_000), "pets" to Budget(2_000)), b.byCategory)
        assertEquals(Budget(50_000), b.overall)
        assertEquals(nov, Budgets.carryStart(nov, true, LocalDate(2026, 12, 5)))
        assertEquals(dec, Budgets.carryStart(null, true, LocalDate(2026, 12, 5)))
        assertNull(Budgets.carryStart(nov, false, LocalDate(2026, 12, 5)))
    }

    @Test fun theUsualMonthIsTheMiddleOne() {
        fun spend(month: Int, cents: Long, category: String = "snacks") = Entry("$month$cents$category", cents, Kind.EXPENSE, category, "", LocalDate(2026, month, 3))
        val entries = listOf(spend(8, 30_400), spend(9, 41_000), spend(10, 300_000), spend(11, 39_600), spend(12, 1), spend(9, 5_000, "pets"))
        val today = LocalDate(2026, 12, 20)
        val usual = Budgets.usual(cats, entries, today)
        // 304, 396, 410 and 3000: halfway between 396 and 410.
        assertEquals(40_000, usual["food"])
        assertNull(usual["pets"], "most months cost nothing")
        assertEquals(43_000, usual[Budgets.OVERALL])
        assertEquals(emptyMap(), Budgets.usual(cats, entries.filter { it.date.month.ordinal >= 10 }, today), "one month is not a habit")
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
