package app.expenser.domain

import app.expenser.domain.PdfStatement.Day
import kotlinx.datetime.LocalDate

/** An amount in a line, made of the words from [from] until [to]. [right] is where its last digit ends. */
internal class PdfAmount(private val value: Long, private val mark: Mark, val x: Double, val right: Double, val from: Int, val to: Int) {
    enum class Mark { NONE, PLUS, MINUS, CREDIT, DEBIT }

    val isMarked get() = mark != Mark.NONE && mark != Mark.PLUS
    val isPlus get() = mark == Mark.PLUS
    val isMinus get() = mark == Mark.MINUS
    val size get() = value

    /** The same place, with [more] added to it. */
    fun plus(more: Long) = PdfAmount(value + more, mark, x, right, from, to)

    /** On a card, a credit is less to pay. In an account, it is more money. */
    fun cents(isCard: Boolean): Long = when (mark) {
        Mark.NONE, Mark.PLUS -> value
        Mark.MINUS -> -value
        Mark.CREDIT -> if (isCard) -value else value
        Mark.DEBIT -> if (isCard) value else -value
    }
}

/** Finds dates and amounts, in English and in French. */
internal object PdfWords {
    private val MONTHS = listOf(
        listOf("jan", "january", "janv", "janvier"), listOf("feb", "february", "fev", "fevr", "fevrier"), listOf("mar", "march", "mars"), listOf("apr", "april", "avr", "avril"),
        listOf("may", "mai"), listOf("jun", "june", "juin"), listOf("jul", "july", "juil", "juill", "juillet"), listOf("aug", "august", "aou", "aout"),
        listOf("sep", "sept", "september", "septembre"), listOf("oct", "october", "octobre"), listOf("nov", "november", "novembre"), listOf("dec", "december", "decembre"),
    ).flatMapIndexed { i, names -> names.map { it to i + 1 } }.toMap()
    private val MONTH = MONTHS.keys.sortedByDescending { it.length }.joinToString("|", "(", ")(?![a-z])")
    private const val YEAR = "((?:19|20)\\d\\d)(?!\\d)"

    /** "Oct 9", "OCT09", "Oct. 9, 2026", "OCT 09/26". */
    private val MONTH_FIRST = Regex("$MONTH[. ]*(\\d{1,2})(?:st|nd|rd|th)?(?!\\d)(?:,? *$YEAR|/(\\d{2})(?!\\d))?")
    /** "9 oct", "1er oct. 2026", "09-Oct-2026", "09-OCT-26". With a space, two digits are only a year at the end or before another date. */
    private val DAY_FIRST = Regex("(\\d{1,2})(?:er)?[ ./-]*$MONTH\\.?(?:[, -]*$YEAR|[-/]?(\\d{2})(?![\\d.,:/])|[ ](\\d{2})(?=$| *-| (?:to|au|a) ))?")
    private val ISO = Regex("$YEAR[-/. ](\\d{1,2})[-/. ](\\d{1,2})(?!\\d)")
    /** "2026-OCT-09". */
    private val ISO_NAMED = Regex("$YEAR[-/. ]?$MONTH[-/. ]?(\\d{1,2})(?!\\d)")
    /** "10/09", "10/09/2026", "10-09-26". */
    private val NUMBERS = Regex("(\\d{1,2})([-/])(\\d{1,2})(?:\\2($YEAR|\\d{2}))?(?![\\d/%])(?!-(?!\\d{1,2}/\\d{1,2}/))")
    /** "28 12": only where nothing else is a date. With a year it is always one. */
    private val SPACED = Regex("(\\d{2}) (\\d{2})(?: $YEAR)?(?!\\d)")

    /** The date that begins at [from], and where it ends. */
    fun date(text: String, from: Int = 0, isSpaced: Boolean = false): Pair<Day, Int>? {
        fun year(text: String) = text.toIntOrNull()?.let { if (it < 100) 2000 + it else it }
        fun MatchResult.g(i: Int) = groupValues[i]
        val c = text.getOrNull(from) ?: return null
        val (day, match) = if (c.isLetter()) MONTH_FIRST.matchAt(text, from)?.let { Day(it.g(2).toInt(), MONTHS.getValue(it.g(1)), year(it.g(3) + it.g(4)), 'm') to it } ?: return null
        else if (!c.isDigit()) return null
        else DAY_FIRST.matchAt(text, from)?.let { Day(it.g(1).toInt(), MONTHS.getValue(it.g(2)), year(it.g(3) + it.g(4) + it.g(5)), 'd') to it }
            ?: ISO.matchAt(text, from)?.let { Day(it.g(3).toInt(), it.g(2).toInt(), year(it.g(1)), 'i') to it }
            ?: ISO_NAMED.matchAt(text, from)?.let { Day(it.g(3).toInt(), MONTHS.getValue(it.g(2)), year(it.g(1)), 'i') to it }
            ?: NUMBERS.matchAt(text, from)?.let { Day(it.g(1).toInt(), it.g(3).toInt(), year(it.g(4)), it.g(2)[0]) to it }
            ?: SPACED.matchAt(text, from)?.takeIf { isSpaced || it.g(3).isNotEmpty() }?.let { Day(it.g(1).toInt(), it.g(2).toInt(), year(it.g(3)), ' ') to it }
            ?: return null
        val isPossible = if (day.isNamed) day.first in 1..31 && day.second in 1..12 else minOf(day.first, day.second) in 1..12 && maxOf(day.first, day.second) <= 31
        return if (isPossible) day to match.range.last + 1 else null
    }

