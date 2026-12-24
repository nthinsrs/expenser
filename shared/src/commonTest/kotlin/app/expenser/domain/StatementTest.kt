package app.expenser.domain

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The layouts are those of Canadian banks and cards; what is in them is made up. */
class StatementTest {
    private fun file(text: String): ImportFile = assertIs<ImportReady>(ImportFile.read(text.encodeToByteArray())).file
    private fun brief(file: ImportFile) = file.rows().map { r -> "${r.date} ${if (r.kind == Kind.EXPENSE) "-" else "+"}${r.cents} ${Merchant.name(r.description)}${r.doubt?.let { " $it" }.orEmpty()}" }

    private fun ofx(body: String) = "OFXHEADER:100\r\nDATA:OFXSGML\r\nVERSION:102\r\nCHARSET:1252\r\n\r\n<OFX><SIGNONMSGSRSV1><SONRS><DTSERVER>20261220120000\r\n</SONRS></SIGNONMSGSRSV1>$body</OFX>"
    private fun trn(type: String, date: String, amount: String, id: String, name: String, memo: String = "") =
        "<STMTTRN>\r\n<TRNTYPE>$type\r\n<DTPOSTED>$date\r\n<TRNAMT>$amount\r\n<FITID>$id\r\n<NAME>$name\r\n${if (memo.isEmpty()) "" else "<MEMO>$memo\r\n"}</STMTTRN>\r\n"

    @Test fun olderOfxWithSeveralAccounts() {
        val f = file(
            ofx(
                "<BANKMSGSRSV1><STMTTRNRS><STMTRS><CURDEF>CAD<BANKACCTFROM><BANKID>1<ACCTID>111<ACCTTYPE>CHECKING</BANKACCTFROM><BANKTRANLIST><DTSTART>20261201<DTEND>20261220" +
                    trn("DEBIT", "20261203120000.000[-5:EST]", "-45.67", "A1", "POS PURCHASE", "METRO #123 MONTREAL QC") +
                    trn("CREDIT", "20261215", "+1500.00", "A2", "PAYROLL ACME &amp; CO") +
                    trn("XFER", "20261216", "-200", "A3", "TFR-TO C/C") + trn("HOLD", "20261217", "-9.00", "A4", "PENDING") +
                    "</BANKTRANLIST><LEDGERBAL><BALAMT>10.00<DTASOF>20261220</LEDGERBAL></STMTRS></STMTTRNRS></BANKMSGSRSV1>" +
                    "<CREDITCARDMSGSRSV1><CCSTMTTRNRS><CCSTMTRS><CURDEF>CAD<CCACCTFROM><ACCTID>222</CCACCTFROM><BANKTRANLIST>" +
                    trn("DEBIT", "20261204", "-5,25", "B1", "TIM HORTONS #0456") + trn("CREDIT", "20261205", "200.00", "B2", "PAYMENT - THANK YOU") +
                    trn("CREDIT", "20261206", "30.00", "B3", "SIMONS QUEBEC QC") + "</BANKTRANLIST></CCSTMTRS></CCSTMTTRNRS></CREDITCARDMSGSRSV1>",
            ),
        )
        assertTrue(f.isStatement)
        assertEquals(7, f.lineCount)
        assertNull(f.otherCurrency)
        assertEquals(
            listOf(
                "2026-12-03 -4567 Metro", "2026-12-15 +150000 Payroll Acme & Co", "2026-12-16 -20000 Tfr-To C/C TRANSFER",
                "2026-12-04 -525 Tim Hortons", "2026-12-05 +20000 Payment - Thank You TRANSFER", "2026-12-06 +3000 Simons REFUND",
            ),
            brief(f),
        )
        assertEquals("111|A1", f.rows()[0].bankId)
    }

    @Test fun newerOfxIsXml() {
        val f = file(
            """<?xml version="1.0" encoding="UTF-8"?><?OFX OFXHEADER="200" VERSION="211"?><OFX><BANKMSGSRSV1><STMTTRNRS><STMTRS><CURDEF>USD</CURDEF>
            <BANKACCTFROM><ACCTID>9</ACCTID></BANKACCTFROM><BANKTRANLIST><STMTTRN><TRNTYPE>DEBIT</TRNTYPE><DTPOSTED>20261203</DTPOSTED><TRNAMT>-1.005</TRNAMT><FITID>1</FITID>
            <BANKACCTTO><ACCTID>77</ACCTID></BANKACCTTO><NAME>Café &#233;toile</NAME></STMTTRN></BANKTRANLIST></STMTRS></STMTTRNRS></BANKMSGSRSV1></OFX>""",
        )
        assertEquals("USD", f.otherCurrency)
        assertEquals(listOf("2026-12-03 -101 Café étoile"), brief(f))
        assertEquals("9|1", f.rows().single().bankId)
        assertEquals(ImportProblem.UNREADABLE, ImportFile.read(ofx("<BANKTRANLIST></BANKTRANLIST>").encodeToByteArray()))
        assertEquals(ImportProblem.UNREADABLE, ImportFile.read("<OFX><STMTTRN><TRNAMT".encodeToByteArray()))
    }

