package app.expenser.domain

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** The layouts of Canadian banks, with made-up names and amounts. */
class PdfStatementTest {
    private fun read(pdf: TestPdf): ImportFile = assertIs<ImportReady>(ImportFile.read(pdf.bytes())).file

    private fun show(row: ImportRow): String =
        "${row.date} ${if (row.kind == Kind.EXPENSE) "-" else "+"}${row.cents / 100}.${(row.cents % 100).toString().padStart(2, '0')} ${Merchant.name(row.description)}" + (row.doubt?.let { " ($it)" } ?: "")

    private fun check(pdf: TestPdf, expected: String, offBy: Long? = 0) {
        val file = read(pdf)
        assertEquals(expected.trimIndent(), file.rows().joinToString("\n", transform = ::show))
        assertEquals(offBy, file.offBy)
    }

    // Accounts

    @Test
    fun rbcAccount() = check(
        TestPdf().table("40 >400", """
            =From December 15, 2025 to January 14, 2026
            Your opening balance on December 15, 2025|${'$'}1,250.00
            Total deposits into your account|+ 900.15
            Total withdrawals from your account|- 412.45
            Your closing balance on January 14, 2026|= ${'$'}1,737.70
        """).gap().table("40 80 >380 >470 >560", """
            Date|Description|Withdrawals (${'$'})|Deposits (${'$'})|Balance (${'$'})
            |Opening Balance|||1,250.00
            16 Dec|Payroll NORTHWIND||900.00|
            |Interest paid||.15|2,150.15
            30 Dec|e-Transfer sent|||
            |J SAMPLE ABC123|300.00||1,850.15
            2 Jan|Interac purchase - 0001|||
            |MAPLE GROCERY|87.45||
            |Monthly fee|25.00||1,737.70
            |Closing Balance|||${'$'}1,737.70
        """),
        """
            2025-12-16 +900.00 Payroll NORTHWIND
            2025-12-16 +0.15 Interest paid
            2025-12-30 -300.00 e-Transfer sent J SAMPLE ABC123
            2026-01-02 -87.45 Maple Grocery
            2026-01-02 -25.00 Monthly fee
        """,
    )

    @Test
    fun rbcAccountInFrench() = check(
        TestPdf().table("40 >400", """
            =du 15 décembre 2025 au 14 janvier 2026
            Votre solde d’ouverture le 15 décembre 2025|1 250,00 ${'$'}
            Total des dépôts dans votre compte|+ 900,15
            Total des retraits de votre compte|– 412,45
            Votre solde de clôture le 14 janvier 2026|1 737,70 ${'$'}
        """).gap().table("40 80 >380 >470 >560", """
            Date|Description|Retraits (${'$'})|Dépôts (${'$'})|Solde (${'$'})
            |Solde d’ouverture|||1 250,00
            16 déc|Dépôt de paie||900,00|
            |Intérêts payés||,15|2 150,15
            30 déc|Virement|300,00||1 850,15
            2 jan|Retrait GAB|87,45||
            |Frais mensuels|25,00||1 737,70
        """),
        """
            2025-12-16 +900.00 Dépôt de paie
            2025-12-16 +0.15 Intérêts payés
            2025-12-30 -300.00 Virement (TRANSFER)
            2026-01-02 -87.45 Retrait GAB
            2026-01-02 -25.00 Frais mensuels
        """,
    )

    /** The date comes after the amounts, and every page has its own total. */
    @Test
    fun tdAccount() = check(
        TestPdf().table("40 >560", "DEC 05/25 - JAN 05/26|Page 1 of 2").gap()
            .table("69 >306 >405 417 >534", """
                Description|Withdrawals|Deposits|Date|Balance
                STARTING BALANCE|||DEC05|420.00
                MAPLE GROCERY _V|45.10||DEC08|
                NORTHWIND PAY||600.00|DEC08|974.90
                HYDRO BILL|1,024.90||DEC31|50.00OD
                Total|1,070.00|600.00||
            """).page().table("69 >306 >405 417 >534", """
                Description|Withdrawals|Deposits|Date|Balance
                BALANCE FORWARD|||DEC31|50.00OD
                TFR-FR 1234567||100.00|JAN05|50.00
                Total||100.00||
            """),
        """
            2025-12-08 -45.10 Maple Grocery
            2025-12-08 +600.00 Northwind Pay
            2025-12-31 -1024.90 Hydro
            2026-01-05 +100.00 Tfr-Fr (TRANSFER)
        """,
    )

