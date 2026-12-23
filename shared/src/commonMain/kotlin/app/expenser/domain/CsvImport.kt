package app.expenser.domain

import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlin.math.abs

/**
 * A CSV file from another app, a bank or a card. The columns are found by their names, in English or French, or by what is in
 * them when they have none. So are the separator, the decimal sign, the order of day and month and what a minus sign means.
 */
class CsvFile private constructor(table: List<List<String>>, private val columns: Map<Column, Int>) : ImportFile {

    private enum class Column(vararg val names: String) {
        DATE(
            "date", "transaction date", "date de transaction", "date de la transaction", "date d'operation", "date de l'operation", "date operation",
            "posting date", "date posted", "posted date", "date d'inscription", "transfer date", "date du virement",
        ),
        // An app with several currencies writes the amount in the main one as well.
        CONVERTED("converted amount", "montant converti"),
        AMOUNT("amount", "montant", "somme", "value", "valeur", "cad$", "amount (cad)", "montant (cad)", "transaction amount", "montant de la transaction"),
        DEBIT("debit", "withdrawal", "withdrawals", "retrait", "retraits", "debits", "funds out", "money out", "debit amount", "withdrawals ($)", "retraits ($)"),
        CREDIT("credit", "deposit", "deposits", "depot", "depots", "credits", "funds in", "money in", "credit amount", "deposits ($)", "depots ($)"),
        BALANCE("balance", "solde", "balance ($)", "solde ($)", "running balance"),
        KIND("kind", "type", "income/expense", "transaction type", "type de transaction", "type of transaction", "activity type", "transaction"),
        STATUS("status", "statut", "etat", "activity status", "transaction status"),
        CURRENCY("currency", "devise", "monnaie"),
        // One bank puts all accounts and cards in one file.
        ACCOUNT("account type", "type de compte"),
        CATEGORY("category", "categorie", "category name"),
        SUBCATEGORY("subcategory", "sub-category", "sub category", "sous-categorie", "sous categorie"),
        DESCRIPTION("description", "note", "notes", "memo", "libelle", "details", "payee", "comment", "commentaire", "title", "titre", "name", "nom"),
        // Where the money went, in a statement.
        SHOP(
            "merchant name", "merchant", "nom du commercant", "commercant", "payee", "beneficiaire", "name", "nom", "description", "description 1",
            "transaction details", "details de la transaction", "details", "libelle", "memo", "note",
        ),
        MORE("description 2", "sub-description", "sous-description"),
    }

    private enum class DateOrder { DAY_FIRST, MONTH_FIRST }

    // Some cards also list what was refused or is still to come.
    private val lines = table.filter { line -> cell(line, Column.STATUS).let { it.isEmpty() || !NOT_DONE.containsMatchIn(plain(it)) } }

    override val lineCount = table.size
    /** A card can have a column with categories, too. Then it is the payment of the card that gives it away. */
    override val isStatement = Column.CATEGORY !in columns || BANK_ONLY.any { it in columns } ||
        Column.CONVERTED !in columns && lines.none { kindOf(cell(it, Column.KIND)) != null } && lines.any { Merchant.isCardPayment(cell(it, Column.SHOP)) }
    override val otherCurrency: String? =
        if (Column.CONVERTED in columns) null else lines.firstNotNullOfOrNull { line -> cell(line, Column.CURRENCY).uppercase().takeIf { it.length == 3 && it != "CAD" } }
    override val isDirectionSure get() = false
    override val isDateUnclear: Boolean
    override val isProbablyDayFirst: Boolean

    private val dayFirst: Boolean
    private val decimal: Char?

    /** Banks write what goes out with a minus sign. Most cards write purchases without one, and what was paid back with one. */
    private val isSpendingPositive: Boolean
    private val isCard: Boolean