    @Test fun idsThatRepeatAreNotUsed() {
        val f = file(ofx("<STMTRS><BANKTRANLIST>" + trn("DEBIT", "20261203", "-1.00", "0", "A") + trn("DEBIT", "20261204", "-2.00", "0", "B") + "</BANKTRANLIST></STMTRS>"))
        assertEquals(listOf(null, null), f.rows().map { it.bankId })
        assertEquals(2, ImportPlan.idsOf(f.rows()).toSet().size)
    }

    @Test fun banksWithoutColumnNames() {
        // Date, text, out, in, balance.
        assertEquals(
            listOf("2026-12-03 -4567 Metro", "2026-12-04 +150000 Payroll"),
            brief(file("12/03/2026,METRO #123,45.67,,1000.00\n12/04/2026,PAYROLL,,1500.00,2500.00\n")),
        )
        // Date, text, out, in, card.
        assertEquals(
            listOf("2026-12-03 -4567 Metro", "2026-12-14 +10000 Payment Thank You TRANSFER"),
            brief(file("2026-12-03,\"METRO #123 MONTREAL, QC\",45.67,,4500********1234\n2026-12-14,PAYMENT THANK YOU,,100.00,4500********1234\n")),
        )
        // A line of fourteen fields, with the balance at the end.
        assertEquals(
            listOf("2026-12-03 -4567 Metro", "2026-12-04 +2000 Virement Interac De Jean"),
            brief(
                file(
                    "Caisse ABC,012345,EOP,2026/12/03,00001,Achat / METRO #123,,45.67,,,,,,1000.00\n" +
                        "Caisse ABC,012345,EOP,2026/12/04,00002,VIREMENT INTERAC DE JEAN,,,20.00,,,,,1020.00\n",
                ),
            ),
        )
    }

    @Test fun banksWithColumnNames() {
        assertEquals(
            listOf("2026-12-03 -4567 Metro", "2026-12-15 +150000 Payroll"),
            brief(
                file(
                    "\"Account Type\",\"Account Number\",\"Transaction Date\",\"Cheque Number\",\"Description 1\",\"Description 2\",\"CAD$\",\"USD$\"\n" +
                        "Chequing,01-1,12/3/2026,,\"Contactless Interac purchase - 1234\",\"METRO #1\",-45.67,,\nChequing,01-1,12/15/2026,,PAYROLL,,1500.00,,\n",
                ),
            ),
        )
        assertEquals(
            listOf("2026-12-03 -4567 Metro", "2026-12-04 +500 Interest"),
            brief(file("Date, Transaction Details, Funds Out, Funds In\n12/03/2026, METRO #1, 45.67, \n12/14/2026, x, , \n12/04/2026, INTEREST, , 5.00\n")),
        )
        assertEquals(
            listOf("2026-12-03 -4567 Metro"),
            brief(file("Following data is valid as of 20261220\n\nFirst Bank Card,Transaction Type,Date Posted, Transaction Amount,Description\n\n'500',DEBIT,20261203,-45.67,[PR]METRO #1\n")),
        )
        // The memo of this one says nothing about the shop.
        assertEquals(
            listOf("2026-12-13 -4567 Metro"),
            brief(file("Transaction date,Transaction,Name,Memo,Amount\n12/13/2026,DEBIT,METRO #1,Rewards earned: 0.23 ~ Category: Grocery,-45.67\n")),
        )
    }

