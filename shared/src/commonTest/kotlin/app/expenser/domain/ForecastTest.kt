package app.expenser.domain

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ForecastTest {
    private val today = LocalDate(2026, 12, 11)
    private var n = 0

    private fun entry(date: LocalDate, cents: Long, kind: Kind = Kind.EXPENSE, recurringId: String? = null) =
        Entry("e${n++}", cents, kind, "c", "", date, recurringId)

    private fun rule(cents: Long, start: LocalDate, kind: Kind = Kind.EXPENSE, paused: Boolean = false) = Recurring(
        "00000000-0000-4000-9000-00000000000${n++}", cents, kind, "c", "", RecurrenceRule(RecurrenceRule.Frequency.MONTHLY), start, paused = paused,
    )

    /** $10 on every day of the month. */
    private fun steady(year: Int, month: Int, days: Int, cents: Long = 1000) = (1..days).map { entry(LocalDate(year, month, it), cents) }

    private fun forecast(entries: List<Entry>, recurring: List<Recurring> = emptyList(), budget: Long? = null, day: LocalDate = today) =
        Forecast.of(day, entries, entries.minOfOrNull { it.date }, recurring, budget)

    @Test fun usualSpendingComesFromTheSameDaysOfEarlierMonths() {
        // November: nothing until the 11th, then $10 a day.
        val f = forecast(steady(2026, 11, 30).filter { it.date.day > 11 } + entry(LocalDate(2026, 11, 1), 50000) + entry(today, 3000))
        assertEquals(3000, f.spentCents)
        assertEquals(20 * 1000, f.usualCents)
        assertEquals(23000, f.totalCents)
        assertEquals(21, f.daysLeft)
    }

    @Test fun oneExpensiveMonthDoesNotCountForMoreThanItShould() {
        val f = forecast(steady(2026, 9, 30) + steady(2026, 10, 31, 90000) + steady(2026, 11, 30, 1200))
        assertEquals(20 * 1200, f.usualCents)
    }

    @Test fun aPartlyRecordedMonthIsNotUsed() {
        val november = steady(2026, 11, 30).filter { it.date.day >= 20 }
        // Eleven days of this month are known instead; the two most expensive are left out.
        val f = forecast(november + steady(2026, 12, 11) + entry(LocalDate(2026, 12, 3), 200000))
        assertEquals((9 * 1000.0 / 11 * 20).toLong(), f.usualCents)
    }

    @Test fun tooLittleIsKnownInTheFirstDays() {
        val f = forecast(steady(2026, 12, 6), budget = 100000, day = LocalDate(2026, 12, 6))
        assertNull(f.usualCents)
        assertNull(f.totalCents)
        assertEquals(94000L / 26 / 100 * 100, f.perDayCents)
    }

    @Test fun whatIsPlannedCanTakeAllThatIsLeft() {
        val rent = rule(90000, LocalDate(2026, 6, 25))
        val f = forecast(listOf(entry(today, 20000)), listOf(rent), budget = 100000)
        assertEquals(null to true, f.perDayCents to f.isAllPlanned)
        assertEquals(false, forecast(listOf(entry(today, 20000)), listOf(rent), budget = 200000).isAllPlanned)
        // Over the budget already, which the bar says.
        assertEquals(false, forecast(listOf(entry(today, 120000)), listOf(rent), budget = 100000).isAllPlanned)
        assertEquals(false, forecast(listOf(entry(today, 20000)), listOf(rent)).isAllPlanned)
    }

    @Test fun recurringEntriesStillToComeArePlanned() {
        val rent = rule(150000, LocalDate(2026, 1, 1))
        val phone = rule(4500, LocalDate(2026, 6, 25))
        val paused = rule(9900, LocalDate(2026, 6, 26), paused = true)
        val paid = Recurrence.dueEntries(rent, today).last()
        val f = forecast(listOf(paid, entry(LocalDate(2026, 12, 20), 8000)), listOf(rent, phone, paused), budget = 300000)
        assertEquals(150000, f.spentCents)
        assertEquals(4500 + 8000, f.plannedCents)
        assertEquals((300000L - 162500) / 21 / 100 * 100, f.perDayCents)
    }

    @Test fun aLaterEntryThatRepeatsIsPlannedOnce() {
        val rent = rule(90000, LocalDate(2026, 12, 20))
        assertEquals(90000, forecast(listOf(entry(LocalDate(2026, 12, 20), 90000, recurringId = rent.id)), listOf(rent)).plannedCents)
    }

    @Test fun plannedPurchasesArePartOfTheUsualSpending() {
        val f = forecast(steady(2026, 11, 30) + entry(LocalDate(2026, 12, 20), 8000))
        assertEquals(8000, f.plannedCents)
        assertEquals(12000, f.usualCents)
        assertEquals(20000, f.totalCents)
    }

    @Test fun incomeCountsWithoutABudgetAndNothingWithoutIncome() {
        val pay = rule(180000, LocalDate(2026, 6, 25), Kind.INCOME)
        val earned = forecast(listOf(entry(today, 4000), entry(LocalDate(2026, 12, 2), 20000, Kind.INCOME)), listOf(pay))
        assertEquals(200000, earned.availableCents)
        assertEquals(false, earned.fromBudget)
        assertEquals(0, earned.plannedCents)
        assertNull(forecast(listOf(entry(today, 4000))).availableCents)
        assertNull(forecast(listOf(entry(today, 4000))).perDayCents)
    }

    @Test fun nothingIsLeftWhenTheBudgetIsUsed() {
        assertNull(forecast(listOf(entry(today, 60000)), budget = 50000).perDayCents)
        assertEquals(47, forecast(listOf(entry(today, 49000)), budget = 50000).perDayCents)
    }

    @Test fun onTheLastDayTheMonthIsWhatItIs() {
        val f = forecast(steady(2026, 10, 31) + steady(2026, 12, 31), budget = 40000, day = LocalDate(2026, 12, 31))
        assertNull(f.totalCents)
        assertEquals(9000, f.perDayCents)
        assertEquals(1, f.daysLeft)
    }

    @Test fun yearlyCostOfSubscriptions() {
        fun every(f: RecurrenceRule.Frequency, interval: Int, cents: Long, end: LocalDate? = null) =
            Recurring("r${n++}", cents, Kind.EXPENSE, "c", "", RecurrenceRule(f, interval), LocalDate(2026, 1, 1), end)
        val monthly = every(RecurrenceRule.Frequency.MONTHLY, 1, 1699)
        assertEquals(20388, monthly.yearCents)
        assertEquals(10000, every(RecurrenceRule.Frequency.YEARLY, 2, 20000).yearCents)
        assertEquals(26000, every(RecurrenceRule.Frequency.WEEKLY, 2, 1000).yearCents)
        val all = listOf(
            monthly, every(RecurrenceRule.Frequency.YEARLY, 1, 12000), monthly.copy(paused = true), monthly.copy(kind = Kind.INCOME),
            every(RecurrenceRule.Frequency.MONTHLY, 1, 500, end = LocalDate(2026, 3, 1)),
        )
        assertEquals(RecurringTotals(32388, 2), RecurringTotals.of(all, today))
        assertEquals(2699, RecurringTotals.of(all, today).monthCents)
    }
}