    init {
        val pairs = lines.mapNotNull { dateParts(cell(it, Column.DATE)) }.filter { it[0].length <= 2 }.map { it[0].toInt() to it[1].toInt() }
        val dayFirstSure = pairs.any { it.first > 12 }
        isDateUnclear = pairs.isNotEmpty() && !dayFirstSure && pairs.none { it.second > 12 }
        dayFirst = dayFirstSure || isDateUnclear
        isProbablyDayFirst = dayFirst && (dayFirstSure || days(DateOrder.DAY_FIRST) <= days(DateOrder.MONTH_FIRST))
        val amounts = lines.flatMap { line -> MONEY.map { cell(line, it) } }
        // A sign followed by one or two digits at the end can only be the decimal sign.
        decimal = listOf('.', ',').firstOrNull { sign -> amounts.any { Regex("\\$sign\\d{1,2}\\D*$").containsMatchIn(it) } }

        val signed = lines.mapNotNull { line -> signedCents(line)?.let { line to it } }
        val payment = if (isStatement) signed.firstOrNull { (line, _) -> Merchant.isCardPayment(text(line)) }?.second else null
        // Some lines say themselves which way the money went.
        val (told, untold) = signed.partition { (line, _) -> kindOf(cell(line, Column.KIND)) != null }
        val less = untold.count { it.second < 0 }
        isSpendingPositive = Column.CREDIT !in columns && (Column.DEBIT !in columns || Column.AMOUNT in columns) && untold.isNotEmpty() && when {
            payment != null -> payment < 0
            Column.BALANCE in columns || Column.ACCOUNT in columns -> false
            // A list of amounts without any minus sign is spending.
            less == 0 -> true
            !isStatement -> false
            else -> untold.size - less > less
        }
        isCard = payment != null || isStatement && (
            Column.BALANCE !in columns && signed.any { (line, cents) -> !isExpense(line, cents) && Merchant.isOnlyPayment(text(line)) } ||
                isSpendingPositive && signed.any { it.second < 0 } ||
                told.any { (line, cents) -> cents > 0 && kindOf(cell(line, Column.KIND)) == Kind.EXPENSE } && told.any { (line, cents) -> cents < 0 && kindOf(cell(line, Column.KIND)) == Kind.INCOME }
            )
    }

    /** What comes in on a card is a refund. In the other direction, a card is what looked like a bank account. */
    private fun isOnCard(line: List<String>, swap: Boolean): Boolean {
        val account = plain(cell(line, Column.ACCOUNT))
        return when {
            BANK_ACCOUNTS.any(account::startsWith) -> false
            CARD_ACCOUNTS.any(account::startsWith) -> true
            swap -> !isCard && Column.BALANCE !in columns
            else -> isCard
        }
    }

    /** How long the period of the file is. The entries of one file are close together, so the shorter one is the likely one. */
    private fun days(order: DateOrder): Int {
        val dates = lines.mapNotNull { line -> dateParts(cell(line, Column.DATE))?.let { toDate(it, order) } }
        return if (dates.isEmpty()) 0 else dates.min().daysUntil(dates.max())
    }

    private fun cell(line: List<String>, column: Column): String = columns[column]?.let(line::getOrNull)?.trim().orEmpty()

    private fun text(line: List<String>): String =
        if (!isStatement) cell(line, Column.DESCRIPTION).replace(GUARD, "").take(MAX_DESCRIPTION)
        else listOf(cell(line, Column.SHOP), cell(line, Column.MORE)).filter { it.isNotEmpty() }.distinct().joinToString(Merchant.GAP).take(MAX_DESCRIPTION)

    private fun isExpense(line: List<String>, cents: Long): Boolean =
        kindOf(cell(line, Column.KIND))?.let { it == Kind.EXPENSE } ?: ((cents < 0) != isSpendingPositive)