    @Test fun cardsThatWritePurchasesWithoutAMinus() {
        val header = "Transaction Date,Status,Merchant Name,Amount\n"
        assertEquals(
            listOf("2026-12-03 -4567 Metro", "2026-12-04 -1000 Subway", "2026-12-05 +10000 Payment Thank You TRANSFER", "2026-12-06 +2000 Simons REFUND"),
            brief(file(header + "2026-12-03,Completed,METRO,\$45.67\n2026-12-04,,SUBWAY,10.00\n2026-12-05,Completed,PAYMENT THANK YOU,-100.00\n2026-12-06,,SIMONS,-20.00\n2026-12-07,Declined,X,5.00\n2026-12-08,Pending,X,5.00\n")),
        )
        // Without a payment to go by, there are more purchases than refunds.
        assertEquals(listOf(Kind.EXPENSE, Kind.EXPENSE, Kind.INCOME), file("date,name,amount\n2026-12-01,A,1.00\n2026-12-02,B,2.00\n2026-12-03,C,-3.00\n").rows().map { it.kind })
        assertEquals(listOf(Kind.INCOME, Kind.INCOME, Kind.EXPENSE), file("date,name,amount\n2026-12-01,A,1.00\n2026-12-02,B,2.00\n2026-12-03,C,-3.00\n").rows(swap = true).map { it.kind })
        // With a balance it is an account: more deposits than withdrawals change nothing.
        assertEquals(listOf(Kind.INCOME, Kind.INCOME, Kind.EXPENSE), file("date,name,amount,balance\n2026-12-01,A,1.00,1\n2026-12-02,B,2.00,3\n2026-12-03,C,-3.00,0\n").rows().map { it.kind })
    }

    @Test fun datesWithTheNameOfTheMonth() {
        val rows = file("Date,Date Processed,Description,Amount\n15 Feb 2026,16 Feb 2026,METRO,1.00\n15-Jun-25,,METRO,1.00\n3 août 2026,,METRO,1.00\n\"Dec 5, 2026\",,METRO,1.00\n1 juill. 2026,,METRO,1.00\n").rows()
        assertEquals(listOf("2026-02-15", "2025-06-15", "2026-08-03", "2026-12-05", "2026-07-01"), rows.map { it.date.toString() })
    }

    @Test fun namesOfShops() {
        mapOf(
            "TIM HORTONS #1234 MONTREAL QC" to "Tim Hortons",
            "SQ *CAFE OLIMPICO" to "Cafe Olimpico",
            "TST* PIZZERIA NO 900" to "Pizzeria No",
            "Amazon.ca*RT4GH22O3" to "Amazon",
            "UBER* EATS" to "Uber Eats",
            "NETFLIX.COM" to "Netflix",
            "Point of Sale - Interac RETAIL PURCHASE 123456789 IGA EXTRA #8123" to "IGA Extra",
            "MCDONALD'S #29145   TORONTO   ON" to "McDonald's",
            "7-ELEVEN 32145 CALGARY AB" to "7-Eleven",
            "HYDRO-QUEBEC" to "Hydro-Quebec",
            "HYDRO-QUEBEC BILL PAYMENT" to "Hydro-Quebec",
            "PAIEMENT FACTURE BELL MOBILITE" to "Bell Mobilite",
            "INTERAC E-TRANSFER   JANE DOE" to "Interac E-Transfer Jane Doe",
            "Lunch with Sam" to "Lunch with Sam",
            "COSTCO WHOLESALE W512" to "Costco Wholesale",
            "PAYPAL *SPOTIFY" to "Spotify",
            "APPLE.COM/BILL" to "Apple",
            "AIR CANADA 0142187654321 WINNIPEG MB" to "Air Canada",
            "PETRO-CANADA 91234 LAVAL QC" to "Petro-Canada",
            "BEST BUY CANADA" to "Best Buy",
            "12345" to "12345",
        ).forEach { (text, name) ->
            assertEquals(name, Merchant.name(text), text)
            assertEquals(Merchant.key(text), Merchant.key(Merchant.name(text)), "the entry is found again: $text")
        }
        assertTrue(Merchant.areAlike(Merchant.key("Costco"), Merchant.key("COSTCO WHOLESALE W512")))
        assertFalse(Merchant.areAlike("metro", "metropolis"))
        assertFalse(Merchant.areAlike("a", "a w"))
    }

    @Test fun transfersAreNotSpending() {
        listOf("PAYMENT - THANK YOU", "PAIEMENT MERCI", "Internet Banking INTERNET TRANSFER 0000", "VIREMENT ENTRE COMPTES", "VISA PAYMENT", "PAIEMENT CARTE DE CREDIT", "TFR-TO C/C",
            "Online Transfer to Deposit Account-5432", "Internet Banking INTERNET BILL PAY 000000123456 CIBC VISA", "MB-CREDIT CARD/LOC PAY.")
            .forEach { assertTrue(Merchant.isTransfer(it), it) }
        listOf("INTERAC E-TRANSFER JANE", "Virement Interac à Jean", "Electronic Funds Transfer PAY ACME", "VISA DEBIT PURCHASE AMAZON", "PAYROLL", "VIREMENT PAIE", "HYDRO BILL PAYMENT",
            "PAIEMENT RECURRENT BELL", "PAIEMENT MERCIER ASSURANCES", "INTERAC ETRANSFER JANE", "E TRANSFER JANE", "APPLE PAY METRO")
            .forEach { assertFalse(Merchant.isTransfer(it), it) }
    }