    /** The headings take two lines, and the shop is below the amount. */
    @Test
    fun bmoAccount() = check(
        TestPdf().table("40", "For the period ending January 15, 2026").gap().table("40 90 >380 >470 >560", """
            ||Amounts deducted|Amounts added|
            Date|Description|from your account (${'$'})|to your account (${'$'})|Balance (${'$'})
            Dec 16|Opening balance|||800.00
            Dec 18|Debit Card Purchase|52.30||747.70
            |MAPLE GROCERY OTTAWA|||
            Jan 02|Direct Deposit NORTHWIND||1,000.00|1,747.70
            Jan 15|Closing totals|52.30|1,000.00|
        """),
        """
            2025-12-18 -52.30 Maple Grocery Ottawa
            2026-01-02 +1000.00 Northwind
        """,
    )

    @Test
    fun scotiabankAccount() = check(
        TestPdf().table("40 >300", """
            Opening Balance on December 10, 2025|${'$'}300.00
            Minus total withdrawals|${'$'}140.25
            Plus total deposits|${'$'}500.00
            Closing Balance on January 9, 2026|${'$'}659.75
        """).gap().table("40 90 >320 >390 >445", """
            ||Amounts|Amounts|
            Date|Transactions|withdrawn (${'$'})|deposited (${'$'})|Balance (${'$'})
            Dec 10|Opening Balance|||300.00
            Dec 12|Point of sale purchase|40.25||259.75
            |MAPLE GROCERY OTTAWA|||
            Jan 2|Deposit||500.00|759.75
            |Withdrawal|100.00||659.75
            Jan 9|Closing Balance|||659.75
        """),
        """
            2025-12-12 -40.25 Maple Grocery Ottawa
            2026-01-02 +500.00 Deposit
            2026-01-02 -100.00 Withdrawal
        """,
    )

    @Test
    fun cibcAccount() = check(
        TestPdf().table("40 >300", """
            =For Dec 1 to Dec 31, 2025
            Opening balance on Dec 1, 2025|${'$'}1,000.00
            Withdrawals|- 250.00
            Deposits|+ 100.00
            Closing balance on Dec 31, 2025|= ${'$'}850.00
        """).gap().table("40 90 >380 >470 >560", """
            Date|Description|Withdrawals (${'$'})|Deposits (${'$'})|Balance (${'$'})
            Dec 1|Opening balance|||${'$'}1,000.00
            Dec 3|E-TRANSFER 000000000001|150.00||850.00
            |J Sample|||
            |ATM WITHDRAWAL|100.00||750.00
            Dec 31|DEPOSIT||100.00|850.00
            |Closing balance|||${'$'}850.00
        """),
        """
            2025-12-03 -150.00 E-TRANSFER J Sample
            2025-12-03 -100.00 Atm Withdrawal
            2025-12-31 +100.00 Deposit
        """,
    )

    /** Several accounts in one file, each with its own balances. */
    @Test
    fun desjardinsAccount() = check(
        TestPdf().table("40", "RELEVÉ DE COMPTE du 1 janvier 2026 au 31 janvier 2026").gap().table("40 74 98 >370 >448 >520 >588", """
            =EOP COMPTE D’OPÉRATIONS COURANTES
            Date|Code|Description|Frais|Retrait|Dépôt|Solde
            ||Solde reporté||||500,00
            2 JAN|SAL|Salaire / EMPLOYEUR EXEMPLE|||1 200,00|1 700,00
            5 JAN|ACH|Achat / EPICERIE EXEMPLE||45,10||1 654,90
            9 JAN|FIX|Frais fixes|2,95|||1 651,95
            =ET1 ÉPARGNE STABLE
            Date|Code|Description|Frais|Retrait|Dépôt|Solde
            ||Solde reporté||||80,00
            31 JAN|INT|Intérêt sur EOP|||0,40|80,40
        """),
        """
            2026-01-02 +1200.00 Salaire EMPLOYEUR EXEMPLE
            2026-01-05 -45.10 Epicerie Exemple
            2026-01-09 -2.95 Frais fixes
            2026-01-31 +0.40 Intérêt sur EOP
        """,
    )

