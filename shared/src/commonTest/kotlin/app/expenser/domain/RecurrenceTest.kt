package app.expenser.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate

class Uuid5Test {
    @Test fun matchesRfcReferenceVector() {
        // uuid5(NAMESPACE_DNS, "python.org") from Python's uuid module
        assertEquals("886313e1-3b8a-5372-9b90-0c9aee199e5d", Uuid5.from("6ba7b810-9dad-11d1-80b4-00c04fd430c8", "python.org"))
    }

    @Test fun sha1KnownAnswers() {
        fun hex(s: String) = Sha1.digest(s.encodeToByteArray()).joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
        assertEquals("da39a3ee5e6b4b0d3255bfef95601890afd80709", hex(""))
        assertEquals("a9993e364706816aba3e25717850c26c9cd0d89d", hex("abc"))
        assertEquals("84983e441c3bd26ebaae4aa1f95129e5e54670f1", hex("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq"))
    }

    @Test fun occurrenceIdsAreDeterministicAndDistinct() {
        val a = Uuid5.forOccurrence("r1", "2026-12-01")
        assertEquals(a, Uuid5.forOccurrence("r1", "2026-12-01"))
        assertNotEquals(a, Uuid5.forOccurrence("r1", "2027-01-01"))
        assertNotEquals(a, Uuid5.forOccurrence("r2", "2026-12-01"))
        assertEquals('5', a[14])
    }
}

class RecurrenceTest {
    private val monthly = RecurrenceRule(RecurrenceRule.Frequency.MONTHLY)

    @Test fun ruleRoundTrip() {
        val r = RecurrenceRule(RecurrenceRule.Frequency.WEEKLY, 2)
        assertEquals(r, RecurrenceRule.parse(r.encode()))
        assertEquals(monthly, RecurrenceRule.parse("FREQ=MONTHLY"))
        assertNull(RecurrenceRule.parse("FREQ=HOURLY"))
        assertNull(RecurrenceRule.parse("garbage"))
    }

    @Test fun monthlyClampsToMonthEnd() {
        val d = Recurrence.occurrences(monthly, LocalDate(2027, 1, 31), null, LocalDate(2027, 4, 30))
        assertEquals(listOf(LocalDate(2027, 1, 31), LocalDate(2027, 2, 28), LocalDate(2027, 3, 31), LocalDate(2027, 4, 30)), d)
    }

    @Test fun yearlyLeapDay() {
        val yearly = RecurrenceRule(RecurrenceRule.Frequency.YEARLY)
        val d = Recurrence.occurrences(yearly, LocalDate(2028, 2, 29), null, LocalDate(2032, 3, 1))
        assertEquals(listOf(LocalDate(2028, 2, 29), LocalDate(2029, 2, 28), LocalDate(2030, 2, 28), LocalDate(2031, 2, 28), LocalDate(2032, 2, 29)), d)
    }

    @Test fun biweeklyAndEndDate() {
        val rule = RecurrenceRule(RecurrenceRule.Frequency.WEEKLY, 2)
        val d = Recurrence.occurrences(rule, LocalDate(2026, 12, 4), LocalDate(2027, 1, 14), LocalDate(2027, 6, 1))
        assertEquals(listOf(LocalDate(2026, 12, 4), LocalDate(2026, 12, 18), LocalDate(2027, 1, 1)), d)
    }

    @Test fun nothingBeforeStartAndNothingWhenPaused() {
        val r = Recurring("r", 1000, Kind.EXPENSE, "c", "Rent", monthly, LocalDate(2027, 1, 1))
        assertTrue(Recurrence.dueEntries(r, LocalDate(2026, 12, 31)).isEmpty())
        assertTrue(Recurrence.dueEntries(r.copy(paused = true), LocalDate(2027, 5, 1)).isEmpty())
    }

    @Test fun dueEntriesCarryDeterministicIds() {
        val r = Recurring("rec-1", 145000, Kind.EXPENSE, "housing", "Rent", monthly, LocalDate(2026, 10, 1))
        val due = Recurrence.dueEntries(r, LocalDate(2026, 12, 5))
        assertEquals(3, due.size)
        assertEquals(Uuid5.forOccurrence("rec-1", "2026-11-01"), due[1].id)
        assertTrue(due.all { it.recurringId == "rec-1" && it.amountCents == 145000L })
        // Generating again gives the same ids, so re-running never duplicates.
        assertEquals(due.map { it.id }, Recurrence.dueEntries(r, LocalDate(2026, 12, 5)).map { it.id })
    }

    @Test fun nextOccurrence() {
        val r = Recurring("r", 1000, Kind.EXPENSE, "c", "", monthly, LocalDate(2026, 1, 15))
        assertEquals(LocalDate(2026, 12, 15), Recurrence.nextOccurrence(r, LocalDate(2026, 12, 5)))
        assertNull(Recurrence.nextOccurrence(r.copy(endDate = LocalDate(2026, 11, 30)), LocalDate(2026, 12, 5)))
    }

