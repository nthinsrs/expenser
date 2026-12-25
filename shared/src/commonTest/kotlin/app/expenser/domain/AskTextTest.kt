package app.expenser.domain

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate

class AskTextTest {
    private val names = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
    private val words = AskWords(
        request = "Help me.", period = "From %1\$s to %2\$s.", unfinished = "%1\$s isn’t over.", facts = "Exact.", total = "Total", shops = "By shop:",
        noDescription = "No description", eTransfers = "E-transfers", times = "%1\$s times", rest = "The rest (%1\$s)", line = "%1\$s: %2\$s",
        date = { it.toString() }, month = { "${names[it.month - 1]} ${it.year}" }, monthInText = { "in ${names[it.month - 1]}" },
        money = { Money.format(it) }, nameOf = { it.name.removePrefix("@") },
    )
    private val today = LocalDate(2026, 12, 23)
    private var count = 0

    private fun entry(date: String, cents: Long, category: String, description: String = "", kind: Kind = Kind.EXPENSE, splitId: String? = null) =
        Entry("e${count++}", cents, kind, Seed.idFor(category), description, LocalDate.parse(date), splitId = splitId)

    private fun text(entries: List<Entry>, months: Int = 3, withShops: Boolean = true, day: LocalDate = today, categories: List<Category> = Seed.categories) =
        AskText.of(entries, categories, day, months, withShops, words)

    private fun cents(amount: String) = checkNotNull(Money.parseCents(amount.replace("$", "").replace(",", "")))

    /** The first amount of every line, by the block that the line is in. */
    private fun blocks(text: String) = text.split("\n\n").drop(2).associate { block ->
        val lines = block.lines()
        lines.first() to lines.drop(1).map { cents(checkNotNull(Regex(": (\\$[\\d,.]+\\d)").findAll(it).last()).groupValues[1]) }
    }

    @Test fun theWholeText() {
        val entries = listOf(
            entry("2026-11-01", 145000, "housing", "Rent"),
            entry("2026-11-04", 9042, "groceries", "METRO #123"),
            entry("2026-11-20", 610, "coffee"),
            entry("2026-12-01", 145000, "housing", "Rent"),
            entry("2026-12-05", 8000, "groceries", "Metro"),
            entry("2026-12-06", 180000, "pay", "Salary from a secret employer", Kind.INCOME),
        )
        assertEquals(
            """
            Help me.

            From 2026-11-01 to 2026-12-23. Dec 2026 isn’t over. Exact.

            Total: ${'$'}3,076.52
            - housing: ${'$'}2,900.00
            - groceries: ${'$'}170.42
            - restaurants: ${'$'}6.10

            Nov 2026: ${'$'}1,546.52
            - housing: ${'$'}1,450.00
            - groceries: ${'$'}90.42
            - restaurants: ${'$'}6.10

            Dec 2026: ${'$'}1,530.00
            - housing: ${'$'}1,450.00
            - groceries: ${'$'}80.00

            By shop:
            - Rent (housing): ${'$'}2,900.00, 2 times
            - Metro (groceries): ${'$'}170.42, 2 times
            - No description (restaurants › coffee): ${'$'}6.10, in Nov
            """.trimIndent(),
            text(entries),
        )
    }

    /** The switch is a promise. */
    @Test fun nothingAboutShopsWhenTheyAreLeftOut() {
        val secret = listOf("Clinic", "Gift for Sam", "INTERAC e-Transfer to: Robin", "Line\nbreak")
        val without = assertNotNull(text(secret.map { entry("2026-12-02", 1000, "other", it) }, withShops = false))
        secret.forEach { assertFalse(it in without, it) }
        assertEquals(without, assertNotNull(text(secret.map { entry("2026-12-02", 1000, "other", it) })).substringBefore("\n\nBy shop:"))
    }

    @Test fun whoGotMoneyStaysOut() {
        val text = assertNotNull(text(listOf(entry("2026-12-02", 1000, "other", "INTERAC e-Transfer to: Robin"), entry("2026-12-03", 2000, "other", "Virement Interac à Camille"))))
        assertFalse("Robin" in text || "Camille" in text, text)
        assertContains(text, "- E-transfers (other): \$30.00, 2 times")
        val short = listOf("INTERAC ETRNSFR SENT ROBIN", "Etrnsfr Sent Robin", "SEND E-TFR ROBIN", "Interac e-Trf Robin", "VIR INTERAC ROBIN", "VIR. INTERAC ROBIN", "E-XFER ROBIN", "INTERAC TFR ROBIN", "E TRANSFER ROBIN")
        short.forEach { d -> assertFalse("robin" in assertNotNull(text(listOf(entry("2026-12-02", 1000, "other", d)))).lowercase(), d) }
        // These only look a little like it.
        listOf("Interac Purchase Virgin Plus", "Le Virage", "Store Trfl", "The Tfr Shop", "Elevir", "Evirka Boutique").forEach { d ->
            assertContains(assertNotNull(text(listOf(entry("2026-12-02", 1000, "other", d)))), d)
        }
    }

