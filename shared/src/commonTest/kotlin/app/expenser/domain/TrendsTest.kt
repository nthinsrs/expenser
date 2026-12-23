package app.expenser.domain

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TrendsTest {
    private val cats = Seed.categories
    private val groceries = Seed.idFor("groceries")
    private val fuel = Seed.idFor("fuel")
    private val transport = Seed.idFor("transport")
    private val today = LocalDate(2026, 12, 22)
    private var n = 0

    private fun e(date: String, cents: Long, category: String = groceries, kind: Kind = Kind.EXPENSE) =
        Entry("t${n++}", cents, kind, category, "", LocalDate.parse(date))

    @Test fun monthsAreFilledAndKindsKeptApart() {
        val list = listOf(e("2026-10-31", 100), e("2026-12-01", 50), e("2026-12-02", 900, Seed.idFor("pay"), Kind.INCOME), e("2025-12-01", 7))
        val months = Trends.months(list, MonthKey(2026, 12), 3)
        assertEquals(
            listOf(MonthTotal(MonthKey(2026, 10), 100, 0), MonthTotal(MonthKey(2026, 11), 0, 0), MonthTotal(MonthKey(2026, 12), 50, 900)),
            months,
        )
    }

    @Test fun averageSkipsTheCurrentMonthAndTheTimeBeforeTheFirstEntry() {
        val list = listOf(e("2026-10-15", 100), e("2026-11-15", 201), e("2026-12-15", 9999))
        val months = Trends.months(list, MonthKey(2026, 12), 6)
        assertEquals(151, Trends.averageSpent(months, LocalDate(2026, 10, 5), today))
        assertEquals(201, Trends.averageSpent(months, LocalDate(2026, 10, 15), today), "October was not recorded from the start")
        // A month without spending after the start does count.
        assertEquals(100, Trends.averageSpent(months, LocalDate(2026, 9, 1), today))
        assertNull(Trends.averageSpent(months, LocalDate(2026, 12, 1), today))
        assertNull(Trends.averageSpent(months, null, today))
    }

    @Test fun theCurrentMonthIsComparedOverTheSameDays() {
        val list = listOf(
            e("2026-12-05", 300), e("2026-12-20", 100, fuel), e("2026-11-22", 200), e("2026-11-23", 5000), e("2026-11-01", 40, transport),
        )
        val c = Trends.changes(cats, list, MonthKey(2026, 12), today)
        assertEquals(LocalDate(2026, 11, 1)..LocalDate(2026, 11, 22), c.previous)
        assertEquals(LocalDate(2026, 12, 1)..today, c.current)
        assertEquals(listOf(groceries to 100L, transport to 60L), c.changes.map { it.category.id to it.differenceCents })
        assertEquals(400, c.currentCents)
        assertEquals(240, c.previousCents)
    }

    @Test fun aPastMonthIsComparedWhole() {
        val list = listOf(e("2026-11-30", 200), e("2026-10-31", 500))
        val c = Trends.changes(cats, list, MonthKey(2026, 11), today)
        assertEquals(LocalDate(2026, 10, 1)..LocalDate(2026, 10, 31), c.previous)
        assertEquals(-300, c.changes.single().differenceCents)
    }

    @Test fun comparingTheEndOfALongMonthWithAShortOne() {
        // On March 30 there is no February 30; on the last day of a month whole months are compared.
        val march = Trends.changes(cats, emptyList(), MonthKey(2027, 3), LocalDate(2027, 3, 30))
        assertEquals(LocalDate(2027, 2, 28), march.previous.endInclusive)
        val february = Trends.changes(cats, emptyList(), MonthKey(2027, 2), LocalDate(2027, 2, 28))
        assertEquals(LocalDate(2027, 1, 31), february.previous.endInclusive)
    }

    @Test fun axisStepsAreRoundAndCoverTheMaximum() {
        assertEquals(listOf(0L, 100L), Trends.axisSteps(0))
        assertEquals(listOf(0L, 100_000L, 200_000L, 300_000L, 400_000L), Trends.axisSteps(321_000))
        assertEquals(listOf(0L, 50_000L, 100_000L, 150_000L), Trends.axisSteps(145_000))
        assertEquals(listOf(0L, 500L, 1000L), Trends.axisSteps(1000))
        for (max in listOf(1L, 99, 101, 4999, 5001, 99_999, 1_234_567, 987_654_321)) {
            val steps = Trends.axisSteps(max)
            kotlin.test.assertTrue(steps.last() >= max && steps.size in 2..5, "$max: $steps")
            kotlin.test.assertTrue(steps.all { it % 100 == 0L })
        }
    }
}
