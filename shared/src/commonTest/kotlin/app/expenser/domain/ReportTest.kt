package app.expenser.domain

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReportTest {
    private val groceries = Seed.idFor("groceries")
    private val cats = Seed.categories.map { if (it.id == groceries) it.copy(monthlyBudgetCents = 1000) else it }
    private fun e(id: String, date: String) = Entry(id, 100, Kind.EXPENSE, groceries, "", LocalDate.parse(date))

    @Test fun keepsTheEndsOfTheRangeAndSortsOldestFirst() {
        val all = listOf(e("d", "2026-12-01"), e("c", "2026-11-30"), e("b", "2026-11-01"), e("a", "2026-10-31"))
        val r = Report.of(cats, all, LocalDate(2026, 11, 1), LocalDate(2026, 11, 30), Budgets.of(MonthKey(2026, 11), cats, null))
        assertEquals(listOf("b", "c"), r.entries.map { it.id })
        assertEquals(200, r.summary.spentCents)
        assertTrue(r.months.isEmpty())
        assertEquals(1000, r.summary.expenseRows.single().budget?.budgetCents)
    }

    @Test fun aLongerRangeHasMonthsAndNoBudgets() {
        val r = Report.of(cats, listOf(e("a", "2026-02-10")), LocalDate(2026, 1, 1), LocalDate(2026, 12, 31))
        assertEquals(12, r.months.size)
        assertEquals(MonthKey(2026, 1), r.months.first().month)
        assertEquals(null, r.summary.expenseRows.single().budget)
        // Half a month has no meaningful budget either.
        val half = Report.of(cats, listOf(e("a", "2026-02-10")), LocalDate(2026, 2, 1), LocalDate(2026, 2, 14))
        assertEquals(null, half.summary.expenseRows.single().budget)
    }
}

class PdfTest {
    @Test fun crossReferencesPointAtTheirObjects() {
        val pdf = Pdf()
        repeat(3) { pdf.addPage(); pdf.text("Page ${it + 1} (é) \\ 1 234,56 $ − 日本 👍", 40.0, 40.0, 10.0) }
        pdf.onPage(0) { text("first", 1.0, 1.0, 8.0) }
        val text = pdf.build("Dépenses").decodeToString()
        assertTrue(text.all { it.code < 128 }, "offsets are only right when every character is one byte")
        val xref = text.substringAfterLast("startxref\n").substringBefore("\n").toInt()
        assertTrue(text.startsWith("xref\n", xref))
        val rows = text.substring(xref).lines().drop(3).takeWhile { it.endsWith(" n ") }
        assertEquals(5 + 3 * 2, rows.size)
        rows.forEachIndexed { i, row -> assertTrue(text.startsWith("${i + 1} 0 obj\n", row.take(10).toInt())) }
        Regex("/Length (\\d+) >>\nstream\n").findAll(text).forEach {
            assertTrue(text.startsWith("\nendstream", it.range.last + 1 + it.groupValues[1].toInt()))
        }
        assertTrue("(Page 1 \\050\\351\\051 \\134 1 234,56 $ \\226 ?? ?)" in text, text.lines().first { "Page 1" in it })
        assertTrue(text.indexOf("(first)") < text.indexOf("(Page 2"), "drawn on page 1")
    }

    @Test fun widthsAndEllipsis() {
        assertEquals(5.56 * 4, Pdf.textWidth("1234", 10.0), 1e-9)
        assertEquals(Pdf.textWidth("Epicerie", 10.0), Pdf.textWidth("Épicerie", 10.0), 1e-9)
        assertEquals("Short", Pdf.ellipsize("Short", 100.0, 10.0))
        val cut = Pdf.ellipsize("A long description that cannot fit", 60.0, 10.0)
        assertTrue(cut.endsWith("…") && Pdf.textWidth(cut, 10.0) <= 60.0, cut)
    }
}