    /** Only month and day as numbers. */
    @Test
    fun nationalBankAccount() = check(
        TestPdf().table("40", "Period from 2026-01-01 to 2026-01-31").gap().table("40 56 80 >380 >470 >560", """
            MM|DD|DESCRIPTION|DEBIT (${'$'})|CREDIT (${'$'})|BALANCE (${'$'})
            01|01|PREVIOUS BALANCE|||1,000.00
            01|05|SAMPLE GROCER|60.25||939.75
            01|15|PAYROLL SAMPLE CO||1,100.00|2,039.75
        """),
        """
            2026-01-05 -60.25 Sample Grocer
            2026-01-15 +1100.00 Payroll Sample Co
        """,
    )

    /** No sign at all: only the balance tells which way the money went. */
    @Test
    fun tangerineAccount() = check(
        TestPdf().table("40", "January 01, 2026 To January 31, 2026").gap().table("40 110 >470 >560", """
            =The Details - Tangerine Chequing Account - 0000000000
            Transaction Date|Transaction Description|Amount(${'$'})|Balance(${'$'})
            01 Jan 2026|Opening Balance|0.00|900.00
            03 Jan 2026|EFT Withdrawal to SAMPLE GYM|30.00|870.00
            09 Jan 2026|EFT Deposit from SAMPLE EMPLOYER|500.00|1,370.00
            |Internet Deposit from Tangerine Savings Account -||
            10 Jan 2026||50.00|1,420.00
            |0000000000||
            31 Jan 2026|Closing Balance|0.00|1,420.00
        """),
        """
            2026-01-03 -30.00 EFT Withdrawal to SAMPLE GYM
            2026-01-09 +500.00 EFT Deposit from SAMPLE EMPLOYER
            2026-01-10 +50.00 from Tangerine Savings Account
        """,
    )

    @Test
    fun simpliiAccount() = check(
        TestPdf().table("40", "statement period: January 1, 2026 - January 31, 2026").gap().table("40 90 140 >380 >470 >560", """
            Trans. date|Eff. date|Transaction|Funds out|Funds in|Balance
            Jan 01||BALANCE FORWARD|||500.00
            Jan 05|Jan 05|POS SAMPLE MART|20.00||480.00
            Jan 15|Jan 15|PAYROLL SAMPLE CO||1,000.00|1,480.00
            =Total funds out 20.00
            =Total funds in 1,000.00
            =closing balance 1,480.00
        """),
        """
            2026-01-05 -20.00 Sample Mart
            2026-01-15 +1000.00 Payroll Sample Co
        """,
    )

    /** Only the month in the title, and no first balance. */
    @Test
    fun eqAccount() = check(
        TestPdf().table("40", "January 2026 Statement").gap().table("40 100 >470 >560", """
            Date|Description|Amount|Balance
            Jan 05|Transfer to SAMPLE|- ${'$'}50.00|${'$'}950.00
            Jan 20|SAMPLE CAFE|- ${'$'}10.00|${'$'}940.00
            Jan 31|Interest received|${'$'}2.10|${'$'}942.10
        """),
        """
            2026-01-05 -50.00 Transfer to SAMPLE (TRANSFER)
            2026-01-20 -10.00 Sample Cafe
            2026-01-31 +2.10 Interest received
        """,
    )

    /** What comes in stands before what goes out, and that has a minus sign too. */
    @Test
    fun neoAccount() = check(
        TestPdf().table("20 >300", """
            =Feb 1, 2026 - Feb 28, 2026
            Opening balance|${'$'}2,000.00
            Closing balance|${'$'}2,020.00
        """).gap().table("20 85 140 >470 >530 >590", """
            Transaction Date|Posted Date|Description|Credits|Debits|Balance
            Feb 3|Feb 3|Bill payment SAMPLE HYDRO||-80.00|1,920.00
            Feb 5|Feb 5|Transfer from Everyday|100.00||2,020.00
        """, step = 23.0),
        """
            2026-02-03 -80.00 Sample Hydro
            2026-02-05 +100.00 Transfer from Everyday (TRANSFER)
        """,
    )