    override fun rows(dayFirst: Boolean, swap: Boolean): List<ImportRow> {
        val order = if (if (isDateUnclear) dayFirst else this.dayFirst) DateOrder.DAY_FIRST else DateOrder.MONTH_FIRST
        return lines.mapNotNull { line ->
            val cents = signedCents(line)
            val date = dateParts(cell(line, Column.DATE))?.let { toDate(it, order) }
            if (cents == null || cents == 0L || date == null) return@mapNotNull null
            val kind = if (isExpense(line, cents) != swap) Kind.EXPENSE else Kind.INCOME
            val text = text(line)
            ImportRow(
                date, abs(cents), kind,
                category = if (isStatement) "" else cell(line, Column.CATEGORY).take(MAX_NAME),
                subcategory = if (isStatement) "" else cell(line, Column.SUBCATEGORY).take(MAX_NAME),
                description = text,
                doubt = when {
                    !isStatement -> null
                    Merchant.isTransfer(text) || kind == Kind.INCOME && Merchant.isOnlyPayment(text) -> Doubt.TRANSFER
                    kind == Kind.INCOME && isOnCard(line, swap) && !Merchant.isPay(text) -> Doubt.REFUND
                    else -> null
                },
            )
        }
    }

    private fun signedCents(line: List<String>): Long? {
        cell(line, Column.CONVERTED).let { if (it.isNotEmpty()) return cents(it) }
        if (Column.AMOUNT in columns) return cents(cell(line, Column.AMOUNT))
        val out = cents(cell(line, Column.DEBIT))
        val back = cents(cell(line, Column.CREDIT))
        if (out == null && back == null) return null
        return abs(back ?: 0) - abs(out ?: 0)
    }

    private fun cents(text: String): Long? {
        val negative = text.any { it == '-' || it == '−' } || (text.startsWith("(") && text.endsWith(")"))
        val number = text.filter { it.isDigit() || it == '.' || it == ',' }
        val last = number.lastIndexOfAny(charArrayOf('.', ','))
        val isDecimal = last >= 0 && when {
            number.any { it == '.' } && number.any { it == ',' } -> true
            number.count { it == number[last] } > 1 -> false
            else -> number[last] == decimal
        }
        val whole = (if (isDecimal) number.take(last) else number).filter { it.isDigit() }
        val fraction = if (isDecimal) number.drop(last + 1) else ""
        if (whole.isEmpty() && fraction.isEmpty() || whole.length > 12) return null
        val digits = fraction.padEnd(3, '0')
        val value = whole.ifEmpty { "0" }.toLong() * 100 + digits.take(2).toLong() + if (digits[2] >= '5') 1 else 0
        return if (negative) -value else value
    }