    @Test fun usualCategories() {
        fun category(text: String, kind: Kind = Kind.EXPENSE) = Merchant.usualCategory(Merchant.key(text), kind)
        assertEquals("groceries", category("METRO #123 MONTREAL QC"))
        assertEquals("transport", category("UBER *TRIP"))
        assertEquals("restaurants", category("UBER* EATS"))
        assertEquals("fuel", category("CANADIAN TIRE GAS BAR"))
        assertEquals("shopping", category("CANADIAN TIRE #12"))
        assertEquals("health", category("PHARMAPRIX 0012"))
        assertEquals("pay", category("PAYROLL ACME", Kind.INCOME))
        assertNull(category("ACME WIDGETS"))
        val seeds = Seed.categories.map { it.id }.toSet()
        listOf("groceries", "restaurants", "coffee", "fuel", "transit", "transport", "parking", "housing", "utilities", "health", "entertainment", "subscriptions", "shopping", "pay", "other_income")
            .forEach { assertTrue(Seed.idFor(it) in seeds, it) }
    }

    private fun day(n: Int) = LocalDate(2026, 12, n)
    private fun typed(n: Int, cents: Long, day: Int, text: String = "", category: String = "groceries", split: String? = null) =
        Entry("0000000$n-0000-4000-8000-000000000000", cents, Kind.EXPENSE, Seed.idFor(category), text, day(day), splitId = split)
    private fun bank(day: Int, cents: Long, text: String) = ImportRow(day(day), cents, Kind.EXPENSE, "", "", text)

    @Test fun whatIsAlreadyThereIsRecognised() {
        val first = typed(4, 3_000, 10)
        val entries = listOf(
            typed(1, 4_567, 2, "Metro"), typed(2, 500, 5, "Coffee"), typed(3, 500, 6, "Tim Hortons", "coffee"),
            first.copy(splitId = first.id), typed(5, 2_000, 10, split = first.id), typed(6, 900, 20),
        )
        val rows = listOf(
            bank(4, 4_567, "METRO #1"), bank(6, 500, "TIM HORTONS #2"), bank(12, 5_000, "COSTCO"),
            // Only one was typed.
            bank(4, 4_567, "METRO #1"),
            // Before the purchase, and long after it.
            bank(17, 900, "A"), bank(28, 900, "B"),
        )
        val lines = StatementPlan.lines(rows, entries, entries.map { it.id }.toSet())
        assertEquals(listOf(entries[0].id, entries[2].id, first.id, null, null, null), lines.map { it.twin?.id })
        assertEquals(listOf(Doubt.ALREADY_HERE, Doubt.ALREADY_HERE, Doubt.ALREADY_HERE, null, null, null), lines.map { it.doubt })
    }

    @Test fun nextMonthsFileAddsOnlyWhatIsNew() {
        fun imported(rows: List<ImportRow>) = StatementPlan.lines(rows, emptyList(), emptySet()).map { StatementPlan.entry(it, it.name, Seed.idFor("coffee")) }
        val coffees = (1..10).map { bank(it, 500, "TIM HORTONS #1") }
        val entries = imported(coffees)
        val ids = entries.map { it.id }.toSet()
        assertEquals(10, ids.size)
        assertTrue(StatementPlan.lines(coffees, entries, ids).isEmpty(), "the same file again")
        // A coffee every day for the same price: the one of the 11th is not the one of the 10th.
        val next = StatementPlan.lines((8..14).map { bank(it, 500, "TIM HORTONS #1") }, entries, ids)
        assertEquals(listOf(11, 12, 13, 14), next.map { it.row.date.day })
        assertTrue(next.all { it.doubt == null })
        // The same days in another kind of file, with a day of difference.
        val other = StatementPlan.lines((1..10).map { bank(it, 500, "TIM HORTONS 0001 MONTREAL").copy(bankId = "1|$it") }, entries, ids)
        assertTrue(other.all { it.doubt == Doubt.ALREADY_HERE })
    }

    @Test fun aSubscriptionWithANewPriceIsTheRecurringEntry() {
        val netflix = typed(1, 1_699, 12, "Netflix").copy(id = "00000001-0000-5000-8000-000000000000", recurringId = "r")
        val rent = typed(2, 150_000, 1, "Rent").copy(recurringId = "r2")
        val lines = StatementPlan.lines(listOf(bank(13, 1_899, "NETFLIX.COM"), bank(14, 9_900, "NETFLIX.COM"), bank(2, 149_000, "ACME")), listOf(netflix, rent), emptySet())
        assertEquals(listOf(netflix.id, null, null), lines.map { it.twin?.id })
    }

