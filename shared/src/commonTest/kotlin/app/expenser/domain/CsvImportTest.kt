package app.expenser.domain

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CsvImportTest {
    private fun read(text: String) = assertNotNull(CsvFile.read(text))
    private fun row(date: String, cents: Long, kind: Kind, category: String, description: String = "", sub: String = "") =
        ImportRow(LocalDate.parse(date), cents, kind, category, sub, description)

    @Test fun signedAmountsWithAnAccountAndCurrencies() {
        val file = read(
            "date,account,category,amount,currency,converted amount,currency,description\r\n" +
                "13/11/2026,Cash,Food,-12.5,USD,-17.25,CAD,\"bread, \"\"rye\"\"\"\r\n01/12/2026,Cash,Salary,\"2,000\",CAD,\"2,000\",CAD,\r\n",
        )
        assertFalse(file.isDateUnclear)
        assertEquals(
            listOf(row("2026-11-13", 1725, Kind.EXPENSE, "Food", "bread, \"rye\""), row("2026-12-01", 200_000, Kind.INCOME, "Salary")),
            file.rows(),
        )
    }

    @Test fun frenchWithSemicolonsAndCommas() {
        val file = read("\uFEFFDate;Catégorie;Montant;Note\n2026-12-03;Épicerie;-1 234,56;Marché\n2026-12-04;Café;-3,5 $;\n")
        assertEquals(listOf(row("2026-12-03", 123_456, Kind.EXPENSE, "Épicerie", "Marché"), row("2026-12-04", 350, Kind.EXPENSE, "Café")), file.rows())
    }

    @Test fun theOrderOfDayAndMonth() {
        val unclear = read("date,amount\n03/04/2026,-1\n05/06/26,-2\n")
        assertTrue(unclear.isDateUnclear)
        assertEquals(listOf("2026-04-03", "2026-06-05"), unclear.rows(dayFirst = true).map { it.date.toString() })
        assertEquals(listOf("2026-03-04", "2026-05-06"), unclear.rows(dayFirst = false).map { it.date.toString() })
        val american = read("date,amount\n03/04/2026,-1\n12/25/2026,-2\n")
        assertFalse(american.isDateUnclear)
        assertEquals(listOf("2026-03-04", "2026-12-25"), american.rows().map { it.date.toString() })
        // Two days apart is likelier than two months.
        val near = read("date,amount\n12/03/2026,-1\n12/05/2026,-2\n")
        assertTrue(near.isDateUnclear)
        assertEquals(listOf("2026-12-03", "2026-12-05"), near.rows().map { it.date.toString() })
        assertEquals("2026-12-25", read("date,amount\n20261225,-2\n").rows().single().date.toString())
        assertEquals("2026-12-25", read("date,amount\n2026-12-25T10:11:12Z,-2\n").rows().single().date.toString())
    }

    @Test fun bankFilesWithTitlesAndTwoColumns() {
        val file = read("My account\n\nTransaction Date,Description,Debit,Credit\n12/20/2026,COFFEE,4.25,\n12/21/2026,PAY,,\"1,500.00\"\n,,,\nnot a date,x,1,\n")
        assertEquals(listOf(row("2026-12-20", 425, Kind.EXPENSE, "", "COFFEE"), row("2026-12-21", 150_000, Kind.INCOME, "", "PAY")), file.rows())
        assertEquals(3, file.lineCount)
        assertEquals(Kind.INCOME, read("date,debit,credit\n2026-12-21,,5.00\n").rows().single().kind)
    }

    @Test fun aListOfPositiveAmountsIsSpending() {
        assertEquals(Kind.EXPENSE, read("date,amount\n2026-12-01,5.00\n").rows().single().kind)
        assertEquals(500, read("date,amount\n2026-12-01,(5.00)\n").rows().single().cents)
    }

    @Test fun amountsWithoutCentsAndWithManyDecimals() {
        fun cents(vararg amounts: String) = read("date;amount\n" + amounts.joinToString("") { "2026-12-01;$it\n" }).rows().map { it.cents }
        assertEquals(listOf(123_400L, 5_00L), cents("1,234", "5"))
        assertEquals(listOf(123_456_789L, 50L), cents("1.234.567,89", "0,5"))
        assertEquals(listOf(1_235L, 1_00L), cents("12.345", "1.00"))
    }

    @Test fun otherEncodings() {
        val text = "date,amount,category\n2026-12-01,-5,Café\n"
        val windows = ByteArray(text.length) { text[it].code.toByte() }
        assertEquals("Café", CsvFile.read(decodeText(windows))?.rows()?.single()?.category)
        val utf16 = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + text.flatMap { listOf(it.code.toByte(), (it.code shr 8).toByte()) }.toByteArray()
        assertEquals("Café", CsvFile.read(decodeText(utf16))?.rows()?.single()?.category)
    }

    @Test fun otherFilesAreRefused() {
        listOf("", "hello", "a,b,c\n1,2,3\n", "date,category\n2026-01-01,x\n", "date,amount\n", "date,amount\nx,y\n").forEach {
            assertEquals(ImportProblem.UNREADABLE, ImportFile.read(it.encodeToByteArray()), it)
        }
        assertEquals(ImportProblem.UNREADABLE, ImportFile.read(ByteArray(300) { it.toByte() }))
        assertEquals(ImportProblem.PDF, ImportFile.read("%PDF-1.7".encodeToByteArray()))
        assertEquals(ImportProblem.SPREADSHEET, ImportFile.read(byteArrayOf(0x50, 0x4B, 3, 4, 0)))
        // A backup, with and without a password.
        assertEquals(ImportProblem.BACKUP, ImportFile.read("EXPNSR".encodeToByteArray() + byteArrayOf(0, 1, 9)))
        assertEquals(ImportProblem.BACKUP, ImportFile.read(byteArrayOf(0x50, 0x4B, 3, 4) + ByteArray(26) + "ledger.json{}".encodeToByteArray()))
    }

    @Test fun aVeryLongCellIsNotAnAmount() {
        val file = "2026-12-01,Shop,1${" ".repeat(40_000)}x\n".encodeToByteArray()
        val time = kotlin.time.measureTime { assertEquals(ImportProblem.UNREADABLE, ImportFile.read(file)) }
        assertTrue(time.inWholeMilliseconds < 1000, "$time")
    }

    @Test fun ourOwnExportComesBack() {
        val fuel = Seed.categories.first { it.id == Seed.idFor("fuel") }
        val day = LocalDate(2026, 12, 1)
        val entries = listOf(Entry("1", 5_000, Kind.EXPENSE, fuel.id, "=1+1", day), Entry("2", 9_900, Kind.INCOME, Seed.idFor("pay"), "", day))
        val nameOf = { c: Category -> c.name.drop(1) }
        val rows = read("\uFEFF" + Csv.export(entries, Seed.categories, nameOf = nameOf)).rows()
        assertEquals(listOf(row("2026-12-01", 5_000, Kind.EXPENSE, "transport", "=1+1", "fuel"), row("2026-12-01", 9_900, Kind.INCOME, "pay")), rows)
        assertEquals(fuel, ImportPlan.match(rows[0].group, Seed.categories, nameOf))
    }

    @Test fun whatIsHereAlreadyIsNotAddedTwice() {
        val nameOf = { c: Category -> c.name.drop(1) }
        val day = LocalDate(2026, 12, 1)
        fun entry(id: String, cents: Long, text: String) = Entry(id, cents, Kind.EXPENSE, Seed.idFor("coffee"), text, day)
        val entries = listOf(entry("1", 350, "Café"), entry("2", 350, "Muffin"), entry("3", 900, ""))
        val rows = read(Csv.export(entries, Seed.categories, nameOf = nameOf)).rows()
        fun build(leaveOut: Set<Int>) = ImportPlan.build(rows, emptyMap(), Seed.categories, listOf(1), nameOf, leaveOut)
        val added = build(emptySet()).entries

        assertEquals(setOf(0, 1, 2), ImportPlan.alreadyHere(rows, entries, setOf("1", "2", "3")).likely.keys, "our own export")
        // One coffee was typed by hand: the file has a second purchase for the same amount.
        val one = ImportPlan.alreadyHere(rows, listOf(entry("9", 350, "muffin")), setOf("9"))
        assertEquals(listOf("Muffin"), one.likely.keys.map { rows[it].description })
        assertEquals(added.filter { it.description != "Muffin" }, build(one.likely.keys).entries, "the others keep their ids")
        // The same file once more. A deleted entry does not come back either.
        val again = ImportPlan.alreadyHere(rows, added.drop(1), added.mapTo(HashSet()) { it.id })
        assertEquals(setOf(0, 1, 2) to emptySet(), again.imported to again.likely.keys)
        // A split purchase is one row in another app.
        val parts = listOf(entry("7", 600, "Shop"), entry("8", 300, "Shop")).map { it.copy(splitId = "7") }
        assertEquals(mapOf("" to "7"), ImportPlan.alreadyHere(rows, parts, setOf("7", "8")).likely.entries.associate { rows[it.key].description to it.value.id })
    }

    @Test fun categoriesAreRecognisedOrMade() {
        val nameOf = { c: Category -> c.name.removePrefix("@") }
        fun match(name: String, kind: Kind = Kind.EXPENSE, sub: String = "") = ImportPlan.match(ImportGroup(kind, name, sub), Seed.categories, nameOf)?.id
        assertEquals(Seed.idFor("groceries"), match("Food"))
        assertEquals(Seed.idFor("restaurants"), match(" RESTAURANTS "))
        assertEquals(Seed.idFor("health"), match("Santé"))
        assertEquals(Seed.idFor("other_income"), match("", Kind.INCOME))
        assertNull(match("Pets"))
        assertNull(match("Salary"), "an expense is never pay")

        val rows = read("date,amount,category,subcategory\n2026-12-01,-5,Pets,Vet\n2026-12-01,-5,Pets,Vet\n2026-12-02,-7,Car,Tires\n2026-12-02,-8,Food,\n").rows()
        val targets = mapOf(rows[3].group to Seed.idFor("groceries"))
        val plan = ImportPlan.build(rows, targets, Seed.categories, listOf(1, 2, 3), nameOf)
        assertEquals(listOf("Pets", "Vet", "Tires"), plan.newCategories.map { it.name })
        assertEquals(listOf(null, plan.newCategories[0].id, Seed.idFor("transport")), plan.newCategories.map { it.parentId })
        assertEquals(4, plan.entries.map { it.id }.toSet().size, "the same purchase twice is two entries")
        assertEquals(plan.entries.map { it.id }, ImportPlan.build(rows, emptyMap(), Seed.categories, listOf(1), nameOf).entries.map { it.id })
    }
}
