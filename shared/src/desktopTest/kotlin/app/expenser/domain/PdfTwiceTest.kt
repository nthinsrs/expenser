package app.expenser.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** The same month as a PDF statement and as another kind of file. What is in them is made up. */
class PdfTwiceTest {
    private fun rows(bytes: ByteArray) = assertIs<ImportReady>(ImportFile.read(bytes)).file.rows()
    private fun csv(text: String) = rows(text.trimIndent().encodeToByteArray())
    private fun ofx(vararg lines: String) = rows(
        ("OFXHEADER:100\n\n<OFX><CREDITCARDMSGSRSV1><CCSTMTTRNRS><CCSTMTRS><CURDEF>CAD<CCACCTFROM><ACCTID>222</CCACCTFROM><BANKTRANLIST>" + lines.joinToString("") {
            val (date, amount, name) = it.split("|")
            "<STMTTRN><TRNTYPE>${if (amount.startsWith("-")) "DEBIT" else "CREDIT"}<DTPOSTED>$date<TRNAMT>$amount<FITID>$date$amount<NAME>$name</STMTTRN>"
        } + "</BANKTRANLIST></CCSTMTRS></CCSTMTTRNRS></CREDITCARDMSGSRSV1></OFX>").encodeToByteArray(),
    )

    private fun imported(rows: List<ImportRow>) = StatementPlan.lines(rows, emptyList(), emptySet()).map { StatementPlan.entry(it, it.name, Seed.idFor("other")) }

    /** What [rows] still add when [before] was imported, unless the user ticks more. */
    private fun added(before: List<ImportRow>, rows: List<ImportRow>): List<String> {
        val entries = imported(before)
        return StatementPlan.lines(rows, entries, entries.map { it.id }.toSet()).filter { it.doubt == null }.map { "${it.row.date} ${it.row.cents} ${it.name}" }
    }

    private fun check(one: List<ImportRow>, other: List<ImportRow>) {
        assertEquals(one.size, other.size)
        assertEquals(emptyList(), added(one, other), "the second after the first")
        assertEquals(emptyList(), added(other, one), "the first after the second")
        assertEquals(emptyList(), added(one, one), "the same file again")
    }

    private val account = TestPdf().table("40 90 >380 >470 >560", """
        |=Statement period December 1, 2025 to December 31, 2025
        |Date|Description|Withdrawals ($)|Deposits ($)|Balance ($)
        |Dec 1|Opening Balance|||1,000.00
        |Dec 3|Point of sale purchase MAPLE BOOKS|20.00||980.00
        |Dec 5|Bill payment SAMPLE HYDRO|80.00||900.00
        |Dec 15|Electronic funds transfer PAY NORTHWIND||500.00|1,400.00
        |Dec 20|Internet transfer 000000123456|100.00||1,300.00
        |Dec 31|Service charge|5.00||1,295.00
        |Dec 31|Closing Balance|||1,295.00
    """.trimMargin())

    private val card = TestPdf().table("40 95 150 >560", """
        |=Statement period Dec 1, 2025 - Dec 31, 2025
        |Previous balance|||100.00
        |New balance|||85.75
        |Minimum payment|||10.00
        |Trans Date|Post Date|Description|Amount
        |Dec 1|Dec 5|HOTEL SAMPLE OTTAWA ON|40.00
        |Dec 4|Dec 5|TRANSIT SAMPLE OTTAWA ON|3.75
        |Dec 4|Dec 5|TRANSIT SAMPLE OTTAWA ON|3.75
        |Dec 12|Dec 13|TRANSIT SAMPLE OTTAWA ON|3.75
        |Dec 14|Dec 15|PAYMENT THANK YOU|-100.00
        |Dec 18|Dec 23|MAPLE BOOKS OTTAWA ON|34.50
    """.trimMargin())

    @Test
    fun accountAsPdfAndAsCsv() = check(
        rows(account.bytes()),
        csv("""
            Date,Description,Withdrawals,Deposits,Balance
            2025-12-03,MAPLE BOOKS,20.00,,980.00
            2025-12-05,SAMPLE HYDRO BILL PMT,80.00,,900.00
            2025-12-15,PAY NORTHWIND LTD,,500.00,1400.00
            2025-12-20,TFR-TO 000000123456,100.00,,1300.00
            2025-12-31,MONTHLY ACCOUNT FEE,5.00,,1295.00
        """),
    )