    @Test
    fun wealthsimpleChequing() = check(
        TestPdf().table("40 200", """
            =Mar 1 - Mar 31, 2026
            MAR 1 BALANCE|MAR 31 BALANCE
            ${'$'}500.00|${'$'}1,320.00
        """).gap().table("40 110 180 >470 >560", """
            DATE|POSTED DATE|DESCRIPTION|AMOUNT (CAD)|BALANCE (CAD)
            2026-03-04|2026-03-04|Interac e-Transfer Out SAMPLE|–${'$'}80.00|${'$'}420.00
            2026-03-15|2026-03-15|Direct deposit SAMPLE CO|${'$'}900.00|${'$'}1,320.00
        """),
        """
            2026-03-04 -80.00 Interac e-Transfer Out SAMPLE
            2026-03-15 +900.00 Sample Co
        """,
    )

    // Cards

    /** Two cards, lines about other currencies, a column at the side, and a chart with rates below. */
    @Test
    fun rbcCard() = check(
        TestPdf().table("40 80 120 >390 420 >590", """
            =STATEMENT FROM DEC 20, 2025 TO JAN 19, 2026
            TRANSACTION|POSTING||||
            DATE|DATE|ACTIVITY DESCRIPTION|AMOUNT (${'$'})||
            ||PREVIOUS ACCOUNT BALANCE|${'$'}500.00||
            =J SAMPLE
            =4500 00** **** 0001 – PRIMARY CARDHOLDER
            DEC 21|DEC 22|MAPLE GROCERY OTTAWA ON|${'$'}64.20|Minimum payment|${'$'}10.00
            ||55500000000000000000001||Payment due date|FEB 9, 2026
            DEC 30|DEC 31|AIRPORT CAFE SEATTLE WA|${'$'}20.00|Credit limit|${'$'}5,000.00
            ||Foreign Currency - USD 15.00 Exchange rate - 1.33333||Purchases & debits|${'$'}94.20
            JAN 05|JAN 05|AUTOMATIC PAYMENT - THANK YOU|-${'$'}500.00||
            ||SUBTOTAL OF MONTHLY ACTIVITY|-${'$'}415.80||
            =B SAMPLE
            =4500 00** **** 0002 – CO-APPLICANT CARDHOLDER
            JAN 08|JAN 09|CORNER STORE TORONTO ON|${'$'}10.00||
            ||SUBTOTAL OF MONTHLY ACTIVITY|${'$'}10.00||
            ||TOTAL ACCOUNT BALANCE|${'$'}94.20||
        """).gap().table("40 >160 200", """
            =Interest Rate Chart
            Rate|Balance|Expiry Date
            1.99%|${'$'}60.00|Aug 10/26
            19.99%|${'$'}34.20|
        """),
        """
            2025-12-21 -64.20 Maple Grocery
            2025-12-30 -20.00 Airport Cafe Seattle Wa
            2026-01-05 +500.00 Automatic Payment - Thank You (TRANSFER)
            2026-01-08 -10.00 Corner Store
        """,
    )

    @Test
    fun rbcCardInFrench() = check(
        TestPdf().table("40 80 120 >390", """
            =RELEVÉ DU 20 DÉC. 2025 AU 19 JAN. 2026
            =Limite de crédit 5 000,00 ${'$'}
            DATE|DATE|DESCRIPTION|MONTANT (${'$'})
            ||SOLDE DE COMPTE PRÉCÉDENT|500,00 ${'$'}
            21 DÉC|22 DÉC|ÉPICERIE ÉRABLE|1 064,20 ${'$'}
            30 DÉC|31 DÉC|CAFÉ AÉROPORT|20,00 ${'$'}
            ||DEVISE ÉTRANGÈRE - 15,00 USD  TAUX DE CHANGE - 1,33333|
            5 JAN|5 JAN|PAIEMENT - MERCI|-500,00 ${'$'}
            ||SOUS-TOTAL DES OPÉRATIONS POUR LE MOIS|584,20 ${'$'}
            ||SOLDE COURANT|1 084,20 ${'$'}
        """),
        """
            2025-12-21 -1064.20 Épicerie Érable
            2025-12-30 -20.00 Café Aéroport
            2026-01-05 +500.00 Paiement - Merci (TRANSFER)
        """,
    )