    companion object {
        private const val MAX_NAME = 40
        private const val MAX_DESCRIPTION = 200
        private val MONEY = listOf(Column.CONVERTED, Column.AMOUNT, Column.DEBIT, Column.CREDIT)
        private val BANK_ONLY = listOf(Column.STATUS, Column.DEBIT, Column.CREDIT, Column.BALANCE, Column.ACCOUNT)
        private val BANK_ACCOUNTS = listOf("cheq", "sav", "epargne", "compte")
        private val CARD_ACCOUNTS = listOf("visa", "master", "amex", "credit", "carte")
        private val DATE = Regex("^(\\d{4})[-/.](\\d{1,2})[-/.](\\d{1,2})|^(\\d{1,2})[-/.](\\d{1,2})[-/.](\\d{4}|\\d{2})|^(\\d{4})(\\d{2})(\\d{2})(?!\\d)")
        private val NAMED_DATE = Regex("^(\\d{1,2})[ ./-]*([a-z]{3,9})[ .,/-]+(\\d{4}|\\d{2})(?!\\d)|^([a-z]{3,9})\\.? +(\\d{1,2}),? +(\\d{4})")
        private val MONTHS = listOf(
            "jan" to 1, "feb" to 2, "fev" to 2, "mar" to 3, "apr" to 4, "avr" to 4, "may" to 5, "mai" to 5, "juil" to 7, "jul" to 7, "jun" to 6, "juin" to 6,
            "aug" to 8, "aou" to 8, "sep" to 9, "oct" to 10, "nov" to 11, "dec" to 12,
        )
        private val AMOUNT_ONLY = Regex("^[(+−-]?\\s*\\$?\\s*[+−-]?\\d[\\d\\s\u00A0\u202F,.]*\\$?\\s*\\)?-?$")
        private const val MAX_AMOUNT_LENGTH = 40
        private val WITH_CENTS = Regex("[.,]\\d{2}\\D*$")
        private val NOT_DONE = Regex("declin|refus|pending|en attente|cancel|annul|failed|echou")
        /** Our own export puts an apostrophe before what a spreadsheet would take for a formula. */
        private val GUARD = Regex("^'(?=[=+\\-@])")
        private val EXPENSE_WORDS = setOf("expense", "expenses", "depense", "depenses", "debit", "withdrawal", "retrait")
        private val INCOME_WORDS = setOf("income", "revenu", "revenus", "credit", "deposit", "depot")

        /** Null when this is not a table with at least a date and an amount. */
        fun read(text: String): CsvFile? {
            val tables = listOf(',', ';', '\t').map { parse(text, it) }
            tables.forEach { table ->
                // The first line that names the columns; some files begin with a title or an account number.
                table.take(20).forEachIndexed { i, header ->
                    val columns = columnsOf(header)
                    if (Column.DATE in columns && MONEY.any { it in columns }) return usable(table.drop(i + 1), columns)
                }
            }
            // The first line can still hold names, only none that are known.
            return tables.flatMap { listOf(it, it.drop(1)) }.firstNotNullOfOrNull { table -> guessColumns(table)?.let { usable(table, it) } }
        }

        private fun usable(table: List<List<String>>, columns: Map<Column, Int>) = CsvFile(table, columns).takeIf { it.rows().isNotEmpty() }

        private fun columnsOf(header: List<String>): Map<Column, Int> {
            val names = header.map { plain(it).replace('_', ' ').replace('’', '\'') }
            return Column.entries.mapNotNull { column ->
                // In the order of the known names, so that "description" wins over "name".
                column.names.firstNotNullOfOrNull { name -> names.indexOf(name).takeIf { it >= 0 } }?.let { column to it }
            }.toMap()
        }

        /** Several banks leave out the names of the columns. What is in them tells what they are. */
        private fun guessColumns(table: List<List<String>>): Map<Column, Int>? {
            val cells = List(table.maxOfOrNull { it.size } ?: return null) { i -> table.map { it.getOrNull(i)?.trim().orEmpty() } }
            val date = cells.indexOfFirst { column -> column.count(::isDate) >= column.size * 0.9 }.takeIf { it >= 0 } ?: return null
            val money = cells.indices.filter { i ->
                val filled = cells[i].filter { it.isNotEmpty() }
                i != date && filled.isNotEmpty() && filled.all { it.length <= MAX_AMOUNT_LENGTH && AMOUNT_ONLY.matches(it) } && filled.any(WITH_CENTS::containsMatchIn)
            }
            if (money.isEmpty()) return null
            // The balance is the last amount, and it is on every line, next to another amount.
            val balance = money.last().takeIf { i -> money.size > 1 && cells[i].count { it.isNotEmpty() } >= table.size * 0.95 && table.indices.any { row -> cells[i][row].isNotEmpty() && money.any { it != i && cells[it][row].isNotEmpty() } } }
            val amounts = money.filter { it != balance }
            val credit = amounts.drop(1).firstOrNull { i -> table.indices.none { cells[i][it].isNotEmpty() && cells[amounts[0]][it].isNotEmpty() } }
            // When nothing came in yet, or nothing went out, the empty column beside it tells which one this is.
            fun isBlank(i: Int) = i in cells.indices && i != date && cells[i].all { it.isEmpty() }
            val hasSigns = cells[amounts[0]].any { '-' in it || '−' in it || '(' in it }
            val only = when {
                credit != null -> Column.DEBIT
                hasSigns -> Column.AMOUNT
                // One bank has an empty column before both of them.
                isBlank(amounts[0] - 1) && (isBlank(amounts[0] - 2) || !isBlank(amounts[0] + 1)) -> Column.CREDIT
                isBlank(amounts[0] + 1) -> Column.DEBIT
                else -> Column.AMOUNT
            }
            // Where the money went changes most from line to line.
            val texts = cells.indices.filter { i -> i != date && i !in money && cells[i].any { text -> text.any(Char::isLetter) } }
                .sortedWith(compareByDescending<Int> { cells[it].toSet().size }.thenByDescending { cells[it].sumOf(String::length) })
            return buildMap {
                put(Column.DATE, date)
                texts.firstOrNull()?.let { put(Column.SHOP, it) }
                texts.drop(1).firstOrNull { cells[it].toSet().size > 1 }?.let { put(Column.MORE, it) }
                if (balance != null) put(Column.BALANCE, balance)
                put(only, amounts[0])
                if (credit != null) put(Column.CREDIT, credit)
            }
        }

        private fun kindOf(text: String): Kind? = when (plain(text)) {
            in EXPENSE_WORDS -> Kind.EXPENSE
            in INCOME_WORDS -> Kind.INCOME
            else -> null
        }

        private fun dateParts(text: String): List<String>? =
            DATE.find(text)?.groupValues?.drop(1)?.filter { it.isNotEmpty() }?.takeIf { it.size == 3 }
                ?: if (text.any(Char::isLetter)) namedDate(plain(text)) else null

        /** "15 Feb 2026" or "févr. 15, 2026", as year, month and day. */
        private fun namedDate(text: String): List<String>? {
            val g = NAMED_DATE.find(text)?.groupValues ?: return null
            val (day, name, year) = if (g[1].isNotEmpty()) Triple(g[1], g[2], g[3]) else Triple(g[5], g[4], g[6])
            val month = MONTHS.firstOrNull { name.startsWith(it.first) }?.second ?: return null
            return listOf(if (year.length == 2) "20$year" else year, month.toString(), day)
        }

        private fun isDate(text: String): Boolean = dateParts(text)?.let { toDate(it, DateOrder.DAY_FIRST) ?: toDate(it, DateOrder.MONTH_FIRST) } != null

        private fun toDate(parts: List<String>, order: DateOrder): LocalDate? {
            val n = parts.map { it.toInt() }
            val (year, month, day) = when {
                parts[0].length == 4 -> Triple(n[0], n[1], n[2])
                order == DateOrder.DAY_FIRST -> Triple(n[2], n[1], n[0])
                else -> Triple(n[2], n[0], n[1])
            }
            return runCatching { LocalDate(if (year < 100) 2000 + year else year, month, day) }.getOrNull()?.takeIf { it.year in 1970..2100 }
        }

        /** Lower case and without accents, to compare names. */
        fun plain(text: String): String = buildString {
            text.trim().trim('\uFEFF').lowercase().forEach { c ->
                val i = if (c < '\u0080') -1 else ACCENTED.indexOf(c)
                append(if (i >= 0) PLAIN[i] else if (c == '\u00A0') ' ' else c)
            }
        }

        private const val ACCENTED = "àâäáãéèêëíìîïóòôöõúùûüçñ"
        private const val PLAIN = "aaaaaeeeeiiiiooooouuuucn"

        /** Fields may be quoted, with doubled quotes and line breaks inside. Empty lines are left out. */
        private fun parse(text: String, separator: Char): List<List<String>> {
            val rows = mutableListOf<List<String>>()
            var row = mutableListOf<String>()
            val field = StringBuilder()
            var quoted = false
            var i = 0

            fun endRow() {
                row += field.toString()
                field.clear()
                if (row.any { it.isNotBlank() }) rows += row
                row = mutableListOf()
            }
            while (i < text.length) {
                val c = text[i]
                when {
                    quoted && c == '"' && text.getOrNull(i + 1) == '"' -> { field.append('"'); i++ }
                    c == '"' && (quoted || field.isBlank()) -> { quoted = !quoted; if (quoted) field.clear() }
                    quoted -> field.append(c)
                    c == separator -> { row += field.toString(); field.clear() }
                    c == '\n' -> endRow()
                    c != '\r' -> field.append(c)
                }
                i++
            }
            endRow()
            return rows
        }
    }
}