    @Test fun namesAreReadable() {
        assertEquals(listOf("Amazon", "Amazon", "Acme Widgets"), listOf("AMZN MKTP CA*RT4GH22O3", "Amzn Mktp CA*1A2B3C4D5", "ACME WIDGETS INC TORONTO ON").map(Merchant::name))
    }

    @Test fun shopsGoWhereTheUserPutsThem() {
        val mine = listOf(
            typed(1, 100, 1, "Costco", "shopping"), typed(2, 100, 2, "Tim Hortons", "coffee"), typed(3, 100, 3, "Tim Hortons", "restaurants"), typed(4, 100, 4, "Tim Hortons", "restaurants"),
        )
        val rows = listOf(bank(10, 1, "COSTCO WHOLESALE W512"), bank(11, 2, "TIM HORTONS #1"), bank(12, 3, "IGA #2"), bank(13, 4, "ACME WIDGETS"), bank(14, 5, "ACME WIDGETS #3"))
        val shops = StatementPlan.shops(StatementPlan.lines(rows, mine, emptySet()), mine, Seed.categories)
        assertEquals(listOf("Acme Widgets", "IGA", "Tim Hortons", "Costco Wholesale"), shops.map { it.name })
        assertEquals(listOf(null, "groceries", "restaurants", "shopping").map { it?.let(Seed::idFor) }, shops.map { it.categoryId })
        assertEquals(2, shops[0].lines.size)
        assertEquals(Seed.idFor("other"), StatementPlan.fallback(Kind.EXPENSE, Seed.categories)?.id)
        // The category it would go to is gone, but not the one above it.
        val without = Seed.categories.filter { it.id != Seed.idFor("coffee") && it.id != Seed.idFor("groceries") }
        assertEquals(listOf(null, Seed.idFor("restaurants")), listOf("IGA", "STARBUCKS").map { StatementPlan.shops(StatementPlan.lines(listOf(bank(1, 1, it)), emptyList(), emptySet()), emptyList(), without).single().categoryId })
    }

    @Test fun whichWayTheMoneyWent() {
        // "Récurrent" is not "reçu".
        assertEquals(
            listOf("2026-12-01 +150000 Paie Acme", "2026-12-02 -8000 Recurrent Bell", "2026-12-03 -4567 Metro"),
            brief(file("Date,Description,Montant,Solde\n2026-12-01,PAIE ACME,1500.00,2500.00\n2026-12-02,PAIEMENT RECURRENT BELL,-80.00,2420.00\n2026-12-03,METRO #1,-45.67,2374.33\n")),
        )
        // Only deposits, with names and without.
        assertEquals(
            listOf("2026-11-30 +125 Interest", "2026-12-15 +150000 Payroll Acme"),
            brief(file("Date,Description,Amount,Balance\n2026-11-30,Interest,1.25,1001.25\n2026-12-15,PAYROLL ACME,1500.00,2501.25\n")),
        )
        assertEquals(
            listOf("2026-11-30 +125 Interest", "2026-12-15 +150000 Payroll Acme"),
            brief(file("11/30/2026,INTEREST,,1.25,1001.25\n12/15/2026,PAYROLL ACME,,1500.00,2501.25\n")),
        )
        assertEquals(
            listOf("2026-11-30 -125 Metro", "2026-12-15 -500 Subway"),
            brief(file("11/30/2026,METRO,1.25,,1001.25\n12/15/2026,SUBWAY,5.00,,996.25\n")),
        )
        // The same without a balance, and with empty columns around it.
        assertEquals(listOf("2026-12-15 +150000 Payroll Acme"), brief(file("2026-12-15,PAYROLL ACME,,1500.00,4500\n")))
        assertEquals(listOf("2026-12-15 -500 Subway"), brief(file("2026-12-15,SUBWAY,5.00,,4500\n")))
        assertEquals(listOf("2026-12-04 +2000 Payroll", "2026-12-05 +100 Interest"), brief(file("Caisse ABC,012345,EOP,2026/12/04,00002,PAYROLL,,,20.00,,,,,1020.00\nCaisse ABC,012345,EOP,2026/12/05,00003,INTEREST,,,1.00,,,,,1021.00\n")))
        assertEquals(listOf("2026-12-03 -4567 Metro"), brief(file("Caisse ABC,012345,EOP,2026/12/03,00001,Achat / METRO #123,,45.67,,,,,,1000.00\n")))
        // One line that says it itself changes nothing for the others.
        assertEquals(
            listOf("2026-12-03 -4567 Metro", "2026-12-04 -1000 Subway", "2026-12-05 +2000 Simons REFUND"),
            brief(file("Date,Type,Description,Amount\n2026-12-03,Purchase,METRO,45.67\n2026-12-04,Purchase,SUBWAY,10.00\n2026-12-05,Credit,SIMONS,-20.00\n")),
        )
        assertEquals(
            listOf("2026-12-01 +150000 Acme", "2026-12-15 +150000 Acme", "2026-12-16 -20000 Metro"),
            brief(file("Date,Transaction,Name,Memo,Amount\n12/01/2026,CREDIT,ACME,,1500.00\n12/15/2026,CREDIT,ACME,,1500.00\n12/16/2026,DEBIT,METRO,,-200.00\n")),
        )
    }

