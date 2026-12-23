package app.expenser.domain

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlanningTest {
    private val day = LocalDate(2026, 12, 22)

    @Test fun aGoalSaysWhatToPutAside() {
        val goal = Goal("g", "Trip", 100_000, LocalDate(2027, 3, 15), 40_000)
        assertEquals(20_000, goal.perMonthCents(day))
        assertEquals(3_400, goal.copy(savedCents = 90_000).perMonthCents(day), "up to the dollar")
        assertEquals(60_000, goal.copy(targetDate = LocalDate(2026, 12, 30)).perMonthCents(day), "less than a month is one")
        assertNull(goal.copy(targetDate = null).perMonthCents(day))
        assertNull(goal.copy(targetDate = LocalDate(2026, 12, 21)).perMonthCents(day))
        val done = goal.copy(savedCents = 120_000)
        assertTrue(done.isReached)
        assertNull(done.perMonthCents(day))
        assertEquals(1f, done.fraction)
    }

    @Test fun tagTotals() {
        fun e(id: String, cents: Long, date: Int, vararg tags: String, kind: Kind = Kind.EXPENSE) =
            Entry(id, cents, kind, "c", "", LocalDate(2026, 12, date), tagIds = tags.toList())
        val entries = listOf(e("1", 100, 3, "trip"), e("2", 250, 9, "trip", "work"), e("3", 40, 5, "trip", kind = Kind.INCOME), e("4", 999, 20), e("5", 1, 1, "gone"))
        val totals = TagTotal.of(listOf(Tag("trip", "Trip"), Tag("new", "New"), Tag("work", "Work"), Tag("old", "Old")).dropLast(1), entries)
        assertEquals(listOf("new", "trip", "work"), totals.map { it.tag.id })
        assertEquals(TagTotal(Tag("trip", "Trip"), 350, 40, 3, LocalDate(2026, 12, 3), LocalDate(2026, 12, 9)), totals[1])
    }

    @Test fun searchAndExportKnowTags() {
        val cat = Category("c", "Food", null, Kind.EXPENSE, 0, "x")
        val tag = Tag("t", "Québec; 2026")
        val entries = listOf(Entry("1", 100, Kind.EXPENSE, "c", "a", day, tagIds = listOf("t", "gone")), Entry("2", 100, Kind.EXPENSE, "c", "b", day))
        fun ids(f: EntryFilter) = f.apply(entries, listOf(cat), listOf(tag)) { it.name }.map { it.id }
        assertEquals(listOf("1"), ids(EntryFilter(query = "québec")))
        assertEquals(listOf("1"), ids(EntryFilter(query = "QUEBEC")))
        assertEquals(listOf("1"), ids(EntryFilter(tagId = "t")))
        assertEquals("2026-12-22,expense,1.00,Food,,a,Québec; 2026", Csv.export(entries, listOf(cat), listOf(tag)) { it.name }.lines()[1])
    }

    @Test fun monthsAsText() {
        assertEquals("2026-03", MonthKey(2026, 3).text)
        assertEquals(MonthKey(2026, 3), MonthKey.parse("2026-03"))
        assertNull(MonthKey.parse("2026-13"))
        assertNull(MonthKey.parse(""))
    }
}