    /** "CR" after what was paid back, sometimes a little apart. */
    @Test
    fun bmoCard() = check(
        TestPdf().table("40 90 140 >400 404", """
            =Statement period Dec. 16, 2025 - Jan. 15, 2026
            Previous total balance, Dec. 15, 2025|||${'$'}120.00|
            Total balance|||${'$'}45.00|
            Minimum payment due|||${'$'}10.00|
            TRANS|POSTING|||
            DATE|DATE|DESCRIPTION|AMOUNT (${'$'})|
            =Card number: XXXX XXXX XXXX 0001
            Dec. 18|Dec. 19|MAPLE GROCERY OTTAWA ON|75.00|
            Dec. 22|Dec. 22|PAYMENT RECEIVED|120.00|CR
            Jan. 5|Jan. 6|BOOKSHOP RETURN|30.00|CR
            =Total for card number XXXX XXXX XXXX 0001 ${'$'}45.00
        """),
        """
            2025-12-18 -75.00 Maple Grocery
            2025-12-22 +120.00 Payment Received (TRANSFER)
            2026-01-05 +30.00 Bookshop Return (REFUND)
        """,
    )

    /** A number first, a minus sign last, and other currencies in the same line. */
    @Test
    fun scotiabankCard() = check(
        TestPdf().table("40 65 105 145 260 320 340 >500", """
            =Statement Period Dec 10, 2025 - Jan 9, 2026
            Previous balance, Dec 9/25|||||||${'$'}200.00
            Payments/credits|||||||- ${'$'}212.00
            Purchases/charges|||||||+ ${'$'}96.50
            New Balance|||||||= ${'$'}84.50
            Minimum payment|||||||${'$'}10.00
            REF.#|TRANS. DATE||DETAILS||||AMOUNT(${'$'})
            001|Dec 12|Dec 13|MAPLE GROCERY|OTTAWA|ON||60.00
            002|Dec 20|Dec 22|BOOKSHOP|NEW YORK|NY|AMT 27.00 USD|36.50
            003|Jan 2|Jan 2|PAYMENT THANK YOU||||200.00-
            004|Jan 4|Jan 5|BOOKSHOP RETURN|OTTAWA|ON||12.00 -
        """),
        """
            2025-12-12 -60.00 Maple Grocery
            2025-12-20 -36.50 Bookshop
            2026-01-02 +200.00 Payment Thank You (TRANSFER)
            2026-01-04 +12.00 Bookshop Return (REFUND)
        """,
    )

    /** Payments have no sign, only a title above them. */
    @Test
    fun cibcCard() = check(
        TestPdf().table("40 85 130 330 >560", """
            =Transactions from December 24, 2025 to January 23, 2026
            Previous balance||||${'$'}100.00
            Total credits||||- ${'$'}115.00
            Total charges||||+ ${'$'}82.00
            Total balance||||= ${'$'}67.00
            Credit limit||||${'$'}5,000.00
            =Your payments
            Trans date|Post date|Description||Amount(${'$'})
            Jan 05|Jan 06|INTERNET BANKING||100.00
            Total payments||||${'$'}100.00
            =Your interest
            Trans date|Post date|Description|Annual interest rate|Amount(${'$'})
            Jan 23|Jan 23|REGULAR PURCHASES|20.99%|2.00
            Total interest this period||||${'$'}2.00
            =Your new charges and credits
            Trans date|Post date|Description|Spend Categories|Amount(${'$'})
            =Card number 5000 XXXX XXXX 0001
            Dec 28|Dec 29|Ý MAPLE GROCERY OTTAWA ON|Retail and Grocery|80.00
            Jan 10|Jan 11|BOOKSHOP RETURN TORONTO ON|Retail and Grocery|-15.00
            Total for 5000 XXXX XXXX 0001||||${'$'}65.00
        """),
        """
            2026-01-05 +100.00 Internet Banking (TRANSFER)
            2026-01-23 -2.00 Regular Purchases
            2025-12-28 -80.00 Maple Grocery
            2026-01-10 +15.00 Bookshop Return (REFUND)
        """,
    )