    @Test fun afterTheSwapPayIsNoRefund() {
        val f = file("Date,Description,Amount\n2026-12-01,PAYROLL ACME,1500.00\n2026-12-05,INTEREST,2.00\n2026-12-10,METRO #1,-45.67\n")
        assertEquals(listOf(Kind.INCOME to null, Kind.INCOME to null, Kind.EXPENSE to null), f.rows(swap = true).map { it.kind to it.doubt })
    }

    @Test fun oneFileForAccountsAndCards() {
        val header = "\"Account Type\",\"Account Number\",\"Transaction Date\",\"Cheque Number\",\"Description 1\",\"Description 2\",\"CAD$\",\"USD$\"\n"
        assertEquals(
            listOf("2026-12-15 +150000 Payroll Deposit", "2026-12-16 -4500 Metro", "2026-12-14 +10000 Payment - Thank You / Paiement - Merci TRANSFER", "2026-12-13 -1000 Subway", "2026-12-12 +2000 Simons REFUND"),
            brief(
                file(
                    header + "Chequing,01-1,12/15/2026,,\"PAYROLL DEPOSIT\",\"ACME\",1500.00,,\nChequing,01-1,12/16/2026,,\"Contactless Interac purchase - 1\",\"METRO\",-45.00,,\n" +
                        "Visa,4510,12/14/2026,,\"PAYMENT - THANK YOU / PAIEMENT - MERCI\",,100.00,,\nVisa,4510,12/13/2026,,\"SUBWAY\",,-10.00,,\nVisa,4510,12/12/2026,,\"SIMONS\",,20.00,,\n",
                ),
            ),
        )
        // More deposits than withdrawals.
        assertEquals(
            listOf(Kind.INCOME to null, Kind.INCOME to null, Kind.EXPENSE to null),
            file(header + "Savings,01-2,12/01/2026,,\"Deposit\",,500.00,,\nSavings,01-2,12/15/2026,,\"Deposit\",,500.00,,\nSavings,01-2,12/16/2026,,\"Withdrawal\",,-200.00,,\n").rows().map { it.kind to it.doubt },
        )
    }

    @Test fun aBankWithCategoriesIsAStatement() {
        val card = file(
            "REF,TRANSACTION DATE,POSTED DATE,TYPE,DESCRIPTION,CATEGORY,AMOUNT\n1,2026-12-03,2026-12-04,PURCHASE,METRO #1,Groceries,45.67\n" +
                "2,2026-12-05,2026-12-06,PURCHASE,SUBWAY,Dining,10.00\n3,2026-12-14,2026-12-15,PAYMENT,PAYMENT - THANK YOU,,-100.00\n",
        )
        assertTrue(card.isStatement)
        assertEquals(listOf("2026-12-03 -4567 Metro", "2026-12-05 -1000 Subway", "2026-12-14 +10000 Payment - Thank You TRANSFER"), brief(card))
        assertEquals(
            listOf("2026-12-03 -4567 Metro", "2026-12-14 +10000 Paiement Merci TRANSFER"),
            brief(file("Date;Numéro de carte;Description;Catégorie;Débit;Crédit\n2026-12-03;1234;METRO #1;Épicerie;45,67;\n2026-12-14;1234;PAIEMENT MERCI;Paiement;;100,00\n")),
        )
        // Another expense app.
        assertFalse(file("date,category,amount,description\n2026-12-03,Food,-1.00,Metro\n").isStatement)
    }

    @Test fun cardPaymentsWithOtherNames() {
        assertEquals(
            listOf("2026-12-14 +10000 Payment TRANSFER", "2026-12-03 -4567 Metro", "2026-12-02 -1000 Subway", "2026-12-01 +2000 Simons REFUND"),
            brief(file("Posted Date,Payee,Address,Amount\n12/14/2026,\"PAYMENT\",\"\",100.00\n12/03/2026,\"METRO #1\",\"MONTREAL QC\",-45.67\n12/02/2026,\"SUBWAY\",\"MONTREAL QC\",-10.00\n" + "12/01/2026,\"SIMONS\",\"\",20.00\n")),
        )
        assertEquals(
            listOf(Doubt.TRANSFER, null),
            file(
                "Filter,Date,Description,Sub-description,Status,Type of Transaction,Amount\n,2026-12-14,PAYMENT FROM - *****12*3456,,posted,Credit,-100.00\n,2026-12-15,METRO,MONTREAL QC,posted,Debit,45.67\n",
            ).rows().map { it.doubt },
        )
    }