    // "fromjan10tofeb10": some statements have no spaces.
    private val GLUED = listOf("from", "to", "du", "au")

    /** All dates in [text], with where they begin and end. */
    fun dates(text: String): List<Triple<Day, Int, Int>> {
        val out = ArrayList<Triple<Day, Int, Int>>()
        var at = 0
        while (at < text.length) {
            val found = if (at == 0 || !text[at - 1].isLetterOrDigit() || GLUED.any { text.startsWith(it, at - it.length) }) date(text, at) else null
            if (found != null) out += Triple(found.first, at, found.second)
            at = found?.second ?: (at + 1)
        }
        return out
    }

    fun toDate(day: Day, dayFirst: Boolean): LocalDate? =
        listOf(dayFirst, !dayFirst).firstNotNullOfOrNull { PdfStatement.Period(null, null).date(day, it) }

    fun month(name: String): Int? = MONTHS[name]

    /** With cents, always: "1,234.56", "$12.00", "-$5.00", "5.00-", "5.00 CR", "(5.00)", ".15", and in French "1 234,56 $". */
    private val AMOUNT = Regex("=? ?([(+-]?) ?(?:cad|ca)? ?\\$? ?([+-]?) ?(\\d{1,3}(?:([, .'])\\d{3})(?:\\4\\d{3})*|\\d+)?([.,])(\\d{2}) ?\\$? ?(?:cad)? ?([-+)]|cr|ct|dr|dt|od|dc)?\\**")
    private val DASHES = charArrayOf('\u2212', '\u2013', '\u2014', '\u2010', '\u2011')
    private const val MAX_PARTS = 6

    /** Lower case, no accents, one kind of dash. */
    fun plain(text: String): String = CsvFile.plain("|$text").drop(1).map { if (it in DASHES) '-' else if (it == '\u2019') '\'' else if (it.isWhitespace()) ' ' else it }.joinToString("")

    /** The amounts in a line. In French, and next to signs, one amount can be several words. */
    fun amounts(words: List<PdfTextWord>): List<PdfAmount> {
        val texts = words.map { plain(it.text) }
        val out = ArrayList<PdfAmount>()
        var i = 0
        while (i < words.size) {
            val found = if (texts[i].none { it.isDigit() || it in "-+(=$." || it == 'c' }) null
            else (minOf(words.size, i + MAX_PARTS) downTo i + 1).firstNotNullOfOrNull { end -> amount(words, texts, i, end) }
            if (found == null) i++ else { out += found; i = found.to }
        }
        return out
    }

    private fun amount(words: List<PdfTextWord>, texts: List<String>, from: Int, to: Int): PdfAmount? {
        for (i in from + 1 until to) {
            val gap = words[i].x - words[i - 1].right
            // A sign can stand away from its amount, the groups of one number cannot.
            val isNumber = texts[i - 1].last().isDigit() && texts[i].first().isDigit()
            if (gap > (if (isNumber) 0.6 else 1.6) * words[i].size) return null
        }
        // "CR 20.00", with a sign that has its own place.
        val isCredit = to - from > 1 && texts[from] == "cr"
        val m = AMOUNT.matchEntire(texts.subList(if (isCredit) from + 1 else from, to).joinToString(" ")) ?: return null
        // A rate, not money.
        if (texts.getOrNull(to)?.startsWith("%") == true && words[to].x - words[to - 1].right < 1.5 * words[to].size) return null
        val (open, sign, whole, separator, decimal, cents, end) = m.destructured
        // "993.88 - 1250.00 + 973.02 = 716.90" is a sum, not a negative amount.
        val isSum = to - 1 > from && texts[to - 1] == "-" && to < words.size && (texts.drop(to).any { it == "=" } || texts[to].any { it.isDigit() } && words[to].x - words[to - 1].right < 1.6 * words[to].size)
        val digits = whole.filter { it.isDigit() }
        if (digits.length > 10 || separator == decimal) return null
        val mark = when {
            open == "-" || open == "(" || sign == "-" || end == "-" && !isSum -> PdfAmount.Mark.MINUS
            isCredit || end == "cr" || end == "ct" -> PdfAmount.Mark.CREDIT
            end == "dr" || end == "dt" || end == "od" || end == "dc" -> PdfAmount.Mark.DEBIT
            (open + sign).endsWith("+") -> PdfAmount.Mark.PLUS
            else -> PdfAmount.Mark.NONE
        }
        // Signs hang outside of the column.
        val last = (to - 1 downTo from).first { i -> words[i].text.any { it.isDigit() } }
        return PdfAmount(digits.ifEmpty { "0" }.toLong() * 100 + cents.toInt(), mark, words[from].x, words[last].endOf(words[last].text.indexOfLast { it.isDigit() }), from, to)
    }
}