    /** Day and month as two numbers, a comma for the cents, and a share of the amount as a reward. */
    @Test
    fun desjardinsCard() = check(
        TestPdf().table("40 56 80 96 120 >420 >520", """
            =DATE DU RELEVÉ  Jour 05 Mois 01 Année 2026
            =Limite de crédit 5 000,00
            Solde précédent||||||250,00
            Achats / débits||||||1 244,50
            Paiements / crédits||||||250,00
            Nouveau solde courant||||||1 244,50
            =Transactions effectuées avec la carte de : PRENOM NOM
            J|M|J|M|Description|BONIDOLLARS|Montant
            28|12|29|12|CAFE EXEMPLE MONTREAL QC|1,00 %|30,00
            02|01|03|01|BOUTIQUE EXEMPLE BOSTON MA|1,00 %|1 214,50
            ||||860,00 DOLLAR AMERICAIN TX: 1.412209||
            Total||||||1 244,50
            =Opérations au compte
            30|12|30|12|PAIEMENT CAISSE||250,00CR
        """),
        """
            2025-12-28 -30.00 Cafe Exemple
            2026-01-02 -1214.50 Boutique Exemple Boston Ma
            2025-12-30 +250.00 Caisse (TRANSFER)
        """,
    )

    @Test
    fun nationalBankCard() = check(
        TestPdf().table("40 56 80 150 166 190 >520", """
            =20 Dec 2025 - 19 Jan 2026
            PREVIOUS BALANCE||||||40.00
            NEW BALANCE||||||18.40
            CREDIT LIMIT||||||5,000.00
            MM|DD|REFERENCE|MM|DD|DESCRIPTION|AMOUNT
            12|20|A000000001|12|23|SAMPLE STORE MONTREAL QC|18.40
            12|28|A000000002|12|29|PAYMENT VIA ELECTRONIC TRANSFER|40.00-
        """),
        """
            2025-12-20 -18.40 Sample Store
            2025-12-28 +40.00 Via Electronic Transfer (TRANSFER)
        """,
    )

    /** The year in every line, and a second amount that is only a reward. */
    @Test
    fun tangerineCard() = check(
        TestPdf().table("40 100 160 >350 >400 430 >590", """
            =Statement period Apr 8 to May 7, 2026
            Transaction|Posted|||||
            Date|Date|Description|Amount|Reward||
            12-Apr-2026|14-Apr-2026|SAMPLE STORE TORONTO ON|${'$'}45.20||Previous Balance|${'$'}100.00
            18-Apr-2026|20-Apr-2026|SAMPLE SHOP NEW YORK NY|${'$'}70.00||Payments & other credits|-${'$'}100.00
            ||50.00 USD @ 1.400000000|||Purchases|${'$'}115.20
            22-Apr-2026|22-Apr-2026|PAYMENT - THANK YOU|-${'$'}100.00|–|New Balance|${'$'}115.20
            |||||Minimum payment|${'$'}10.00
        """),
        """
            2026-04-12 -45.20 Sample Store
            2026-04-18 -70.00 Sample Shop New York Ny
            2026-04-22 +100.00 Payment - Thank You (TRANSFER)
        """,
    )

    /** The day first, with slashes. Every date would also be possible the other way around. */
    @Test
    fun pcFinancialCard() = check(
        TestPdf().table("40 90 140 >520", """
            =Statement date: Feb. 17, 2026
            Previous Balance|||${'$'}200.00
            New Balance|||${'$'}71.10
            Minimum payment|||${'$'}10.00
            Transaction|Posting||
            date dd/mm|date dd/mm|Account activity|Amount
            27/01|28/01|SAMPLE GROCER OTTAWA ON|${'$'}64.10
            30/01|02/02|SAMPLE APP SEATTLE WA USD|
            ||5.00 USA 1.400000000|${'$'}7.00
            05/02|05/02|PAYMENT|-${'$'}200.00
        """),
        """
            2026-01-27 -64.10 Sample Grocer
            2026-01-30 -7.00 Sample App Seattle Wa Usd
            2026-02-05 +200.00 Payment (TRANSFER)
        """,
    )