    @Test
    fun cardAsPdfAndAsOfxWithTheDayItWasPosted() = check(
        rows(card.bytes()),
        ofx(
            "20251205|-40.00|HOTEL SAMPLE", "20251205|-3.75|TRANSIT SAMPLE", "20251205|-3.75|TRANSIT SAMPLE", "20251213|-3.75|TRANSIT SAMPLE",
            "20251215|100.00|PAYMENT THANK YOU", "20251223|-34.50|MAPLE BOOKS",
        ),
    )

    @Test
    fun theSameFareOnTwoCards() {
        fun fares(vararg days: Int) = csv("Date,Description,Amount\n2025-12-01,SHOP ${days.sum()},-${days.sum()}.10\n" + days.joinToString("\n") { "2025-12-${it.toString().padStart(2, '0')},TRANSIT SAMPLE,-3.75" })
        assertEquals(3, added(fares(4, 12), fares(8, 18)).size)
        assertEquals(3, added(fares(8, 18), fares(4, 12)).size)
    }

    /** The hotel was posted late. It does not mean that the days before this statement are in it again. */
    @Test
    fun aLateLineOfTheMonthBefore() {
        val before = csv("Date,Description,Amount\n2026-01-02,MAPLE GROCERY,-60.00\n2026-01-07,TRANSIT SAMPLE,-3.75\n2026-01-08,TRANSIT SAMPLE,-3.75\n2026-01-09,TRANSIT SAMPLE,-3.75")
        val after = csv(
            "Date,Description,Amount\n2026-01-07,HOTEL SAMPLE,-42.00\n2026-01-10,TRANSIT SAMPLE,-3.75\n2026-01-11,TRANSIT SAMPLE,-3.75\n2026-01-12,TRANSIT SAMPLE,-3.75\n" +
                "2026-01-20,CAFE SAMPLE,-30.00\n2026-01-25,MAPLE BOOKS,-31.00",
        )
        assertEquals(6, added(before, after).size)
    }

    @Test
    fun twoStatementsInARow() {
        fun month(from: String, to: String, old: String, new: String, vararg rows: String) = rows(TestPdf().table("40 95 150 >560", """
            |=Statement period $from - $to
            |Previous balance|||$old
            |New balance|||$new
            |Minimum payment|||10.00
            |Trans Date|Post Date|Description|Amount
            |${rows.joinToString("\n")}
        """.trimMargin()).bytes())
        val december = month("Dec 1, 2025", "Dec 31, 2025", "0.00", "7.50", "Dec 30|Dec 31|TRANSIT SAMPLE OTTAWA ON|3.75", "Dec 30|Dec 31|TRANSIT SAMPLE OTTAWA ON|3.75")
        val january = month("Jan 1, 2026", "Jan 31, 2026", "7.50", "15.00", "Dec 30|Jan 1|TRANSIT SAMPLE OTTAWA ON|3.75", "Jan 2|Jan 3|TRANSIT SAMPLE OTTAWA ON|3.75")
        assertEquals(2, imported(december).size)
        assertEquals(2, added(december, january).size, "the same fare on the same day, posted in the next month")
        assertEquals(emptyList(), added(december + january, january))
        assertEquals(emptyList(), added(december + january, december))
    }

    @Test
    fun namesOfTheVersionBeforeAreStillFound() {
        // As version 0.8.0 wrote them.
        listOf("card purchase MAPLE BOOKS" to "MAPLE BOOKS OTTAWA ON", "SAQ F" to "SAQ 23066 MONTREAL QC").forEach { (old, now) ->
            assertEquals(true, Merchant.areAlike(Merchant.key(old), Merchant.key(now)), old)
        }
    }

    @Test
    fun aSlashIsPartOfTheName() {
        assertEquals("Hydro-Quebec", Merchant.name("Prélèvement / HYDRO-QUEBEC"))
        assertEquals(false, Merchant.key("Costco / gas") == Merchant.key("Costco"))
    }
}
