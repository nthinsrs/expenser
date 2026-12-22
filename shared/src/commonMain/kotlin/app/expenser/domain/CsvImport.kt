package app.expenser.domain

import kotlinx.datetime.LocalDate

/** One purchase or income read from a file. The amount is positive; [kind] says which way it went. */
data class ImportRow(
    val date: LocalDate,
    val cents: Long,
    val kind: Kind,
    val category: String,
    val subcategory: String,
    val description: String,
)

/** Rows that share a category, to choose together where they go. */
data class ImportGroup(val kind: Kind, val category: String, val subcategory: String)

val ImportRow.group: ImportGroup get() = ImportGroup(kind, category, subcategory)

/**
 * A CSV file from another app. The columns are found by their names, in English or French, and the separator,
 * the encoding, the decimal sign and the order of day and month from what is in the file.
 */
class CsvFile private constructor(private val lines: List<List<String>>, private val columns: Map<Column, Int>) {

    private enum class Column(vararg val names: String) {
        DATE("date", "transaction date", "date de transaction", "posting date", "date de la transaction"),
        // An app with several currencies writes the amount in the main one as well.
        CONVERTED("converted amount", "montant converti"),
        AMOUNT("amount", "montant", "somme", "value", "valeur", "cad$", "amount (cad)", "montant (cad)"),
        DEBIT("debit", "withdrawal", "withdrawals", "retrait", "retraits"),
        CREDIT("credit", "deposit", "deposits", "depot", "depots"),
        KIND("kind", "type", "income/expense", "transaction type", "type de transaction"),
        CATEGORY("category", "categorie", "category name"),
        SUBCATEGORY("subcategory", "sub-category", "sub category", "sous-categorie", "sous categorie"),
        DESCRIPTION("description", "note", "notes", "memo", "libelle", "details", "payee", "comment", "commentaire", "title", "titre", "name", "nom"),
    }

    private enum class DateOrder { YEAR_FIRST, DAY_FIRST, MONTH_FIRST }

    private fun cell(line: List<String>, column: Column): String = columns[column]?.let(line::getOrNull)?.trim().orEmpty()

    /** True when nothing in the file tells whether the day or the month comes first. */
    val isDateUnclear: Boolean

    private val dayFirst: Boolean
    private val decimal: Char?

    init {
        val pairs = lines.mapNotNull { dateParts(cell(it, Column.DATE)) }.filter { it[0].length <= 2 }.map { it[0].toInt() to it[1].toInt() }
        val dayFirstSure = pairs.any { it.first > 12 }
        isDateUnclear = pairs.isNotEmpty() && !dayFirstSure && pairs.none { it.second > 12 }
        dayFirst = dayFirstSure || isDateUnclear
        val amounts = lines.flatMap { line -> MONEY.map { cell(line, it) } }
        // A sign followed by one or two digits at the end can only be the decimal sign.
        decimal = listOf('.', ',').firstOrNull { sign -> amounts.any { Regex("\\$sign\\d{1,2}\\D*$").containsMatchIn(it) } }
    }

    /** [dayFirst] is only looked at when [isDateUnclear]. Lines without a usable date or amount are left out. */
    fun rows(dayFirst: Boolean = true): List<ImportRow> {
        val order = if (if (isDateUnclear) dayFirst else this.dayFirst) DateOrder.DAY_FIRST else DateOrder.MONTH_FIRST
        val signed = lines.map { line -> line to signedCents(line) }
        // A file with one column of amounts, and neither a kind nor a minus sign, is a list of expenses.
        val onlyExpenses = Column.KIND !in columns && Column.CREDIT !in columns && signed.none { (_, cents) -> cents != null && cents < 0 }
        return signed.mapNotNull { (line, cents) ->
            val date = dateParts(cell(line, Column.DATE))?.let { toDate(it, order) }
            if (cents == null || cents == 0L || date == null) return@mapNotNull null
            val kind = kindOf(cell(line, Column.KIND)) ?: if (cents < 0 || onlyExpenses) Kind.EXPENSE else Kind.INCOME
            ImportRow(
                date, if (cents < 0) -cents else cents, kind,
                category = cell(line, Column.CATEGORY).take(MAX_NAME),
                subcategory = cell(line, Column.SUBCATEGORY).take(MAX_NAME),
                description = cell(line, Column.DESCRIPTION).replace(GUARD, "").take(MAX_DESCRIPTION),
            )
        }
    }

    val lineCount: Int get() = lines.size

