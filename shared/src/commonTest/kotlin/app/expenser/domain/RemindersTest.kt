package app.expenser.domain

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RemindersTest {
    private val groceries = Seed.idFor("groceries")
    private val month = MonthKey(2026, 12)
    private val cats = Seed.categories.map { if (it.id == groceries) it.copy(monthlyBudgetCents = 10_000) else it }
    private fun budgets(overall: Long?) = Budgets.of(month, cats, overall)
    private fun spent(cents: Long, category: String = groceries) = Entry("e$cents", cents, Kind.EXPENSE, category, "", LocalDate(2026, 12, 3))

    @Test fun budgetsNeedAttentionFrom80Percent() {
        assertTrue(Reminders.budgets(cats, listOf(spent(7999)), budgets(null), month).isEmpty())
        val at80 = Reminders.budgets(cats, listOf(spent(8000)), budgets(null), month).single()
        assertEquals(false, at80.exceeded)
        val over = Reminders.budgets(cats, listOf(spent(10_001)), budgets(10_000), month)
        assertEquals(listOf(null, groceries), over.map { it.category?.id })
        assertTrue(over.all { it.exceeded })
        assertTrue(at80.key != over.last().key, "80% and 100% are two reminders")
    }

    @Test fun onlyTheBudgetsAnEntryCrossedAreReported() {
        val before = Reminders.budgets(cats, listOf(spent(8500)), budgets(100_000), month)
        assertTrue(Reminders.crossed(before, Reminders.budgets(cats, listOf(spent(9000)), budgets(100_000), month)).isEmpty())
        assertEquals(groceries, Reminders.crossed(before, Reminders.budgets(cats, listOf(spent(10_100)), budgets(100_000), month)).single().category?.id)
    }

    @Test fun missingAfterTwoWholeDays() {
        val today = LocalDate(2026, 12, 23)
        val long = LocalDate(2026, 12, 20)
        assertEquals(long, Reminders.missing(long, long, today)?.since)
        assertEquals(long, Reminders.missing(long, null, today)?.since)
        assertEquals(null, Reminders.missing(LocalDate(2026, 12, 21), long, today))
        assertEquals(null, Reminders.missing(null, null, today))
        // A statement that ends on the 20th was imported yesterday.
        assertEquals(null, Reminders.missing(long, LocalDate(2026, 12, 22), today))
        assertEquals(long, Reminders.missing(long, LocalDate(2027, 12, 22), today)?.since)
    }

    @Test fun upcomingLooksAtTomorrowOnly() {
        fun r(id: String, start: LocalDate, paused: Boolean = false, end: LocalDate? = null) =
            Recurring(id, 100, Kind.EXPENSE, groceries, "", RecurrenceRule(RecurrenceRule.Frequency.MONTHLY), start, end, paused)
        val today = LocalDate(2026, 12, 31)
        val rules = listOf(
            r("tomorrow", LocalDate(2026, 1, 1)), r("today", LocalDate(2026, 1, 31)), r("paused", LocalDate(2026, 1, 1), paused = true),
            r("ended", LocalDate(2026, 1, 1), end = LocalDate(2026, 12, 31)), r("starts", LocalDate(2027, 1, 1)),
        )
        val due = Reminders.upcoming(rules, today)
        assertEquals(listOf("tomorrow", "starts"), due.map { it.recurring.id })
        assertEquals("due:tomorrow:2027-01-01", due.first().key)
    }
}