    @Test
    fun triangleCard() = check(
        TestPdf().table("40 90 140 >520", """
            =Statement date  January 20, 2026
            Previous balance|||${'$'}50.00
            Balance Due|||${'$'}88.20
            Minimum payment|||${'$'}10.00
            TRANSACTION|POSTING||
            DATE|DATE|TRANSACTION DESCRIPTION|AMOUNT (${'$'})
            =Payments received
            Jan 10|Jan 10|PAYMENT|-50.00
            =Purchases
            Jan 04|Jan 05|SAMPLE HARDWARE 000 OTTAWA ON|88.20
        """),
        """
            2026-01-10 +50.00 Payment (TRANSFER)
            2026-01-04 -88.20 Sample Hardware
        """,
    )

    /** The labels of the balances stand above them. */
    @Test
    fun amexCard() = check(
        TestPdf().table("40 140 240 340 440", """
            Prepared For|Account Number|Opening Date|Closing Date|
            J SAMPLE|XXXX XXXXXX 00001|Jan 4, 2026|Feb 3, 2026|
            Previous Balance|Less Payments|Plus Purchases|Equals New Balance|Minimum Payment
            ${'$'}300.00|${'$'}300.00|${'$'}182.30|${'$'}182.30|${'$'}10.00
        """).gap().table("40 90 140 >520", """
            Transaction|Posting||
            Date|Date|Details|Amount (${'$'})
            =New Payments
            Jan 15|Jan 15|PAYMENT RECEIVED - THANK YOU|-300.00
            =New Transactions for J SAMPLE
            Jan 6|Jan 7|SAMPLE BAKERY TORONTO|12.30
            Jan 10|Jan 12|SAMPLE HOTEL LONDON|170.00
            ||POUND STERLING 100.00 @ 1.7000|
            Total of New Transactions|||182.30
        """),
        """
            2026-01-15 +300.00 Payment Received - Thank You (TRANSFER)
            2026-01-06 -12.30 Sample Bakery Toronto
            2026-01-10 -170.00 Sample Hotel London
        """,
    )

    /** Purchases with a minus sign, payments without one. */
    @Test
    fun neoCard() = check(
        TestPdf().table("40 90 140 >520", """
            =May 31, 2026 - Jun 27, 2026
            Previous Amount Owing|||${'$'}100.00
            New Amount Owing|||${'$'}6.50
            Transaction Date|Posted Date|Description|Amount
            Jun 2|Jun 3|SAMPLE CAFE OTTAWA ON|-${'$'}6.50
            Jun 10|Jun 10|Payment|${'$'}100.00
        """),
        """
            2026-06-02 -6.50 Sample Cafe
            2026-06-10 +100.00 Payment (TRANSFER)
        """,
    )

    /** Every balance is on the page: an amount in both columns, the newest line first, only a plus sign. */
    @Test
    fun lessUsualAccounts() {
        check(
            TestPdf().table("40", "March 1, 2026 to March 31, 2026").gap().table("40 110 >380 >470 >560", """
                Date|Description|Debit|Credit|Balance
                2026-03-09|SAMPLE CAFE|${'$'}4.00|${'$'}0.00|${'$'}111.00
                2026-03-05|SAMPLE SHOP|${'$'}5.00|${'$'}0.00|${'$'}115.00
                2026-03-04|SAMPLE CO|${'$'}0.00|${'$'}20.00|${'$'}120.00
            """),
            """
                2026-03-09 -4.00 Sample Cafe
                2026-03-05 -5.00 Sample Shop
                2026-03-04 +20.00 Sample Co
            """,
        )
        check(
            TestPdf().table("40 >560", """
                =January 1, 2026 to January 31, 2026
                Opening balance|=${'$'}100.00
                Closing balance|=${'$'}130.00
            """).gap().table("40 110 >560", """
                Date|Description|Amount
                Jan 5, 2026|SAMPLE CO|+${'$'}50.00
                Jan 6, 2026|SAMPLE SHOP|${'$'}20.00
            """),
            """
                2026-01-05 +50.00 Sample Co
                2026-01-06 -20.00 Sample Shop
            """,
        )
    }