    private fun signedCents(line: List<String>): Long? {
        cell(line, Column.CONVERTED).let { if (it.isNotEmpty()) return cents(it) }
        if (Column.AMOUNT in columns) return cents(cell(line, Column.AMOUNT))
        val out = cents(cell(line, Column.DEBIT))
        val back = cents(cell(line, Column.CREDIT))
        if (out == null && back == null) return null
        return kotlin.math.abs(back ?: 0) - kotlin.math.abs(out ?: 0)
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

    private fun toDate(parts: List<String>, order: DateOrder): LocalDate? {
        val n = parts.map { it.toInt() }
        val (year, month, day) = when {
            parts[0].length == 4 -> Triple(n[0], n[1], n[2])
            order == DateOrder.DAY_FIRST -> Triple(n[2], n[1], n[0])
            else -> Triple(n[2], n[0], n[1])
        }
        return runCatching { LocalDate(if (year < 100) 2000 + year else year, month, day) }.getOrNull()?.takeIf { it.year in 1970..2100 }
    }

    companion object {
        const val MAX_BYTES = 20 * 1024 * 1024
        private const val MAX_NAME = 40
        private const val MAX_DESCRIPTION = 200
        private val MONEY = listOf(Column.CONVERTED, Column.AMOUNT, Column.DEBIT, Column.CREDIT)
        private val DATE = Regex("^(\\d{4})[-/.](\\d{1,2})[-/.](\\d{1,2})|^(\\d{1,2})[-/.](\\d{1,2})[-/.](\\d{4}|\\d{2})|^(\\d{4})(\\d{2})(\\d{2})(?!\\d)")
        /** Our own export puts an apostrophe before what a spreadsheet would take for a formula. */
        private val GUARD = Regex("^'(?=[=+\\-@])")
        private val EXPENSE_WORDS = setOf("expense", "expenses", "depense", "depenses", "debit", "withdrawal", "retrait")
        private val INCOME_WORDS = setOf("income", "revenu", "revenus", "credit", "deposit", "depot")

        /** Null when this is not a table with at least a date and an amount. */
        fun read(bytes: ByteArray): CsvFile? {
            if (bytes.size > MAX_BYTES) return null
            val text = decode(bytes)
            // The first line that names the columns; some files begin with a title or an account number.
            val separators = listOf(',', ';', '\t')
            separators.forEach { separator ->
                val table = parse(text, separator)
                table.take(20).forEachIndexed { i, header ->
                    val columns = columnsOf(header)
                    val hasAmount = MONEY.any { it in columns }
                    if (Column.DATE in columns && hasAmount) return CsvFile(table.drop(i + 1), columns).takeIf { it.rows().isNotEmpty() }
                }
            }
            return null
        }

        private fun columnsOf(header: List<String>): Map<Column, Int> {
            val names = header.map(::plain)
            return Column.entries.mapNotNull { column ->
                // In the order of the known names, so that "description" wins over "name".
                column.names.firstNotNullOfOrNull { name -> names.indexOf(name).takeIf { it >= 0 } }?.let { column to it }
            }.toMap()
        }

        private fun kindOf(text: String): Kind? = when (plain(text)) {
            in EXPENSE_WORDS -> Kind.EXPENSE
            in INCOME_WORDS -> Kind.INCOME
            else -> null
        }

        private fun dateParts(text: String): List<String>? =
            DATE.find(text)?.groupValues?.drop(1)?.filter { it.isNotEmpty() }?.takeIf { it.size == 3 }

        /** Lower case and without accents, to compare names. */
        fun plain(text: String): String = buildString {
            text.trim().trim('\uFEFF').lowercase().forEach { c ->
                val i = ACCENTED.indexOf(c)
                append(if (i >= 0) PLAIN[i] else if (c == '\u00A0') ' ' else c)
            }
        }

        private const val ACCENTED = "àâäáãéèêëíìîïóòôöõúùûüçñ"
        private const val PLAIN = "aaaaaeeeeiiiiooooouuuucn"

        /** UTF-8 or UTF-16 by its mark, UTF-8 when it is valid, or else the usual encoding of Windows. */
        private fun decode(bytes: ByteArray): String {
            fun mark(vararg b: Int) = bytes.size >= b.size && b.indices.all { bytes[it].toInt() and 0xFF == b[it] }
            if (mark(0xEF, 0xBB, 0xBF)) return bytes.decodeToString(3)
            if (mark(0xFF, 0xFE) || mark(0xFE, 0xFF)) {
                val low = if (mark(0xFF, 0xFE)) 0 else 1
                return CharArray(bytes.size / 2 - 1) { i ->
                    val at = 2 + i * 2
                    (((bytes[at + 1 - low].toInt() and 0xFF) shl 8) or (bytes[at + low].toInt() and 0xFF)).toChar()
                }.concatToString()
            }
            return try {
                bytes.decodeToString(throwOnInvalidSequence = true)
            } catch (_: CharacterCodingException) {
                CharArray(bytes.size) { i ->
                    val b = bytes[i].toInt() and 0xFF
                    if (b in 0x80..0x9F) WINDOWS[b - 0x80] else b.toChar()
                }.concatToString()
            }
        }

        private const val WINDOWS = "€\uFFFD‚ƒ„…†‡ˆ‰Š‹Œ\uFFFDŽ\uFFFD\uFFFD‘’“”•–—˜™š›œ\uFFFDžŸ"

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

/** Where each group of imported rows goes. */
object ImportPlan {
    /** What other apps call the starter categories. */
    private val known = mapOf(
        "groceries" to listOf("grocery", "food", "nourriture", "alimentation", "epicerie", "courses", "supermarket", "supermarche"),
        "restaurants" to listOf("restaurant", "eating out", "dining", "dining out", "restos", "sorties au restaurant"),
        "coffee" to listOf("cafe", "cafes", "coffee"),
        "transport" to listOf("transportation", "transports", "car", "voiture", "auto", "taxi"),
        "fuel" to listOf("gas", "gasoline", "essence", "carburant"),
        "transit" to listOf("bus", "metro", "public transport", "transport en commun"),
        "housing" to listOf("house", "home", "rent", "maison", "logement", "loyer"),
        "utilities" to listOf("bills", "factures", "communications", "phone", "telephone", "electricity", "electricite"),
        "health" to listOf("medical", "pharmacy", "sante", "pharmacie", "soins"),
        "entertainment" to listOf("fun", "leisure", "loisirs", "divertissement", "divertissements"),
        "shopping" to listOf("clothes", "clothing", "vetements", "achats", "magasinage"),
        "subscriptions" to listOf("subscription", "abonnement", "abonnements"),
        "other" to listOf("others", "misc", "miscellaneous", "autre", "autres", "divers", ""),
        "pay" to listOf("salary", "salaire", "paie", "wages", "paycheck"),
        "other_income" to listOf("other", "others", "income", "deposits", "deposit", "autre", "autres", "revenu", "revenus", "depot", "depots", ""),
    ).mapKeys { Seed.idFor(it.key) }

    /** The category that [group] most likely means, or null to make a new one. */
    fun match(group: ImportGroup, categories: List<Category>, nameOf: (Category) -> String): Category? {
        val open = categories.filter { it.kind == group.kind && !it.archived }
        val name = CsvFile.plain(group.category)
        val sub = CsvFile.plain(group.subcategory)
        val top = open.filter { CsvFile.plain(nameOf(it)) == name }.minByOrNull { if (it.parentId == null) 0 else 1 }
            ?: open.firstOrNull { name in known[it.id].orEmpty() }
        if (sub.isEmpty() || sub == name) return top
        return open.firstOrNull { it.parentId != null && it.parentId == top?.id && (CsvFile.plain(nameOf(it)) == sub || sub in known[it.id].orEmpty()) }
    }

    class Result(val newCategories: List<Category>, val entries: List<Entry>)

    /**
     * Makes the entries. Groups without a category in [targets] get a new one. The ids come from what is in the file,
     * so importing it again adds nothing twice.
     */
    fun build(rows: List<ImportRow>, targets: Map<ImportGroup, String>, categories: List<Category>, colours: List<Long>, nameOf: (Category) -> String): Result {
        val created = LinkedHashMap<String, Category>()

        fun create(kind: Kind, name: String, parent: Category?): Category {
            val id = Uuid5.from(NAMESPACE, "category|${kind.dbValue}|${parent?.id.orEmpty()}|${CsvFile.plain(name)}")
            return created.getOrPut(id) {
                val siblings = categories.count { it.kind == kind && it.parentId == parent?.id } + created.values.count { it.kind == kind && it.parentId == parent?.id }
                Category(id, name, parent?.id, kind, parent?.colour ?: colours[siblings % colours.size], "label", siblings)
            }
        }

        fun categoryFor(group: ImportGroup): String = targets[group] ?: run {
            val name = group.category.ifBlank { "?" }
            if (group.subcategory.isBlank()) return@run create(group.kind, name, null).id
            val parent = match(group.copy(subcategory = ""), categories, nameOf)?.takeIf { it.parentId == null } ?: create(group.kind, name, null)
            create(group.kind, group.subcategory, parent).id
        }

        val seen = HashMap<String, Int>()
        val entries = rows.map { r ->
            val content = listOf(r.date, r.kind.dbValue, r.cents, r.category, r.subcategory, r.description).joinToString("|")
            // Two coffees on the same day are two entries.
            val nth = (seen[content] ?: 0) + 1
            seen[content] = nth
            Entry(Uuid5.from(NAMESPACE, "$content|$nth"), r.cents, r.kind, categoryFor(r.group), r.description, r.date)
        }
        return Result(created.values.toList(), entries)
    }

    private const val NAMESPACE = "6f1c1f0e-6a55-4d0c-9d52-6c1f0c2f4b7a"
}