    @Test fun currencyAndStatusOfALine() {
        assertEquals("USD", file("date,transaction,description,amount,balance,currency\n2026-12-03,SPEND,METRO,-45.67,100.00,USD\n").otherCurrency)
        assertNull(file("date,transaction,description,amount,balance,currency\n2026-12-03,SPEND,METRO,-45.67,100.00,CAD\n").otherCurrency)
        assertEquals(
            listOf("2026-12-03 -4567 Metro"),
            brief(file("Date,Activity Type,Activity Status,Merchant Name,Amount\n2026-12-03,TRANS,APPROVED,METRO,\$45.67\n2026-12-03,TRANS,DECLINED,SUBWAY,\$5.00\n2026-12-03,TRANS,PENDING,SUBWAY,\$6.00\n")),
        )
    }

    @Test fun columnsFoundByWhatIsInThem() {
        // Two texts: what kind of line it is, and who.
        val older = file(
            "12/3/2026,-45.67,\"-\",\"POS Purchase\",\"METRO #1\"\n12/4/2026,-500.00,\"-\",\"Customer Transfer Dr.\",\"/12345 678 SAV\"\n12/5/2026,-5.00,\"-\",\"POS Purchase\",\"SUBWAY\"\n" +
                "12/7/2026,-300.00,\"-\",\"Interac E-Transfer\",\"JANE DOE\"\n12/15/2026,1500.00,\"-\",\"Payroll dep.\",\"ACME\"\n12/16/2026,-5.00,\"-\",\"Service charge\",\"\"\n",
        ).rows()
        assertEquals(listOf(null, Doubt.TRANSFER, null, null, null, null), older.map { it.doubt })
        assertEquals("Service charge", older.last().description)
        // A column of deposits on nearly every line is no balance.
        val savings = file((1..19).joinToString("") { "2026-11-${it.toString().padStart(2, '0')},DEPOSIT $it,,10.00,4500\n" } + "2026-12-01,HYDRO,45.67,,4500\n").rows()
        assertEquals(19 to 1, savings.count { it.kind == Kind.INCOME } to savings.count { it.kind == Kind.EXPENSE })
        // The first refund comes late.
        val late = file((0 until 210).joinToString("") { "2026-11-${(it % 28 + 1).toString().padStart(2, '0')},SHOP $it,10.00,,4500\n" } + "2026-12-01,SIMONS,,45.67,4500\n").rows()
        assertEquals(211 to Kind.INCOME, late.size to late.last().kind)
        // Names that are not known.
        assertEquals(15, file("Jour,Quoi,Combien,Reste\n" + (1..15).joinToString("") { "2026-11-${it.toString().padStart(2, '0')},SHOP $it,-$10.00,$100.00\n" }).rows().size)
        assertEquals(1, file("Transfer date,Description,Amount,Balance\n2026-11-01,METRO,-$10.00,$100.00\n").rows().size)
    }

    @Test fun aSplitPurchaseIsNoTwinOfAnother() {
        val costco = bank(3, 5_000, "COSTCO WHOLESALE W512")
        val id = ImportPlan.idsOf(listOf(costco)).single()
        val entries = listOf(typed(1, 3_000, 3, "Costco").copy(id = id, splitId = id), typed(2, 2_000, 3, split = id))
        val lines = StatementPlan.lines(listOf(costco, bank(6, 2_000, "SHELL C01234")), entries, entries.map { it.id }.toSet())
        assertEquals(listOf("Shell" to null), lines.map { it.name to it.doubt })
    }

    @Test fun aRecurringEntryCanBeChargedEarly() {
        val netflix = typed(1, 1_699, 12, "Netflix").copy(id = "00000001-0000-5000-8000-000000000000", recurringId = "r")
        assertEquals(listOf(Doubt.ALREADY_HERE, null), StatementPlan.lines(listOf(bank(9, 1_699, "NETFLIX.COM"), bank(1, 1_699, "NETFLIX.COM")), listOf(netflix), emptySet()).map { it.doubt })
    }