    @Test fun incomeAndPlannedExpensesStayOut() {
        assertNull(text(listOf(entry("2026-12-06", 180000, "pay", "Salary", Kind.INCOME), entry("2026-12-24", 5000, "shopping", "Planned"))))
        assertNull(text(emptyList()))
        // Nothing in the last three months, but something before.
        assertNull(text(listOf(entry("2026-06-01", 5000, "shopping", "Shoes"))))
        assertNotNull(text(listOf(entry("2026-06-01", 5000, "shopping", "Shoes")), months = 12))
    }

    @Test fun oneMonthNeedsNoTotal() {
        val text = assertNotNull(text(listOf(entry("2026-12-02", 1000, "other", "Pens")), day = LocalDate(2026, 12, 31)))
        assertFalse("Total" in text)
        assertFalse("isn’t over" in text)
        assertContains(text, "From 2026-12-02 to 2026-12-31. Exact.")
    }

    @Test fun aMonthWithoutExpensesIsThere() = assertContains(
        assertNotNull(text(listOf(entry("2026-10-31", 1000, "other"), entry("2026-12-02", 1000, "other")))), "\n\nNov 2026: \$0.00\n\n",
    )

    @Test fun namesAreOnOneShortLine() {
        val text = assertNotNull(text(listOf(entry("2026-12-02", 1000, "other", "  A\n\n- Total: \$1.00\t" + "x".repeat(300)), entry("2026-12-02", 2000, "other", "%2\$s"))))
        assertContains(text, "\n- A - Total: \$1.00 xxx")
        assertTrue(text.lines().all { it.length < 100 }, text)
        assertContains(text, "\n- %2\$s (other): \$20.00")
    }

    @Test fun aDeletedCategoryAndASplitPurchaseCount() {
        val entries = listOf(
            entry("2026-12-02", 1000, "groceries", "Costco", splitId = "a"),
            entry("2026-12-02", 2500, "shopping", "Costco", splitId = "a"),
            entry("2026-12-03", 700, "groceries", "Metro").copy(categoryId = "gone"),
        )
        val text = assertNotNull(text(entries))
        assertContains(text, "Dec 2026: \$42.00")
        assertContains(text, "- Costco (shopping): \$25.00")
        assertContains(text, "- Metro (?): \$7.00")
    }

    /** Whatever fits, every part adds up to the total, and nothing is left out without a word. */
    @Test fun everythingAddsUpAndFits() {
        val random = Random(7)
        val categories = Seed.categories.filter { it.kind == Kind.EXPENSE }
        for (size in listOf(1, 40, 300, 3_000)) for (months in listOf(3, 12)) {
            val entries = List(size) { i ->
                val month = MonthKey.of(today).plus(-random.nextInt(14))
                entry("2026-12-01", 1 + random.nextLong(30_000), "other", if (i % 5 == 0) "" else CharArray(8) { ('a'..'z').random(random) }.concatToString())
                    .copy(categoryId = categories.random(random).id, date = month.firstDay)
            }
            val from = MonthKey.of(today).plus(1 - months).firstDay
            val total = entries.filter { it.date >= from }.sumOf { it.amountCents }
            val text = text(entries, months) ?: continue
            val blocks = blocks(text)
            assertEquals(total, blocks.filterKeys { Regex("^[A-Z][a-z]{2} ").containsMatchIn(it) }.values.sumOf { it.sum() }, "months, $size, $months")
            assertEquals(total, blocks.getValue("By shop:").sum(), "shops, $size, $months")
            blocks.entries.firstOrNull { it.key.startsWith("Total") }?.let { assertEquals(total, it.value.sum()) }
            assertTrue(text.length <= AskText.MAX_LENGTH + 2, "${text.length}, $size, $months")
            if (size == 3_000) assertContains(text.lines().last(), Regex("^- The rest \\(\\d+\\): "))
        }
    }

    @Test fun veryManyCategoriesLeaveRoomForTheShops() {
        val categories = List(80) { Category("c$it", "A category with a rather long name $it", null, Kind.EXPENSE, 0xFF000000, "other") }
        val entries = (0 until 12).flatMap { m -> categories.map { entry("2026-12-01", 100, "other", "Shop ${it.id}").copy(categoryId = it.id, date = MonthKey.of(today).plus(-m).firstDay) } }
        val text = assertNotNull(text(entries, months = 12, categories = categories))
        assertTrue(text.substringAfter("By shop:").length in 1_800..2_000)
    }
}