    @Test fun nextOccurrenceOfARuleStartingFarInTheFuture() {
        val r = Recurring("r", 1000, Kind.EXPENSE, "c", "", monthly, LocalDate(2029, 3, 31))
        assertEquals(LocalDate(2029, 3, 31), Recurrence.nextOccurrence(r, LocalDate(2026, 12, 5)))
    }
}

class CsvTest {
    private val parent = Category("p", "Transport", null, Kind.EXPENSE, 0, "x")
    private val fuel = Category("f", "Fuel", "p", Kind.EXPENSE, 0, "x")

    @Test fun exportsRowsWithSubcategoryAndEscaping() {
        val entries = listOf(
            Entry("2", 4550, Kind.EXPENSE, "f", "Gas, \"premium\"", LocalDate(2026, 12, 3)),
            Entry("1", 1200, Kind.EXPENSE, "p", "=SUM(A1)", LocalDate(2026, 12, 1)),
        )
        val csv = Csv.export(entries, listOf(parent, fuel)) { it.name }
        val lines = csv.trimEnd().split("\r\n")
        assertEquals("date,kind,amount,category,subcategory,description,tags", lines[0])
        assertEquals("2026-12-01,expense,12.00,Transport,,'=SUM(A1),", lines[1])
        assertEquals("2026-12-03,expense,45.50,Transport,Fuel,\"Gas, \"\"premium\"\"\",", lines[2])
    }

    @Test fun plainAmounts() {
        assertEquals("0.05", Csv.plainAmount(5))
        assertEquals("1234.56", Csv.plainAmount(123456))
    }
}

class EntryFilterTest {
    private val groceries = Category("g", "Groceries", null, Kind.EXPENSE, 0, "x")
    private val transport = Category("t", "Transport", null, Kind.EXPENSE, 0, "x")
    private val fuel = Category("f", "Fuel", "t", Kind.EXPENSE, 0, "x")
    private val pay = Category("p", "Pay", null, Kind.INCOME, 0, "x")
    private val cats = listOf(groceries, transport, fuel, pay)
    private val entries = listOf(
        Entry("1", 4250, Kind.EXPENSE, "g", "Market", LocalDate(2026, 12, 1)),
        Entry("2", 3800, Kind.EXPENSE, "f", "Gas", LocalDate(2026, 11, 20)),
        Entry("3", 260000, Kind.INCOME, "p", "Salary", LocalDate(2026, 12, 1)),
    )

    private fun ids(f: EntryFilter) = f.apply(entries, cats) { it.name }.map { it.id }

    @Test fun searchMatchesDescriptionCategoryParentAndAmount() {
        assertEquals(listOf("1"), ids(EntryFilter(query = "mark")))
        assertEquals(listOf("2"), ids(EntryFilter(query = "transport")))
        assertEquals(listOf("2"), ids(EntryFilter(query = "38")))
        assertEquals(listOf("1"), ids(EntryFilter(query = "42.50")))
        assertEquals(emptyList(), ids(EntryFilter(query = "42.5.1")))
    }

    @Test fun anAmountIsFoundTheWayItIsWritten() {
        val nbsp = '\u00A0'
        val narrow = '\u202F'
        listOf("1250", "1,250", "$1,250", "$1,250.00", "1250,00", "1${nbsp}250,00$nbsp$", "1${narrow}250,00 $", "+$1,250.00", "-1250", "${Money.MINUS}$1,250.00", "1250.00-").forEach { assertTrue(Money.matcher(it)(125_000), it) }
        assertTrue(Money.matcher("1,250,300.50")(125_030_050))
        assertTrue(Money.matcher("12,50")(1250))
        listOf("12,50", "$", " ", "1,250.10", "+", "-", "12-50").forEach { assertFalse(Money.matcher(it)(125_000), it) }
    }

    @Test fun accentsMakeNoDifference() {
        val entries = listOf(Entry("1", 100, Kind.EXPENSE, "g", "Épicerie du Marché", LocalDate(2026, 12, 1)), Entry("2", 100, Kind.EXPENSE, "f", "Cafe", LocalDate(2026, 12, 1)))
        fun ids(query: String) = EntryFilter(query).apply(entries, listOf(groceries, transport, fuel.copy(name = "Déplacements"))) { it.name }.map { it.id }
        assertEquals(listOf("1"), ids("epicerie"))
        assertEquals(listOf("1"), ids("MARCHÉ"))
        assertEquals(listOf("2"), ids("café"))
        assertEquals(listOf("2"), ids("deplacements"))
    }

    @Test fun filtersCombine() {
        assertEquals(listOf("3"), ids(EntryFilter(kind = Kind.INCOME)))
        assertEquals(listOf("2"), ids(EntryFilter(categoryId = "t")))
        assertEquals(listOf("2"), ids(EntryFilter(categoryId = fuel.id)), "a sub-category on its own")
        assertEquals(listOf("1", "3"), ids(EntryFilter(from = LocalDate(2026, 12, 1))))
        assertEquals(listOf("1"), ids(EntryFilter(kind = Kind.EXPENSE, from = LocalDate(2026, 12, 1))))
    }
}