    @Test fun anImportedEntryThatRepeatsIsStillOneFromAFile() {
        val first = StatementPlan.lines(listOf(bank(1, 2_000, "SWIMMING")), emptyList(), emptySet()).single().let { StatementPlan.entry(it, it.name, Seed.idFor("other")) }
        val next = (listOf(8, 15, 22)).map { bank(it, 2_000, "SWIMMING") }
        val known = setOf(first.id, Uuid5.forOccurrence("rule", first.date.toString()))
        assertEquals(listOf(null, null, null), StatementPlan.lines(next, listOf(first.copy(recurringId = "rule")), known).map { it.doubt })
    }

    @Test fun theSamePeriodInAnotherKindOfFile() {
        val csv = listOf(bank(1, 4_567, "METRO"), bank(10, 1_200, "IGA"), bank(12, 900, "SUBWAY"))
        val entries = StatementPlan.lines(csv, emptyList(), emptySet()).map { StatementPlan.entry(it, it.name, Seed.idFor("groceries")) }
        val ids = entries.map { it.id }.toSet()
        // Posted a day later.
        val ofx = listOf(bank(2, 4_567, "METRO"), bank(11, 1_200, "IGA"), bank(13, 900, "SUBWAY")).mapIndexed { i, r -> r.copy(bankId = "1|$i") }
        assertTrue(StatementPlan.lines(ofx, entries, ids).all { it.doubt == Doubt.ALREADY_HERE })
        val back = StatementPlan.lines(ofx, emptyList(), emptySet()).map { StatementPlan.entry(it, it.name, Seed.idFor("groceries")) }
        assertTrue(StatementPlan.lines(csv, back, back.map { it.id }.toSet()).all { it.doubt == Doubt.ALREADY_HERE })
    }

    @Test fun theSameFeeOnTwoAccountsCanBeTicked() {
        val fee = bank(30, 495, "MONTHLY ACCOUNT FEE")
        val first = listOf(bank(2, 1_000, "METRO"), fee)
        val entries = StatementPlan.lines(first, emptyList(), emptySet()).map { StatementPlan.entry(it, it.name, Seed.idFor("other")) }
        val ids = entries.map { it.id }.toSet()
        val lines = StatementPlan.lines(listOf(bank(3, 700, "IGA"), bank(4, 800, "SUBWAY"), fee), entries, ids)
        assertEquals(listOf(null, null, Doubt.ALREADY_HERE), lines.map { it.doubt })
        assertEquals(entries.last().id, lines.last().twin?.id)
        assertFalse(lines.last().id in ids, "ticked, it is another entry")
        assertEquals(listOf(0, 1, 2), lines.map { it.index })
    }

    @Test fun aRefundThatIsHereAlreadyIsRecognised() {
        val typed = typed(1, 2_000, 6, "Simons").copy(kind = Kind.INCOME)
        val refund = bank(6, 2_000, "SIMONS QUEBEC QC").copy(kind = Kind.INCOME, doubt = Doubt.REFUND)
        assertEquals(listOf(Doubt.ALREADY_HERE to typed.id), StatementPlan.lines(listOf(refund), listOf(typed), emptySet()).map { it.doubt to it.twin?.id })
        assertEquals(Doubt.REFUND, StatementPlan.lines(listOf(refund), emptyList(), emptySet()).single().doubt)
    }

    @Test fun aGasBarIsNotTheShopNextToIt() {
        fun category(text: String, vararg mine: Entry) =
            StatementPlan.shops(StatementPlan.lines(listOf(bank(20, 1, text)), mine.toList(), emptySet()), mine.toList(), Seed.categories).single().categoryId
        assertEquals(Seed.idFor("fuel"), category("COSTCO GAS W512", typed(1, 100, 1, "Costco")))
        assertEquals(Seed.idFor("fuel"), category("CANADIAN TIRE GAS BAR #3", typed(1, 100, 1, "Canadian Tire", "shopping")))
        assertEquals(Seed.idFor("restaurants"), category("UBER* EATS", typed(1, 100, 1, "Uber", "transport")))
        // A name that the bank cut off is still the same shop.
        assertEquals(Seed.idFor("groceries"), category("SHOPPERS DRUG M", typed(1, 100, 1, "Shoppers Drug Mart")))
        // Entries that only went where unknown shops go do not outvote a choice.
        val widgets = (1..3).map { typed(it, 100, it, "Acme Widgets", "other") } + (4..5).map { typed(it, 100, it, "Acme Widgets") }
        assertEquals(Seed.idFor("groceries"), category("ACME WIDGETS", *widgets.toTypedArray()))
        assertEquals(Seed.idFor("other"), category("ACME WIDGETS", typed(1, 100, 1, "Acme Widgets"), typed(2, 100, 2, "Acme Widgets", "other"), typed(3, 100, 3, "Acme Widgets", "other")))
    }
}