    /** The text has no spaces at all. */
    @Test
    fun wordsWithoutSpaces() = check(
        TestPdf().table("40 80 120 >560", """
            =STATEMENTFROMDEC20,2025TOJAN19,2026
            PREVIOUSACCOUNTBALANCE|||${'$'}10.00
            Credit limit|||${'$'}5,000.00
            DEC21|DEC22|MAPLEGROCERY|${'$'}64.20
            JAN05|JAN05|PAYMENT-THANKYOU|-${'$'}10.00
            TOTALACCOUNTBALANCE|||${'$'}64.20
        """),
        """
            2025-12-21 -64.20 Maplegrocery
            2026-01-05 +10.00 Payment-Thankyou (TRANSFER)
        """,
    )

    /** Shops that begin like a month, or have a number like a date. */
    @Test
    fun shopsThatLookLikeDates() = check(
        card("Dec 12|Dec 13|DECATHLON 5 TORONTO|60.00", "Dec 14|Dec 14|MARTIN 12|20.00", "Dec 15|Dec 16|MAY 24 FLOWERS|5.00", newBalance = "285.00"),
        """
            2025-12-12 -60.00 Decathlon
            2025-12-14 -20.00 Martin
            2025-12-15 -5.00 May Flowers
        """,
    )

    // What can go wrong

    private fun card(vararg rows: String, newBalance: String) = TestPdf().table("40 90 140 >520", """
        =Statement Period Dec 10, 2025 - Jan 9, 2026
        Previous balance|||200.00
        New balance|||$newBalance
        Minimum payment|||10.00
        Trans Date|Post Date|Description|Amount (${'$'})
    """ + rows.joinToString("") { "\n        $it" })

    @Test
    fun saysHowMuchIsMissing() {
        val rows = arrayOf("Dec 12|Dec 13|MAPLE GROCERY|60.00", "Jan 2|Jan 2|PAYMENT THANK YOU|-200.00", "Jan 4|Jan 4|BOOKSHOP|15.00")
        assertEquals(0, read(card(*rows, newBalance = "75.00")).offBy)
        assertEquals(1234, abs(read(card(*rows, newBalance = "87.34")).offBy!!))
        // Without any balance there is nothing to compare, and then the direction can be wrong as well.
        val list = read(TestPdf().table("40 >520", "March 1, 2026 to March 31, 2026").table("40 90 >520", """
            Date|Description|Amount
            Mar 5|SAMPLE SHOP|5.00
            Mar 9|SAMPLE CAFE|4.00
        """))
        assertEquals(null, list.offBy)
        assertTrue(!list.isDirectionSure)
    }

    /** "New Balance" makes shoes, and a hardware store can be called "Total". */
    @Test
    fun keepsShopsNamedLikeABalance() = check(
        card("Dec 12|Dec 13|NEW BALANCE TORONTO TORONTO ON|60.00", "Dec 14|Dec 14|TOTAL HARDWARE|20.00", "Dec 14|Dec 14|TOTAL HARDWARE|20.00", "Dec 20|Dec 20|7-11 STORE|5.00", newBalance = "305.00"),
        """
            2025-12-12 -60.00 New Balance Toronto
            2025-12-14 -20.00 Total Hardware
            2025-12-14 -20.00 Total Hardware
            2025-12-20 -5.00 Store
        """,
    )

    @Test
    fun knowsWhenThereIsNothingToImport() {
        assertEquals(ImportProblem.PDF, ImportFile.read(card(newBalance = "200.00").bytes()))
        assertEquals(ImportProblem.PDF, ImportFile.read(TestPdf().table("40", "A letter from Dec 12, 2025 about nothing at all").bytes()))
        assertEquals(ImportProblem.PICTURE, ImportFile.read(TestPdf().bytes()))
    }
}
