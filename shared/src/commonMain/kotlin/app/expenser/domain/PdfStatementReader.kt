package app.expenser.domain

import app.expenser.domain.PdfStatement.Day
import app.expenser.domain.PdfStatement.Found
import app.expenser.domain.PdfStatement.Period
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Finds the transactions in the lines of a statement, whatever the bank. There is more than one way to read a page, so it
 * tries several and takes the one that fits the balances.
 */
internal class PdfStatementReader(private val lines: List<PdfLine>) {
    private enum class Role { OUT, IN, AMOUNT, BALANCE, PAYMENT, INTEREST, OTHER }

    /** How to look at the lines. The plain way is the likely one. */
    private data class Way(
        /** The date does not stand before the text. */
        val isDateLater: Boolean = false,
        /** Takes amounts on a new page, at the left edge, or beside a date without a text. */
        val isWide: Boolean = false,
        /** "28 12" is a date. */
        val isSpaced: Boolean = false,
        /** Takes tables that look different from most. */
        val isAnyTable: Boolean = false,
        /** Leaves out what is dated after the statement. */
        val isUntilEnd: Boolean = false,
        /** Where several columns have amounts, takes the first one and not the last. */
        val isFirstAmount: Boolean = false,
    ) {
        val steps get() = listOf(isDateLater, isWide, isSpaced, isAnyTable, isUntilEnd, isFirstAmount).count { it }
    }

    /** A text of a line that stands apart. [from] is its first word in the line. */
    private inner class Cell(val words: List<PdfTextWord>, val from: Int) {
        val x get() = words.first().x
        val right get() = words.last().right
        val text = PdfWords.plain(words.joinToString(" ") { it.text })
        val role: Role? by lazy { roleOf(text) }
        val isLabel: Boolean by lazy { text.length <= 48 && LABEL.containsMatchIn(text) }
        /** Whether it says something, other than a date or an amount. */
        val isText: Boolean by lazy { text.replace(MONEY_WORDS, "").let { t -> PdfWords.dates(t).asReversed().fold(t) { all, (_, from, to) -> all.removeRange(from, to) } }.any(Char::isLetter) }
    }

    /** The lines of a page below one heading. Without a [heading], it goes on with the columns of the block before. */
    private class Block(val heading: IntRange?, val lines: IntRange, val isBalances: Boolean)

    /** Amounts under each other: their last digits end at the same place, or nearly. */
    private class Column(var left: Double, val first: Double, var right: Double, var role: Role? = null) {
        operator fun contains(x: Double) = x in first - SAME_COLUMN..right + SAME_COLUMN
    }

    /** [isOdd] when its heading says nothing about money: likely a list of something else. */
    private class Table(val block: Block, val columns: List<Column>, val roles: Set<Role>, val isOdd: Boolean = false)

    /** The date of a line, when it was posted, and what is left of the line. */
    private class Start(val day: Day, val posted: Day?, val words: List<PdfTextWord>, val x: Double)

    private class Item(val line: Int, val x: Double, val day: Day, val posted: Day?, val words: MutableList<String>, var amount: PdfAmount?, var role: Role?, var balance: PdfAmount?, val section: Section?) {
        /** The amount can stand on a line below the date. */
        var last = line
        val size get() = amount!!.size
        val text get() = words.joinToString(" ")
    }

    /** What a title above the lines says about them. */
    private class Section(val line: Int, val role: Role, val isPayment: Boolean)

    /** An amount next to, or below, a text like "Previous balance". */
    private class Mark(val line: Int, val x: Double, val amount: PdfAmount) {
        val cents get() = amount.cents(false)
        /** What stands at the left or the right of a transaction is something else. */
        fun isPartOf(items: List<Item>) = items.any { line in it.line..it.last && amount.right > it.x && x < it.amount!!.right }
    }

    /** [cost] is how far this is from the likely way to read it, and [odd] how many lines say something else than what they were taken for. */
    private class Try(val statement: PdfStatement, val count: Int, val cost: Int, val isExpense: List<Boolean>, private val oddOnes: () -> Int) {
        val odd by lazy(oddOnes)
        val isAllIncome get() = isExpense.size > 1 && isExpense.count { it } * 3 < isExpense.size
    }

    private enum class Type { ACCOUNT, CARD, LOAN }

    private val plain = lines.map { PdfWords.plain(it.text) }
    private val amounts = lines.map { PdfWords.amounts(it.words) }
    private val cells = lines.map(::cellsOf)
    /** 25-12-31: only when the first number hardly changes and the last one does. */
    private val isYearFirst = plain.mapNotNull { YEAR_FIRST.find(it)?.groupValues }.let { all ->
        val years = all.map { it[1].toInt() }.toSet()
        all.size > 1 && years.size <= 2 && years.all { it in 15..60 } && all.map { it[2] }.toSet().size > years.size
    }
    /** Without the amounts in the middle of a sentence. */
    private val money = lines.mapIndexed { i, line -> amounts[i].filter { !isInSentence(line.words, it) } }
    private val blocks = blocks()
    private val inHeading = blocks.flatMap { it.heading ?: IntRange.EMPTY }.toSet()

    /** What the statement says about the order of day and month. True is the day first. */
    private val hint: Boolean? = plain.firstNotNullOfOrNull { t -> if (DAY_MONTH.containsMatchIn(t)) true else if (MONTH_DAY.containsMatchIn(t)) false else null }
        ?: inHeading.firstNotNullOfOrNull { i -> if (D_M.containsMatchIn(plain[i])) true else null }

    private val isPostedFirst: Boolean = inHeading.any { i ->
        val posted = cells[i].indexOfFirst { POSTED.containsMatchIn(it.text) }
        posted >= 0 && cells[i].indexOfFirst { MADE.containsMatchIn(it.text) && !POSTED.containsMatchIn(it.text) } > posted
    }

    /** Whether most lines have a second date, of the day they were posted. */
    private val hasTwoDates: Boolean by lazy {
        val rests = lines.indices.filter { amounts[it].isNotEmpty() }.mapNotNull { i -> dateAt(lines[i].words, 0, Way()) }
        rests.count { (day, rest) -> dateAt(rest, 0, Way())?.first?.style == day.style } * 2 > rests.size
    }

    private val isFrench = plain.count { FRENCH.containsMatchIn(it) } > plain.count { ENGLISH.containsMatchIn(it) }
    /** The kinds that this can be, the likely one first, with how many lines must say otherwise to take the other one. */
    private val types: List<Pair<Type, Int>>
    /** Whether a debt is mentioned at all. */
    private val isDebtPossible = plain.any { LOAN.containsMatchIn(it) || CARD.containsMatchIn(it) }
    private var type = Type.ACCOUNT
    private val isCard get() = type == Type.CARD
    /** The balances are what is owed. */
    private val isLoan get() = type != Type.ACCOUNT

    /** "A fee of 5.00 is waived": letters right before it and right behind it. */
    private fun isInSentence(words: List<PdfTextWord>, amount: PdfAmount): Boolean {
        val (before, after) = (words.getOrNull(amount.from - 1) ?: return false) to (words.getOrNull(amount.to) ?: return false)
        fun isWord(word: PdfTextWord) = word.text.any { it.isLowerCase() } && word.text.none { it.isDigit() }
        return isWord(before) && isWord(after) && words[amount.from].x - before.right < SPACE * before.size && after.x - words[amount.to - 1].right < SPACE * after.size
    }

    // "Mar 1 balance" and "Mar 31 balance".
    private val dated = marks(DATED)
    private val opening = marks(OPENING) + dated.take(1)
    private val closing = marks(CLOSING, except = OPENING) + dated.drop(1).takeLast(1)
    private val totalsOut = marks(TOTAL_OUT, isBelow = false)
    private val totalsIn = marks(TOTAL_IN, isBelow = false)
    private val inMarks = (opening + closing).map { it.line }.toSet()
    private val period = periodOf()
    /** Of the account, not of a purchase abroad. */
    private val currency: String? = lines.indices.takeWhile { amounts[it].isEmpty() || PdfWords.date(plain[it]) == null }.any { i ->
        val text = plain[i]
        if (i in inHeading) "cad" !in text && cells[i].any { US_DOLLARS.containsMatchIn(it.text) && it.role != null && it.role != Role.OTHER }
        else text.length <= 80 && US_DOLLARS.containsMatchIn(text) && ACCOUNT.containsMatchIn(text) && !ABROAD.containsMatchIn(text)
    }.let { if (it) "USD" else null }

    init { types = types() }

    /**
     * With one column of amounts, the balances of a card are as right as those of an account when all is read the other way
     * around. So this goes by titles and by labels with a value, not by a transaction or an offer that mentions a debt.
     */
    private fun types(): List<Pair<Type, Int>> {
        val starts = lines.indices.map { i -> if (i in inHeading || amounts[i].isEmpty()) null else startOf(lines[i].words, Way())?.takeIf(::hasText) }
        val dated = starts.indices.filter { starts[it] != null }
        val texts = dated.map { starts[it]!!.words.first().x }.distinct()
        fun isTransaction(i: Int, cell: Cell): Boolean {
            val start = starts[i]
            if (start != null && cell.x >= start.x - 2 && cell.x < amounts[i].first().x) return true
            return dated.isNotEmpty() && i in dated.first()..dated.last() + 3 && texts.any { abs(it - cell.x) <= 6 }
        }
        val labels = lines.indices.flatMap { i -> cells[i].filter { !isTransaction(i, it) }.map { i to it } }
        fun isShort(cell: Cell) = cell.text.length <= 48 && !OFFER.containsMatchIn(cell.text.replace(RATE, ""))
        fun isTitle(i: Int, cell: Cell) = amounts[i].isEmpty() || RATE.containsMatchIn(cell.text)
        val first = dated.firstOrNull() ?: lines.size
        // With an amount, or with a date.
        val valued = marks(CARD).map { it.line to it.x }.toSet()
        fun hasValue(i: Int, cell: Cell) = i to cell.x in valued || isShort(cell) && (datesIn(plain[i]).isNotEmpty() || (i + 1..minOf(i + 2, lines.lastIndex)).any { n -> lines[n].page == lines[i].page && starts[n] == null && datesIn(plain[n]).isNotEmpty() })
        // "Minimum" with "payment" on the next line.
        fun isWrapped(i: Int, cell: Cell) = i > 0 && lines[i - 1].page == lines[i].page && cells[i - 1].any { WRAPPED.containsMatchIn(it.text) && !CARD.containsMatchIn(it.text) && it.x < cell.right && it.right > cell.x && CARD.containsMatchIn("${it.text} ${cell.text}") }

        val marks = labels.filter { (i, c) -> CARD.containsMatchIn(c.text) && !OVERDRAFT.containsMatchIn(c.text) && hasValue(i, c) || isWrapped(i, c) }.map { it.second }
        val loans = labels.filter { (i, c) -> LOAN.containsMatchIn(c.text) && isShort(c) && i < first }
        val isCard = marks.isNotEmpty() || plain.any { Merchant.isCardPayment(it) }
        val isLoan = loans.isNotEmpty()
        // "Payments from chequing account 0001" is on a card.
        val names = labels.filter { (i, c) -> i < first && isShort(c) && !PAID_FROM.containsMatchIn(c.text) }.map { it.second.text.replace(RATE, "") }
        val account = when {
            names.any { ACCOUNT_NAME.containsMatchIn(it) } -> NAMED
            labels.any { (_, c) -> isShort(c) && (OVERDRAFT.containsMatchIn(c.text) || ACCOUNT_LISTS.containsMatchIn(c.text)) } -> LIKELY
            names.any { ANY_ACCOUNT.containsMatchIn(it) } || cells.any { line -> line.any { OPENED.containsMatchIn(it.text) } } -> HINT
            else -> 0
        }
        val isNamed = blocks.any { b -> b.heading?.any { i -> cells[i].any { ACCOUNT_HEADING.containsMatchIn(it.text) } } == true }
        val headings = blocks.mapNotNull { it.heading }.map { heading -> heading.flatMap { cells[it] } }
        val hasBrand = labels.any { (i, c) -> i < first && isTitle(i, c) && isShort(c) && BRAND.containsMatchIn(c.text) } ||
            headings.any { n -> n.any { POSTED.containsMatchIn(it.text) } && n.any { MADE.containsMatchIn(it.text) } && n.count { it.role == Role.AMOUNT } == 1 && n.none { it.role == Role.BALANCE } }
        if (isNamed) return listOf((if (isLoan) Type.LOAN else Type.ACCOUNT) to 0)
        val debt = when {
            marks.any { !LIMIT.containsMatchIn(it.text) } || loans.any { (i, c) -> isTitle(i, c) } -> NAMED
            // "Payment received" is what a card says, and sometimes a business account.
            hasBrand || isCard && marks.isEmpty() -> LIKELY
            // An account can have a credit limit too.
            isCard || isLoan -> HINT
            else -> 0
        }
        val other = if (isLoan && !isCard) Type.LOAN else Type.CARD
        return when {
            debt == NAMED && account == 0 -> listOf(other to 0)
            account == NAMED && debt == 0 -> listOf(Type.ACCOUNT to 0)
            debt > account -> listOf(other to 0, Type.ACCOUNT to debt - account)
            else -> listOf(Type.ACCOUNT to 0, other to account - debt)
        }
    }

    fun read(): PdfStatement? {
        val tries = types.mapNotNull { (it, against) -> type = it; readAs()?.let { found -> found to against } }
        val (first, second) = (tries.firstOrNull() ?: return null) to (tries.getOrNull(1) ?: return tries.first().first.statement)
        if (first.first.isExpense == second.first.isExpense) return (if (second.first.statement.offBy == 0L && first.first.statement.offBy != 0L) second else first).first.statement
        fun odds(of: Pair<Try, Int>) = of.first.odd + of.second
        // What adds up, then what the titles and the lines say. A month with only income is rare.
        val order = compareBy<Pair<Try, Int>>({ it.first.statement.offBy != 0L }, ::odds, { it.second }, { it.first.isAllIncome })
        val (best, other) = if (order.compare(first, second) <= 0) first to second else second to first
        val isClear = best.first.statement.offBy == 0L && other.first.statement.offBy != 0L || odds(other) - odds(best) >= CLEAR
        return if (isClear) best.first.statement else best.first.statement.unsure()
    }

    private fun readAs(): Try? {
        val hasSpaced = plain.any { SPACED_DATE.containsMatchIn(it) }
        val both = listOf(false, true)
        val ways = both.flatMap { a -> both.flatMap { b -> both.flatMap { c -> both.flatMap { d -> both.flatMap { e -> both.map { f -> Way(a, b, c, d, e, f) } } } } } }
            .filter { hasSpaced || !it.isSpaced }.sortedBy { it.steps }
        val tries = ArrayList<Try>()
        val seen = HashSet<List<Any?>>()
        var best: Try? = null
        for (way in ways) {
            if (best != null && best.cost <= way.steps) break
            val found = read(way, seen) ?: continue
            if (found.statement.offBy == 0L && (best == null || found.cost < best.cost)) best = found
            tries += found
        }
        if (best != null) return best
        // Nothing adds up. The plainest way is the likely one, unless it misses most of the lines.
        val most = tries.maxOfOrNull { it.count } ?: return null
        return tries.first { it.count * 2 > most }
    }

    /** Null when nothing is found, or only the same as before: [seen]. */
    private fun read(way: Way, seen: MutableSet<List<Any?>>): Try? {
        val starts = if (way.isDateLater) startsLater(way) else lines.map { startOf(it.words, way) }
        val tables = tables(starts, way)
        if (tables.isEmpty()) return null
        val all = items(tables, starts, way)
        val numbers = all.filter { !it.day.isNamed }
        fun fits(dayFirst: Boolean) = numbers.count { item -> period.date(item.day, dayFirst)?.let(period::isInside) == true }
        val (asDay, asMonth) = fits(true) to fits(false)
        val isUnclear = hint == null && asDay == asMonth && numbers.any { it.day.first != it.day.second }
        val isDayFirst = if (asDay != asMonth) asDay > asMonth else hint ?: isProbablyDayFirst(numbers)

        val end = period.end.takeIf { way.isUntilEnd }
        val items = all.filter { item -> period.date(item.day, isDayFirst)?.let { period.has(it) && (end == null || it <= end) } == true }
        if (items.isEmpty() || !seen.add(items.flatMap { listOf(it.line, it.size, it.role, it.balance?.size, it.text) } + isDayFirst)) return null

        val first = readings(items, tables, isDayFirst)
        // The cheques of the month can stand in a list of their own at the end, once more.
        val once = if (first.off == 0L) null else items.dropLastWhile { it.balance == null }.takeIf { rest ->
            val left = rest.map { it.day.parts(true) to it.size }.toMutableList()
            rest.isNotEmpty() && rest.size < items.size && items.drop(rest.size).all { left.remove(it.day.parts(true) to it.size) }
        }
        val shorter = once?.let { readings(it, tables, isDayFirst) }?.takeIf { it.off == 0L }
            ?: if (first.off == null || first.off == 0L) null else withoutLast(items, tables).firstNotNullOfOrNull { rest -> readings(rest, tables, isDayFirst).takeIf { it.off == 0L } }
        return (shorter ?: first).let { result(it, items, tables, starts, isDayFirst, end, isUnclear, way) }
    }

    /** Without the last tables, when they have other columns than the ones before: plans, or payments to come. */
    private fun withoutLast(items: List<Item>, tables: List<Table>): List<List<Item>> {
        fun namesOf(t: Table) = t.block.heading!!.flatMap { i -> cells[i].map { it.text } }
        val headed = tables.filter { t -> t.block.heading != null && items.any { it.line in t.block.lines } }
        return (headed.lastIndex downTo maxOf(1, headed.size - 3)).takeWhile { n ->
            val table = headed[n]
            // The same columns only when it lists the same purchases once more.
            val (before, own) = items.filter { it.line < table.block.lines.first } to items.filter { it.line in table.block.lines }
            Role.BALANCE !in table.roles && !isAccountOf(table.block) &&
                (headed.take(n).none { namesOf(it) == namesOf(table) } || own.all { o -> before.any { it.size == o.size && it.day.parts(true) == o.day.parts(true) } })
        }.map { n -> items.takeWhile { it.line < headed[n].block.lines.first } }.filter { it.isNotEmpty() }
    }

    /** One way to tell spending from income in [items]. */
    private class Reading(val items: List<Item>, val check: Check, val isExpense: List<Boolean>, val off: Long?, val isLikely: Boolean)

    private fun readings(items: List<Item>, tables: List<Table>, isDayFirst: Boolean): Reading {
        val check = Check(items, tables, isDayFirst)
        val readings = check.readings()
        val checked = readings.map { it to check.offBy(it) }
        val (isExpense, off) = checked.firstOrNull { it.second == 0L } ?: checked.first()
        return Reading(items, check, isExpense, off, isExpense == readings.first())
    }

    private fun result(reading: Reading, all: List<Item>, tables: List<Table>, starts: List<Start?>, isDayFirst: Boolean, end: LocalDate?, isUnclear: Boolean, way: Way): Try {
        val items = reading.items
        val isExpense = reading.isExpense
        val found = reading.off
        // A line with a date and an amount that is not in the list can be what is missing.
        val lost = if (found == 0L) lost(all, tables, starts, isDayFirst, end) else 0L
        val off = if (lost != 0L) lost else found
        // Letters for the kind of transaction, in a column of their own.
        val hasCode = plain.any { HAS_CODE.containsMatchIn(it) }
        val list = items.mapIndexed { i, item ->
            val text = item.words.joinToString(Merchant.GAP).let { if (hasCode) it.replace(CODE, "") else it }.replace(FOREIGN_PART, "").replace(PdfFont.UNKNOWN, "")
            Found(item.day, item.posted, text.take(MAX_TEXT), item.size, isExpense[i], item.section?.isPayment == true)
        }
        val statement = PdfStatement(list, reading.check.isDebt(isExpense), reading.check.isSure(isExpense, off), isUnclear, isDayFirst, period, off, currency)
        return Try(statement, items.size, way.steps + if (reading.isLikely) 0 else 1, isExpense) {
            items.indices.count { i -> isExpense[i] != isProbablySpent(items[i]) && !(isLoan && COST.matches(PdfWords.plain(items[i].text))) && (isExpense[i] || Merchant.usualCategory(Merchant.key(items[i].text), Kind.EXPENSE) != null) }
        }
    }

    private fun isProbablySpent(item: Item) = !(Merchant.isPay(item.text) || Merchant.isCardPayment(item.text) || MONEY_IN.containsMatchIn(PdfWords.plain(item.text)))

    /** What the lines say that look like transactions but are not in [items]. */
    private fun lost(items: List<Item>, tables: List<Table>, starts: List<Start?>, isDayFirst: Boolean, end: LocalDate?): Long {
        val used = items.map { it.line }.toSet()
        // A page without headings, of which nothing was understood.
        val others = blocks.filter { b -> !b.isBalances && (b.heading == null || isAccountOf(b)) && tables.none { it.block === b } && !isTop(b) }.map { Table(it, emptyList(), emptySet()) }
        return (tables + others).sumOf { table ->
            table.block.lines.sumOf { i ->
                val start = starts[i]
                val amount = money[i].firstOrNull { it.size != 0L }
                val until = end ?: period.end?.plus(DatePeriod(days = 7))
                // Without a year, a payment to come looks like one of a year ago.
                val isLater = until != null && start != null && Period(null, until.plus(DatePeriod(days = MAX_AHEAD))).date(start.day, isDayFirst)?.let { it > until } == true
                if (i in used || start == null || amount == null || isLater || i in inMarks || !hasText(start) || summaryOf(PdfWords.plain(PdfLine.textOf(start.words))) != null) 0L
                // Its amount can be on a line below.
                else if (amounts[i].none { a -> table.columns.any { a.right in it && it.role != Role.BALANCE } } && used.any { it in i..i + 2 }) 0L
                else amount.size
            }
        }
    }

    /** Whether [block] is the list of an account with balances of its own. */
    private fun isAccountOf(block: Block): Boolean {
        val top = (block.heading ?: return false).first
        // The interest and the rest of a payment for a loan are no transactions.
        if (block.heading.none { i -> cells[i].any { it.role == Role.OUT || it.role == Role.IN || it.role == Role.AMOUNT || it.role == Role.PAYMENT } }) return false
        return isNewAccount(block) || opening.distinctBy { it.cents }.size > 1 && opening.any { it.line in block.lines || it.line in top - 4 until top && lines[it.line].page == lines[top].page }
    }

    /** Whether there is something behind the date that is not another date. */
    private fun hasText(start: Start): Boolean {
        val text = PdfWords.plain(PdfLine.textOf(start.words))
        return PdfWords.dates(text).foldRight(text) { (_, from, to), left -> left.removeRange(from, to) }.any(Char::isLetter)
    }

    // Dates

    private fun fix(day: Day): Day =
        if (isYearFirst && day.style in "-/" && day.year != null) Day(day.year - 2000, day.second, 2000 + day.first, 'i') else day

    /** The dates of a line, with where they begin and end. */
    private fun datesIn(text: String) = PdfWords.dates(text).map { (day, from, to) -> Triple(fix(day), from, to) }

    /** For dates after the text, in a column of their own. */
    private fun startsLater(way: Way): List<Start?> {
        // The first date of a line can be of something that stands beside the transactions.
        val found = lines.map { line ->
            listOfNotNull(startOf(line.words, way)) + (1 until line.words.size).mapNotNull { i ->
                if (line.words[i].text.none(Char::isDigit) && line.words.getOrNull(i + 1)?.text?.any(Char::isDigit) != true) null
                else dateAt(line.words, i, way)?.let { (day, rest) ->
                    val (posted, after) = postedIn(day, rest, way)
                    // What stands before the date is something else when there is also a text behind it.
                    val amount = PdfWords.amounts(after).firstOrNull()?.x ?: Double.MAX_VALUE
                    val hasText = after.any { w -> w.x < amount && w.text.any(Char::isLetter) }
                    startOf(day, posted, if (hasText) after else line.words.take(i) + after, line.words[i].x)
                }
            }
        }
        // They stand below each other. Pages can be printed a little to the side.
        val names = inHeading.flatMap { cells[it] }.filter { DATES.containsMatchIn(it.text) }
        fun usual(some: List<Double>): Double? = some.map { it.roundToInt() }.groupingBy { it }.eachCount().let { counts ->
            counts.keys.sorted().maxByOrNull { x -> (x - 4..x + 4).sumOf { counts[it] ?: 0 } * if (names.any { x > it.x - NEAR && x < it.right }) 2 else 1 }?.toDouble()
        }
        val dated = lines.indices.filter { amounts[it].isNotEmpty() }
        val place = usual(dated.flatMap { i -> found[i].map { it.x } }) ?: return lines.map { null }
        val places = dated.groupBy { lines[it].page }.mapValues { (_, page) -> usual(page.flatMap { i -> found[i].map { it.x }.filter { abs(it - place) <= 40 } }) ?: place }
        return found.mapIndexed { i, all -> all.firstOrNull { abs(it.x - (places[lines[i].page] ?: place)) <= 5 } }
    }

    /** The date at the start of a line. A number, a sign or the day of the week can come first. */
    private fun startOf(words: List<PdfTextWord>, way: Way): Start? {
        for (i in 0..minOf(2, words.lastIndex)) {
            if (i > 0 && !isBeforeDate(words[i - 1].text)) return null
            val (day, rest) = dateAt(words, i, way) ?: continue
            val (posted, after) = postedIn(day, rest, way)
            return startOf(day, posted, after, words[i].x)
        }
        return null
    }

    private fun startOf(day: Day, posted: Day?, words: List<PdfTextWord>, x: Double): Start {
        // Some banks put a little drawing before the text.
        val text = words.dropWhile { w -> w.text == "Ý" || w.text.none { it.isLetterOrDigit() } && PdfWords.amounts(listOf(w)).isEmpty() && w.text !in "-–−$(" }
        return if (posted != null && isPostedFirst) Start(posted, day, text, x) else Start(day, posted, text, x)
    }

    private fun isBeforeDate(word: String): Boolean {
        val text = PdfWords.plain(word)
        return text.length <= 4 && text.none(Char::isLetter) || WEEKDAY.matches(text) || CARD_NUMBER.matches(text)
    }

    /** The second date, and what comes after it. It can have a number in front of it. */
    private fun postedIn(day: Day, rest: List<PdfTextWord>, way: Way): Pair<Day?, List<PdfTextWord>> {
        val isNumbered = rest.size > 1 && rest[0].text.length > 5 && rest[0].text.count(Char::isDigit) > 4 && rest[0].text.none(Char::isLowerCase)
        val (second, after) = dateAt(rest, 0, way) ?: (if (isNumbered) dateAt(rest, 1, way) else null) ?: return null to rest
        // "24/7 Fitness" is a name, unless most lines have two dates.
        val gap = rest.getOrNull(rest.size - after.size - 1)?.let { last -> after.firstOrNull()?.let { it.x - last.right } } ?: 0.0
        val isName = !second.isNamed && after.isNotEmpty() && gap < APART * after.first().size && !hasTwoDates
        return if (second.style == day.style && !isName) second to after else null to rest
    }

    /** The date that begins with word [from], and the words after it. */
    private fun dateAt(words: List<PdfTextWord>, from: Int, way: Way): Pair<Day, List<PdfTextWord>>? {
        val near = words.subList(minOf(from, words.size), minOf(from + 4, words.size))
        if (near.isEmpty()) return null
        // "Jan 4   1909 Books": what stands apart is not the year.
        val apart = (1 until near.size).firstOrNull { near[it].x - near[it - 1].right > APART * near[it].size } ?: near.size
        val found = dateAt(words, from, near, way) ?: return null
        val used = near.size - (found.second.size - (words.size - from - near.size))
        if (found.first.year == null || used <= apart) {
            // "03 DEC 25" with nothing else in its column.
            val year = near.getOrNull(used)?.text?.takeIf { found.first.style == 'd' && found.first.year == null && used == apart - 1 && it.length == 2 && it.all(Char::isDigit) } ?: return found
            return Day(found.first.first, found.first.second, 2000 + year.toInt(), 'd') to words.drop(from + used + 1)
        }
        return dateAt(words, from, near.take(apart), way) ?: found
    }

    private fun dateAt(words: List<PdfTextWord>, from: Int, near: List<PdfTextWord>, way: Way): Pair<Day, List<PdfTextWord>>? {
        val texts = near.map { PdfWords.plain(it.text) }
        // "28 12" are two words, and only that.
        if (way.isSpaced && (texts.size < 2 || texts[0].length != 2 || texts[1].length != 2)) return null
        val (day, end) = PdfWords.date(texts.joinToString(" "), 0, way.isSpaced) ?: return null
        var at = 0
        near.indices.forEach { i ->
            val stop = at + texts[i].length
            if (stop >= end) {
                val used = near[i].text.length - (stop - end).coerceAtMost(near[i].text.length)
                val rest = near[i].drop(used).let { w -> if (w.text.trim('.', ',').isEmpty()) emptyList() else listOf(w) }
                return fix(day) to rest + words.drop(from + i + 1)
            }
            at = stop + 1
        }
        return null
    }

    /** The order in which the lines follow each other, or else the one that keeps them close together. */
    private fun isProbablyDayFirst(items: List<Item>): Boolean {
        fun dates(dayFirst: Boolean) = items.mapNotNull { period.date(it.day, dayFirst) }.takeIf { it.size == items.size && it.isNotEmpty() }
        val (asDay, asMonth) = dates(true) to dates(false)
        if (asDay == null || asMonth == null) return asDay != null
        fun isInOrder(dates: List<LocalDate>) = dates.zipWithNext().let { pairs -> pairs.all { it.first <= it.second } || pairs.all { it.first >= it.second } }
        if (isInOrder(asDay) != isInOrder(asMonth)) return isInOrder(asDay)
        return asDay.min().daysUntil(asDay.max()) <= asMonth.min().daysUntil(asMonth.max())
    }

    /**
     * The first and last day. Statements mention other periods too, so of all that could be it, this takes the one with most
     * of the lines, and of those the one that is called so.
     */
    private fun periodOf(): Period {
        val days = lines.indices.filter { amounts[it].isNotEmpty() }.mapNotNull { i -> (startOf(lines[i].words, Way())?.day ?: cells[i].flatMap { datesIn(it.text) }.map { it.first }.let { all -> all.firstOrNull { it.year == null } ?: all.firstOrNull() }) }
        val ranges = ArrayList<Pair<Int, Period>>()
        val later = plain.filter { UNTIL.containsMatchIn(it) }.flatMap { text -> datesIn(text).mapNotNull { PdfWords.toDate(it.first, isFrench) } }.toSet()
        plain.forEach { text ->
            datesIn(text).zipWithNext().forEach { (a, b) ->
                if (b.first.year == null || !BETWEEN.matches(text.substring(a.third, b.second))) return@forEach
                val range = listOf(isFrench, !isFrench).firstNotNullOfOrNull { dayFirst ->
                    val end = PdfWords.toDate(b.first, dayFirst)
                    val start = if (end == null) null else if (a.first.year != null) PdfWords.toDate(a.first, dayFirst) else Period(null, end).date(a.first, dayFirst)
                    if (start != null && end != null && start < end && start.daysUntil(end) in 5..MAX_DAYS) Period(start, end) else null
                } ?: return@forEach
                val isLong = range.start!!.daysUntil(range.end!!) > LONG
                ranges += (if (isLong) 9 else if (a.second == 0 || PERIOD.containsMatchIn(text)) 0 else 3) to range
            }
        }
        val named = ranges.filter { it.first == 0 }.map { it.second }.distinctBy { it.start to it.end }
        val others = ArrayList<Pair<Int, Period>>()
        // Several statements in one file.
        if (named.size > 1) Period(named.minOf { it.start!! }, named.maxOf { it.end!! }).let { if (it.start!!.daysUntil(it.end!!) <= MAX_DAYS) others += 1 to it }
        val opened = datesOn(OPENING).minOrNull()
        val closed = datesOn(CLOSING, OPENING).maxOrNull()
        if (opened != null && closed != null && opened < closed && opened.daysUntil(closed) <= MAX_DAYS) others += 1 to Period(opened, closed)
        datesOn(STATEMENT_DATE).forEach { others += 2 to Period(null, it) }
        if (closed != null) others += 2 to Period(null, closed)
        // "January 2026 Statement".
        val months = plain.filter { !SINCE.containsMatchIn(it) }.mapNotNull { text ->
            MONTH_OF.find(text)?.let { m -> PdfWords.month(m.groupValues[1])?.let { LocalDate(m.groupValues[2].toInt(), it, 28) } }
        }
        months.distinct().forEach { others += 4 to Period(null, it) }
        if (months.isNotEmpty() && months.min().daysUntil(months.max()) in 1..MAX_DAYS) others += 4 to Period(months.min().minus(DatePeriod(days = 27)), months.max())
        // Any date that can only be read in one way.
        cells.flatMap { line -> line.flatMap { datesIn(it.text) } }.map { it.first }.filter { it.year != null && (it.isNamed || maxOf(it.first, it.second) > 12 || it.first == it.second) }
            .mapNotNull { PdfWords.toDate(it, isFrench) }.distinct().sortedDescending().take(MAX_DATES).forEach { others += 5 to Period(null, it) }

        fun count(period: Period) = days.count { day -> listOf(true, false).any { period.date(day, it)?.let(period::isInside) == true } }
        val counted = (ranges + others).map { (rank, period) -> Triple(rank, period, count(period)) }
        val best = counted.filter { it.first < 9 }.sortedWith(compareByDescending<Triple<Int, Period, Int>> { it.third }.thenBy { it.first > 1 && it.second.end in later }.thenBy { it.first }).firstOrNull()
        // Dates with a year need no period, unless one is given.
        if (days.count { it.year != null } * 2 > days.size && (best == null || best.first > 3 || best.third * 2 < days.size)) return Period(null, null)
        // A list of a whole year. An offer or the interest of a year is on many statements, but has hardly more lines in it.
        val year = counted.filter { it.first == 9 }.maxByOrNull { it.third }
        if (year != null && year.third > (best?.third ?: 0).let { maxOf(it * 5 / 4, it + 2) }) return year.second
        if (best != null && best.third * 2 >= days.size) return best.second
        return counted.maxByOrNull { it.third }?.second ?: Period(null, null)
    }

    private fun datesOn(label: Regex, except: Regex? = null): List<LocalDate> = lines.indices.filter { i ->
        cells[i].any { c -> c.text.length <= 60 && !NEXT.containsMatchIn(c.text) && label.containsMatchIn(except?.replace(c.text, "|") ?: c.text) }
    }.flatMap { datesNear(it) }

    /** The dates with a year in a line, or in the lines right below it. */
    private fun datesNear(i: Int): List<LocalDate> = (i..minOf(i + 2, lines.lastIndex)).firstNotNullOfOrNull { n ->
        val text = if (lines[n].page != lines[i].page) "" else plain[n].replace(DATE_LABEL, " ").replace(SPACES, " ")
        datesIn(text).filter { it.first.year != null }.mapNotNull { PdfWords.toDate(it.first, isFrench) }.ifEmpty { null }
    }.orEmpty()

    // Tables

    /** The texts of a line that stand apart. */
    private fun cellsOf(line: PdfLine): List<Cell> {
        val out = ArrayList<Cell>()
        var from = 0
        line.words.indices.forEach { i ->
            val next = line.words.getOrNull(i + 1)
            if (next == null || next.x - line.words[i].right > maxOf(next.size, line.words[i].size) * APART) { out += Cell(line.words.subList(from, i + 1), from); from = i + 1 }
        }
        return out
    }

    private fun roleOf(text: String): Role? = when {
        text.length > 48 -> null
        NOT_MONEY.containsMatchIn(text) -> Role.OTHER
        BALANCE.containsMatchIn(text) -> Role.BALANCE
        OUT.containsMatchIn(text) && IN.containsMatchIn(text) -> null
        OUT.containsMatchIn(text) -> Role.OUT
        IN.containsMatchIn(text) -> Role.IN
        AMOUNT.containsMatchIn(text) -> Role.AMOUNT
        PAID.containsMatchIn(text) -> Role.PAYMENT
        INTEREST.matches(text) -> Role.INTEREST
        else -> null
    }

    private fun isBelow(i: Int) = i > 0 && lines[i].page == lines[i - 1].page && lines[i].y - lines[i - 1].y <= lines[i].size * NEXT_LINE

    /** Lines with the names of columns begin a block, and so does a page. */
    private fun blocks(): List<Block> {
        fun isMoney(c: Cell) = c.role != null && c.role != Role.OTHER && c.role != Role.PAYMENT
        fun canBe(i: Int): Boolean {
            if (cells[i].size == 1 && plain[i].length > 60 || PdfWords.date(plain[i]) != null) return false
            if (amounts[i].isEmpty()) return true
            // Something else can stand beside it.
            val before = cells[i].takeWhile { it.x < amounts[i].first().x }
            return before.any { it.role == Role.AMOUNT || it.role == Role.OUT || it.role == Role.IN } && before.count { it.isLabel } > 1
        }
        val headings = ArrayList<IntRange>()
        var i = 0
        while (i < lines.size) {
            if (!canBe(i)) { i++; continue }
            var end = i
            while (end + 1 < lines.size && end - i < 4 && isBelow(end + 1) && canBe(end + 1)) end++
            val named = (i..end).filter { n -> cells[n].size > 1 && cells[n].any { it.role != null || it.isLabel } }
            val all = named.flatMap { cells[it] }
            // At least two columns, one of them with money.
            val money = all.filter { it.role != null }
            if (money.isNotEmpty() && all.any { c -> (isMoney(c) || c.isLabel) && money.any { it !== c && (it.right < c.x || it.x > c.right) } }) {
                headings += named.first()..named.last()
                i = named.last() + 1
            } else i = end + 1
        }
        val out = ArrayList<Block>()
        var from = 0
        var heading: IntRange? = null
        // "Daily ending balance": what is below it did not move any money.
        var title = -1
        fun close(until: Int) { if (from < until) out += Block(heading, from until until, title >= 0); heading = null; from = until }
        val begins = headings.associateBy { it.first }
        val middle = (lines.maxOfOrNull { it.words.last().right } ?: 0.0) / 2
        var at = 0
        while (at < lines.size) {
            val h = begins[at]
            if (h == null && cells[at].size == 1 && cells[at][0].x < middle && amounts[at].isEmpty()) {
                if (plain[at].length <= 48 && DAILY.containsMatchIn(plain[at])) { close(at); title = at } else if (title >= 0 && sectionOf(at, plain[at]) != null) { close(at); title = -1 }
            } else if (h != null && title >= 0 && at - title > 3) { close(at); title = -1 }
            if (h != null) { close(at); heading = h; from = h.last + 1; at = from; if (at >= lines.size || lines[at].page != lines[h.last].page) { from = at; heading = null }; continue }
            if (at > 0 && lines[at].page != lines[at - 1].page) close(at)
            at++
        }
        close(lines.size)
        return out
    }

    private fun tables(starts: List<Start?>, way: Way): List<Table> {
        // Lines that are likely to be transactions: a date, a text, an amount, which can be on a line below.
        fun hasText(i: Int) = starts[i]?.words?.any { it.text.any(Char::isLetter) } == true
        fun isLikely(i: Int): Boolean = money[i].isNotEmpty() && (hasText(i) || starts[i] == null && isBelow(i) && generateSequence(i - 1) { it - 1 }.take(3).takeWhile { it >= 0 && amounts[it].isEmpty() }.any(::hasText))
        val tables = ArrayList<Table>()
        blocks.filter { !it.isBalances }.forEach { block ->
            val likely = block.lines.filter { isLikely(it) || starts[it] != null && block.heading != null && amounts[it].isNotEmpty() }
            val rows = if (likely.isEmpty() || way.isWide && block.heading != null) block.lines.toList() else if (way.isWide) block.lines.filter { it >= likely.first() } else likely
            val columns = columnsOf(rows)
            val roles = block.heading?.let { nameColumns(columns, it) }.orEmpty()
            if (columns.any { it.role != null && it.role != Role.OTHER }) {
                tables += Table(block, columns.filter { it.role != null && it.role != Role.OTHER }, roles)
            } else {
                // Goes on with the columns of the page before. Pages can be printed a little to the side.
                val last = tables.lastOrNull { it.columns.isNotEmpty() } ?: return@forEach
                val moved = sideways(columns, last.columns)
                columns.forEach { c ->
                    val x = c.right - (moved ?: 0.0)
                    c.role = last.columns.minBy { abs(it.right - x) }.takeIf { abs(it.right - x) <= if (moved != null) SAME_COLUMN else gapOf(rows) }?.role
                }
                tables += Table(block, columns.filter { it.role != null }, last.roles, isOdd = block.heading != null)
            }
        }
        fun weight(t: Table) = t.block.lines.sumOf { i ->
            if (amounts[i].none { a -> t.columns.any { a.right in it && it.role != Role.BALANCE } }) 0L else if (isLikely(i)) 2 else if (starts[i] != null) 1 else 0
        }
        val named = tables.filter { t -> t.columns.any { it.role != Role.BALANCE } }
        val main = named.maxByOrNull(::weight)?.takeIf { weight(it) > 0 } ?: return guess(::isLikely, way)
        // Next to a table with balances, one without them is something else: fees, rates, plans.
        return named.filter { way.isAnyTable || !it.isOdd && (Role.BALANCE in it.roles) == (Role.BALANCE in main.roles) }
    }

    /** How far to the side all [columns] stand from the [old] ones. Null when they are not the same. */
    private fun sideways(columns: List<Column>, old: List<Column>): Double? = if (columns.size < minOf(2, old.size)) null
        else columns.flatMap { c -> old.map { c.right - it.right } }.filter { abs(it) <= SIDEWAYS }.sortedBy { abs(it) }
            .firstOrNull { moved -> columns.all { c -> old.any { abs(c.right - moved - it.right) <= SAME_COLUMN } } }

    /** "CR" at the end moves the digits to the left. */
    private fun gapOf(rows: List<Int>): Double = maxOf(14.0, 1.9 * (rows.maxOfOrNull { lines[it].size } ?: 0.0))

    private fun columnsOf(rows: List<Int>): List<Column> {
        val gap = gapOf(rows)
        val columns = ArrayList<Column>()
        rows.flatMap { money[it] }.sortedBy { it.right }.forEach { a ->
            val last = columns.lastOrNull()
            if (last != null && a.right - last.right <= gap) { last.right = a.right; last.left = minOf(last.left, a.x) } else columns += Column(a.x, a.right, a.right)
        }
        return columns
    }

    /** Gives the columns the role that the heading above them has, and returns all roles in the heading. */
    private fun nameColumns(columns: List<Column>, heading: IntRange): Set<Role> {
        val names = heading.flatMap { i -> cells[i] }.filter { it.role != null }
        val roles = names.mapNotNull { it.role }.toSet()
        // On a card, payments come in and interest goes out. In an account it is the other way around.
        fun meaning(role: Role?) = when (role) {
            Role.PAYMENT -> if (Role.OUT in roles) Role.IN else if (Role.IN !in roles && Role.BALANCE !in roles) null else if (isLoan) Role.IN else Role.OUT
            Role.INTEREST -> if (Role.OUT !in roles && Role.IN !in roles) null else if (isLoan) Role.OUT else Role.IN
            else -> role
        }
        val used = HashSet<Cell>()
        fun distance(c: Column, cell: Cell) = minOf(abs(cell.right - c.right), abs((cell.x + cell.right) / 2 - (c.left + c.right) / 2))
        columns.flatMap { c -> names.filter { it.right >= c.left - NEAR && it.x <= c.right + 2 }.map { c to it } }
            .sortedBy { (c, cell) -> distance(c, cell) }
            .forEach { (c, cell) -> if (c.role == null && used.add(cell)) c.role = meaning(cell.role) }
        // Names can stand at the left of a wide column: then they are between it and the one before.
        columns.forEachIndexed { i, c ->
            if (c.role != null) return@forEachIndexed
            val before = columns.getOrNull(i - 1)?.right ?: 0.0
            names.lastOrNull { it !in used && it.x < c.right && it.right > before && it.x > before - NEAR }?.let { used += it; c.role = meaning(it.role) }
        }
        // Between the text and the balance there are two columns, and one is known.
        val balance = columns.lastOrNull { it.role == Role.BALANCE }
        val open = columns.filter { it.role == null && balance != null && it.right < balance.left }
        val known = columns.mapNotNull { it.role }.toSet()
        if (open.size == 1 && (Role.OUT in known) != (Role.IN in known)) open.single().role = if (Role.OUT in known) Role.IN else Role.OUT
        return roles.mapNotNull(::meaning).toSet()
    }

    /** Without names, by how often there is an amount. */
    private fun guess(isLikely: (Int) -> Boolean, way: Way): List<Table> {
        val likely = lines.indices.filter { isLikely(it) }
        if (likely.isEmpty()) return emptyList()
        val rows = if (way.isWide) lines.indices.filter { it >= likely.first() } else likely
        val counts = columnsOf(rows).associateWith { c -> likely.count { i -> amounts[i].any { it.right in c } } }.filterValues { it > 0 }
        val columns = counts.keys.toList()
        val last = columns.last()
        when {
            columns.size == 1 -> last.role = Role.AMOUNT
            isCard -> counts.maxBy { it.value }.key.role = Role.AMOUNT
            // The balance stands beside most lines, together with another amount.
            counts.getValue(last) * 2 >= likely.size -> {
                last.role = Role.BALANCE
                val others = columns.dropLast(1).sortedByDescending { counts.getValue(it) }.take(2).sortedBy { it.right }
                if (others.size == 1) others[0].role = Role.AMOUNT else { others[0].role = Role.OUT; others[1].role = Role.IN }
            }
            else -> columns.maxBy { counts.getValue(it) }.role = Role.AMOUNT
        }
        val named = columns.filter { it.role != null }
        return blocks.map { Table(it, named, named.mapNotNull { c -> c.role }.toSet()) }
    }

    // Transactions

    /** The label of a balance or a total at the start of a line. Null for a shop like "Total Wine". */
    private fun summaryOf(text: String): MatchResult? = SUMMARY.find(text)

    private fun isSummary(text: String, found: List<Pair<PdfAmount, Role>>, start: Start?): Boolean {
        val label = summaryOf(text) ?: return false
        val moved = found.filter { it.second != Role.BALANCE && it.first.size != 0L }
        if (moved.isEmpty() || moved.any { it.second == Role.IN } && moved.any { it.second == Role.OUT }) return true
        val rest = text.drop(label.range.last + 1)
        if (CARRIED.containsMatchIn(text)) return true
        // A shop with a number.
        if (start != null && SHOP_NUMBER.containsMatchIn(rest) && label.value in SHOPS) return false
        if (WHOSE.containsMatchIn(rest) && TOTALS.containsMatchIn(label.value)) return true
        val more = rest.replace(KNOWN, " ")
        if (more.any(Char::isLetter)) return false
        // "New balance 0412", with an amount that went out and the balance after it.
        return !(start != null && moved.first().second != Role.AMOUNT && found.any { it.second == Role.BALANCE } && !TOTALS.containsMatchIn(label.value))
    }

    private fun items(tables: List<Table>, starts: List<Start?>, way: Way): List<Item> {
        val items = ArrayList<Item>()
        val tableAt = HashMap<Int, Table>()
        tables.forEach { t -> t.block.lines.forEach { tableAt[it] = t } }
        val blockAt = HashMap<Int, Block>()
        blocks.forEach { b -> b.lines.forEach { blockAt[it] = b } }
        var open: Item? = null
        // Several lines of one day often have the date only once.
        var day: Day? = null
        // Of the last transaction, also when another table began since.
        var recent: Day? = null
        var section: Section? = null
        // Where the date and the texts of the last line with a date stand.
        var dateAt = 0.0
        var textAt = emptyList<Double>()
        var last: PdfLine? = null
        var table: Table? = null
        // Lines without an amount since the last transaction. They belong to it, or to the next one.
        val loose = ArrayList<String>()
        val isTextFirst = isTextFirst(tableAt, starts)
        // How many of them stand above a date with only an amount.
        var above = 0
        fun close() {
            open?.words?.addAll(loose.take(MAX_LINES))
            loose.clear()
            open = null
        }

        lines.forEachIndexed { i, line ->
            if (i in inHeading) return@forEachIndexed
            val here = tableAt[i]
            // The top of a page does not end what goes on below it.
            val isAbove = blockAt[i]?.let { b -> isTop(b) && b.lines.none { starts[it] != null && amounts[it].isNotEmpty() } } == true
            if (here == null || isAbove) {
                if (!isAbove) { close(); day = null; section = null }
                sectionOf(i, plain[i])?.let { section = it }
                return@forEachIndexed
            }
            if (table != null && here !== table && here.block.heading != null && lines[table!!.block.lines.first].page == line.page) {
                close()
                day = null
                // A title that says nothing ends the one before.
                val above = here.block.heading.first - 1
                if (above > (items.lastOrNull()?.line ?: above) && cells[above].size == 1 && amounts[above].isEmpty() && plain[above].length <= 40 && !AGAIN.containsMatchIn(plain[above]) && sectionOf(above, plain[above]) == null) section = null
            }
            table = here

            val own = amounts[i].mapNotNull { a -> here.columns.firstOrNull { a.right in it }?.role?.let { a to it } }
            val balance = own.lastOrNull { it.second == Role.BALANCE }?.first
            val moved = movedIn(own.filter { it.second != Role.BALANCE }, way)
            val start = starts[i]
            val end = minOf(here.columns.minOfOrNull { it.left } ?: Double.MAX_VALUE, own.minOfOrNull { it.first.x } ?: Double.MAX_VALUE) + 1
            val words = (start?.words ?: line.words).filter { it.right < end || it.x < end - 2 && own.isEmpty() }
            val text = PdfLine.textOf(words)
            val said = PdfWords.plain(text)
            val hasText = words.any { it.text.any(Char::isLetter) }
            val x = words.firstOrNull()?.x ?: 0.0
            val isAtText = textAt.any { abs(x - it) <= 6 } || textAt.isNotEmpty() && x - textAt.first() in 0.0..20.0
            val before = last
            val isNear = before != null && before.page == line.page && line.y - before.y <= line.size * NEXT_LINE
            val isComplete = open?.amount != null

            fun open(on: Day) {
                recent = on
                val item = Item(i, start?.x ?: x, on, start?.posted, mutableListOf(), moved?.first, moved?.second, balance, section)
                if (hasText) {
                    if (loose.isNotEmpty() && (isTextFirst || !isComplete)) { item.words += loose.takeLast(MAX_LINES); loose.clear() }
                    close()
                    item.words += text
                } else {
                    // Only a date and an amount: the text is on the lines above.
                    if (above == 0) above = loose.size.coerceIn(1, MAX_LINES)
                    val mine = loose.takeLast(above)
                    repeat(mine.size) { loose.removeAt(loose.lastIndex) }
                    close()
                    item.words += mine.ifEmpty { listOfNotNull(chequeAt(i, here.block, start)) }
                }
                open = item
                last = line
                if (moved != null) items += item
            }

            fun complete(item: Item) {
                item.words += loose
                if (hasText) item.words += text
                loose.clear()
                item.last = i
                item.amount = moved!!.first
                item.role = moved.second
                item.balance = balance
                items += item
                last = line
            }

            val item = open
            when {
                hasText && isSummary(said, own, start) -> {
                    close()
                    if (start == null) section = null else { textAt = placesOf(words); dateAt = start.x }
                    day = start?.day ?: day
                    // What stands below the last balance is something else.
                    if (items.isNotEmpty() && items.last().line in here.block.lines && CLOSING.containsMatchIn(OPENING.replace(said, "|"))) day = null
                    last = line
                }
                // "Dec 3 Pharmacy" below "Point of sale" says when it was bought.
                start != null && hasText && moved == null && isNear && isComplete && abs(start.x - dateAt) > 6 && textAt.any { abs(start.x - it) <= 6 } -> { loose += text; last = line }
                start != null && hasText -> { day = start.day; dateAt = start.x; textAt = placesOf(words); open(start.day) }
                start != null -> { day = start.day; dateAt = start.x; if (moved != null && way.isWide) open(start.day) else close() }
                !hasText -> if (moved != null && isNear && item != null && item.amount == null) complete(item) else if (!isNear) close()
                NOTE.containsMatchIn(said) -> last = line
                moved != null && isNear && item != null && item.amount == null -> complete(item)
                moved != null && i !in inMarks && (day != null && isAtText && isNear && !isCard || way.isWide && (day != null || isCard && recent != null)) -> open((day ?: recent)!!)
                moved == null && balance != null && isAtText && isNear && item != null -> { loose += text; if (item.balance == null) item.balance = balance; last = line }
                !isAtText && day != null && isNear -> last = line
                moved == null && amounts[i].isEmpty() && (isNear && item != null || way.isWide && day != null) -> { loose += text; if (loose.size > MAX_LINES * 2) loose.removeAt(0); last = line }
                else -> close()
            }
            if (start == null && moved == null && hasText) sectionOf(i, said)?.let { section = it }
        }
        close()
        return items.filter { it.size != 0L }
    }

    /** The name for a line with only the number of a cheque. */
    private fun chequeAt(i: Int, block: Block, start: Start?): String? {
        val top = block.heading?.first ?: return null
        if ((maxOf(0, top - 3)..block.heading.last).none { CHEQUE.containsMatchIn(plain[it]) && lines[it].page == lines[top].page }) return null
        val until = amounts[i].firstOrNull()?.x ?: return null
        val words = lines[i].words.filter { it.x < (start?.x ?: 0.0) } + start?.words.orEmpty().filter { it.x < until }
        val number = words.map { it.text.trim('#', '*') }.singleOrNull { it.length in 1..8 && it.all(Char::isDigit) } ?: return null
        return "${if (isFrench) "Chèque" else "Cheque"} $number"
    }

    private fun blockOf(line: Int): Block? = blocks.firstOrNull { line in it.lines }

    /** Whether the name of an account that was not there before stands above the heading of [block]. */
    private fun isNewAccount(block: Block): Boolean = block.heading != null && (block.heading.first - 1 downTo maxOf(0, block.heading.first - 4)).any { i ->
        lines[i].page == lines[block.heading.first].page && amounts[i].isEmpty() && ACCOUNT.containsMatchIn(plain[i]) && !AGAIN.containsMatchIn(plain[i]) && plain.indexOf(plain[i]) == i
    }

    /** What stands above the heading of a page. */
    private fun isTop(block: Block): Boolean = block.heading == null && blocks.any { it.heading != null && lines[it.lines.first].page == lines[block.lines.first].page && it.lines.first > block.lines.first }

    private fun placesOf(words: List<PdfTextWord>): List<Double> = words.indices.filter { it == 0 || words[it].x - words[it - 1].right > APART * words[it].size }.map { words[it].x }

    /** What the line is about. A purchase in another currency stands before the amount; a fee can stand beside a withdrawal. */
    private fun movedIn(own: List<Pair<PdfAmount, Role>>, way: Way): Pair<PdfAmount, Role>? {
        val some = own.filter { it.first.size != 0L }
        val amounts = some.filter { it.second == Role.AMOUNT }
        if (amounts.isNotEmpty()) return if (way.isFirstAmount) amounts.first() else amounts.last()
        if (some.size > 1 && some.all { it.second == Role.OUT && !it.first.isMarked }) return some.last().let { (a, role) -> a.plus(some.dropLast(1).sumOf { it.first.size }) to role }
        return some.firstOrNull() ?: own.firstOrNull()
    }

    /** Whether the amount is on the last line of a transaction. Then the lines above it are its text, not those below. */
    private fun isTextFirst(tableAt: Map<Int, Table>, starts: List<Start?>): Boolean {
        var first = 0
        var after = 0
        fun hasAmount(i: Int) = amounts[i].any { a -> tableAt[i]?.columns?.any { a.right in it && it.role != Role.BALANCE } == true }
        var i = 0
        while (i < lines.lastIndex) {
            // Lines without an amount, between two lines that have one or a date.
            if (hasAmount(i) || tableAt[i] == null || summaryOf(plain[i]) != null) { i++; continue }
            var end = i
            while (end + 1 < lines.size && isBelow(end + 1) && !hasAmount(end + 1) && starts[end + 1] == null && tableAt[end + 1] != null && summaryOf(plain[end + 1]) == null) end++
            val next = end + 1
            if (next < lines.size && isBelow(next) && hasAmount(next) && starts[next] == null && summaryOf(plain[next]) == null) {
                // Between two amounts: it goes with the one that does not say what it is.
                val (isKind, isNextKind) = KIND.containsMatchIn(plain[i]) to KIND.containsMatchIn(plain[next])
                if (starts[i] != null || isKind && !isNextKind) first++ else if (isNextKind && !isKind) after++
            }
            // At the end of a page, what it belongs to can stand on the next one.
            val isInside = next < lines.size && lines[next].page == lines[i].page
            if (starts[i] == null && i > 0 && isBelow(i) && hasAmount(i - 1) && summaryOf(plain[i - 1]) == null && isInside && (!isBelow(next) || starts[next] != null || summaryOf(plain[next]) != null)) after++
            i = next
        }
        return after == 0 || first > after
    }

    /** "Your payments", "Purchases". */
    private fun sectionOf(line: Int, text: String): Section? {
        if (text.length > 60 || amounts[line].isNotEmpty()) return null
        val name = text.substringBefore(Merchant.GAP)
        return when {
            SECTION_IN.containsMatchIn(name) -> Section(line, Role.IN, PAYMENTS.containsMatchIn(name) && !NOT_ONLY_PAYMENTS.containsMatchIn(name))
            SECTION_OUT.containsMatchIn(name) -> Section(line, Role.OUT, false)
            else -> null
        }
    }

    /** Which way the money went, and whether that adds up. */
    private inner class Check(private val items: List<Item>, private val tables: List<Table>, private val isDayFirst: Boolean) {
        private val opens = opening.filter { !it.isPartOf(items) }
        private val closes = closing.filter { !it.isPartOf(items) }
        private val outs = totalsOut.filter { !it.isPartOf(items) && it.amount.size != 0L }
        private val ins = totalsIn.filter { !it.isPartOf(items) && it.amount.size != 0L }
        /** The balances beside the lines. */
        private val balances: Map<Int, PdfAmount> = tables.flatMap { t ->
            t.block.lines.filter { !NO_BALANCE.containsMatchIn(plain[it]) }.mapNotNull { i -> amounts[i].lastOrNull { a -> t.columns.any { a.right in it && it.role == Role.BALANCE } }?.let { i to it } }
        }.toMap()
        private val hasNames = items.all { it.role == Role.OUT || it.role == Role.IN }
        private val order: List<Int> = items.indices.toList().let { list ->
            val dates = items.map { period.date(it.day, isDayFirst) }
            fun isDown(a: Int, b: Int): Int = dates[b]?.let { dates[a]?.compareTo(it) }?.coerceIn(-1, 1) ?: 0
            // Only inside one account: the next one begins with the first of the month again.
            val isOne = opens.none { it.line > items.first().line && it.line < items.last().line }
            val steps = list.zipWithNext().filter { (a, b) -> isOne || openedBetween(a, b) == null && blockOf(items[a].line) === blockOf(items[b].line) }.sumOf { (a, b) -> isDown(a, b) }
            if ((if (isOne) isDown(0, items.lastIndex) else steps) > 0) list.reversed() else list
        }
        private val isNewestFirst = order.first() > order.last()
        /** The balance before the first line. */
        private val beforeFirst: PdfAmount? = (opens.lastOrNull { if (isNewestFirst) it.line > items.last().line else it.line < items.first().line } ?: opens.singleOrNull())?.amount
        private val before: Long? = beforeFirst?.cents(false)

        /** The possible ways to read the signs, the likely one first. True is spending. */
        fun readings(): List<List<Boolean>> {
            fun cents(item: Item) = item.amount!!.cents(isCard)
            // A sign on every amount of a column with one meaning says nothing.
            val isAlways = Role.entries.filter { role -> items.filter { it.role == role }.let { list -> list.isNotEmpty() && list.all { it.amount!!.isMinus } } }
            val sections = items.groupBy { it.section?.line }.filterValues { list -> list.none { it.amount!!.isMarked } }.keys
            val isMarked = items.any { it.amount!!.isMarked }
            // Some only mark what comes in.
            val isPlusIn = !isMarked && items.any { it.amount!!.isPlus } && items.any { !it.amount!!.isPlus }
            fun read(withTitles: Boolean) = items.map { item ->
                val isPlus = item.role in isAlways || cents(item) > 0
                when {
                    item.role == Role.OUT -> isPlus
                    item.role == Role.IN -> !isPlus
                    withTitles && item.section?.role == Role.IN && item.section.line in sections -> false
                    item.amount!!.isMarked -> (cents(item) > 0) == isCard
                    isPlusIn -> !item.amount!!.isPlus
                    isCard -> !isPaid(item)
                    withTitles && item.section?.role == Role.OUT && item.section.line in sections -> true
                    isMarked -> false
                    else -> isProbablySpent(item)
                }
            }
            val usual = read(true)
            fun other(of: List<Boolean>, which: (Item) -> Boolean = { true }) = items.mapIndexed { i, item -> if (item.role == Role.AMOUNT && which(item)) !of[i] else of[i] }
            // A few cards show purchases as less money.
            val turnedAround = if (isCard && isMarked) items.mapIndexed { i, item -> if (item.role == Role.AMOUNT) cents(item) < 0 else usual[i] } else other(usual)
            val (payments, purchases) = items.filter { it.role == Role.AMOUNT }.partition(::isPaid)
            val isOther = isCard && isMarked && payments.none { cents(it) < 0 } && purchases.count { cents(it) < 0 }.let { if (payments.isNotEmpty()) it * 2 > purchases.size else purchases.size > 2 && it * 3 > purchases.size * 2 }
            // With a minus before what was paid, a line without one was bought, whatever its name.
            val signed = usual.mapIndexed { i, spent -> spent || isCard && isMarked && items[i].role == Role.AMOUNT && !items[i].amount!!.isMarked && items[i].section?.isPayment != true }
            val bySign = if (payments.any { cents(it) < 0 }) listOf(signed, usual) else listOf(usual, signed)
            val likely = if (isOther) listOf(turnedAround, usual) else bySign + listOf(read(false), turnedAround)
            // A title can mean something else than it seems.
            val turned = sections.filterNotNull().take(4).map { line -> other(usual) { it.section?.line == line } }
            // "Payment, thank you" is never something that was bought.
            fun isPossible(reading: List<Boolean>) = !isCard || items.indices.none { reading[it] && Merchant.isCardPayment(items[it].text) }
            val all = (listOfNotNull(byBalance() ?: byGroups(usual)) + likely + turned).distinct()
            return all.filter(::isPossible).ifEmpty { all }
        }

        private fun isPaid(item: Item) = Merchant.isPaymentToCard(item.words.joinToString(Merchant.GAP))


        /** What is owed goes up with a purchase, and money in an account goes down. Null when nothing tells. */
        private val owes: Boolean? by lazy {
            if (!isLoan) return@lazy false
            val changes = changes() ?: return@lazy null
            val paid = items.indices.filter { isPaid(items[it]) }.mapNotNull { changes[it] }
            if (paid.isEmpty()) true else paid.count { it < 0 } * 2 > paid.size
        }

        /** With a balance after every line: how much it changed. */
        private fun changes(): List<Long?>? {
            if (items.any { it.role != Role.AMOUNT || it.balance == null }) return null
            var last = before
            val out = arrayOfNulls<Long>(items.size)
            order.forEachIndexed { n, i ->
                if (n > 0) openedBetween(order[n - 1], i)?.let { last = it }
                val now = items[i].balance!!.cents(false)
                val change = last?.let { now - it }
                last = now
                if (change != null && abs(change) != items[i].size) return null
                out[i] = change
            }
            return out.toList()
        }

        /** The balance of another account that begins between two lines. */
        private fun openedBetween(a: Int, b: Int): Long? = opens.lastOrNull { it.line > minOf(items[a].line, items[b].line) && it.line < maxOf(items[a].line, items[b].line) }?.cents

        /** Often only the last line of a day has a balance beside it. Then this takes the signs that fit between one balance and the next. */
        private fun byGroups(usual: List<Boolean>): List<Boolean>? {
            if (items.any { it.role != Role.AMOUNT || it.amount!!.isMarked } || items.none { it.balance != null }) return null
            val out = usual.toMutableList()
            val group = ArrayList<Int>()
            var last = before
            order.forEachIndexed { n, i ->
                if (n > 0) openedBetween(order[n - 1], i)?.let { last = it; group.clear() }
                group += i
                val now = items[i].balance?.cents(false) ?: return@forEachIndexed
                val change = last?.let { if (isLoan) it - now else now - it }
                last = now
                if (change != null) {
                    if (group.size > MAX_GROUP) return null
                    // Every bit is a line that is spending.
                    val fits = (0 until (1 shl group.size)).filter { bits -> group.indices.sumOf { k -> if (bits shr k and 1 == 1) -items[group[k]].size else items[group[k]].size } == change }
                    fun flips(bits: Int) = group.indices.count { k -> (bits shr k and 1 == 1) != usual[group[k]] }
                    val best = fits.minByOrNull(::flips) ?: return null
                    if (fits.count { flips(it) == flips(best) } > 1) return null
                    group.forEachIndexed { k, at -> out[at] = best shr k and 1 == 1 }
                }
                group.clear()
            }
            return out
        }

        private fun byBalance(): List<Boolean>? {
            val changes = changes() ?: return null
            val isMarked = items.any { it.amount!!.isMarked }
            return changes.mapIndexed { i, change ->
                if (change != null) (change < 0) != (owes == true)
                else if (isMarked) (items[i].amount!!.cents(owes == true) > 0) == (owes == true) else isProbablySpent(items[i])
            }
        }

        /** Whether the user needs no way to turn spending and income around. */
        fun isSure(isExpense: List<Boolean>, off: Long?): Boolean {
            val net = items.indices.sumOf { if (isExpense[it]) items[it].size else -items[it].size }
            val isMarked = items.any { it.amount!!.isMarked }
            return when {
                hasNames -> true
                changes() != null -> owes != null
                isCard -> items.indices.any { !isExpense[it] && isPaid(items[it]) } || off == 0L && net != 0L
                isMarked -> true
                // When as much came in as went out, the balances are also right the other way around.
                else -> off == 0L && net != 0L
            }
        }

        // Does it add up?

        /** What is missing between the balances of the statement. Zero when all is well, null when it shows no balances. */
        fun offBy(isExpense: List<Boolean>): Long? = directions(isExpense).map { offBy(isExpense, it) }.minWithOrNull(compareBy({ it == null }, { abs(it ?: 0) }))

        /** Whether the balances can be what is owed, the likely answer first. With names above the columns, the balances tell. */
        private val isMixed = hasNames && isDebtPossible && opens.distinctBy { it.cents }.size > 1

        private fun directions(isExpense: List<Boolean>): List<Boolean> = when {
            hasNames -> if (isLoan) listOf(true, false) else if (isDebtPossible) listOf(false, true) else listOf(false)
            !isLoan -> listOf(false)
            // A few cards put a minus before what is owed. Then a payment has to make it less.
            owes == false || isNegative && items.indices.any { !isExpense[it] && isPaid(items[it]) } -> listOf(true, false)
            else -> listOf(true)
        }

        private val isNegative = (opens + closes).any { it.amount.isMinus }

        /** Whether this is a card or a loan. */
        fun isDebt(isExpense: List<Boolean>): Boolean {
            val isOwed = if (hasNames) directions(isExpense).firstOrNull { offBy(isExpense, it) == 0L } else null
            return if (isOwed == null) isLoan else isOwed || isLoan && isNegative
        }

        private fun offBy(isExpense: List<Boolean>, isOwed: Boolean): Long? {
            // The first line of a list says nothing about itself when no balance stands before it.
            val along = along(isExpense, isOwed)
            val whole = whole(isExpense, isOwed)
            if (along == 0L || whole == 0L && along == null) return 0
            if (whole == 0L) return along
            if (whole != null) return whole
            if (along != null || balances.isNotEmpty()) return along
            // Some only print what went out and what came in.
            fun fits(marks: List<Mark>, sum: Long) = if (sum == 0L) marks.isEmpty() else marks.any { it.amount.size == sum }
            val (out, back) = listOf(true, false).map { spent -> items.indices.filter { isExpense[it] == spent }.sumOf { items[it].size } }
            return if (outs.size + ins.size > 0 && fits(outs, out) && fits(ins, back)) 0 else null
        }

        private fun net(some: List<Int>, isExpense: List<Boolean>) = some.sumOf { if (isExpense[it]) -items[it].size else items[it].size }

        /** Between the opening and the closing balance, for every account in the file. */
        private fun whole(isExpense: List<Boolean>, isOwed: Boolean): Long? {
            if (opens.isEmpty() || closes.isEmpty()) return null
            val direction = if (isOwed) -1 else 1
            fun off(open: List<Mark>, close: List<Mark>, some: List<Int>): Long? {
                val change = net(some, isExpense) * direction
                return open.flatMap { o ->
                    close.filter { it.amount !== o.amount }.map { it.amount.cents(isOwed) - o.amount.cents(isOwed) }.flatMap { if (isMixed) listOf(it - change, it + change) else listOf(it - change) }
                }.minByOrNull { abs(it) }
            }

            // The lines after each opening balance. It can be repeated on a new page, or be the balance so far.
            class Account(val open: Mark, var from: Int, val items: MutableList<Int>)
            val accounts = ArrayList<Account>()
            items.indices.forEach { i ->
                val mark = opens.lastOrNull { it.line < items[i].line } ?: opens.first()
                val account = accounts.lastOrNull()
                val isNew = account == null || mark.line != account.from && mark.cents != account.open.cents && abs(mark.cents - account.open.cents) != abs(net(account.items, isExpense) * direction)
                if (isNew) accounts += Account(mark, mark.line, mutableListOf(i)) else { account!!.items += i; account.from = mark.line }
            }
            if (accounts.size == 1) {
                val open = accounts.single().open
                // Another account without any lines must still have the same balance at the end.
                // Without a heading or a date it is a summary, of points or a loan.
                val idle = opens.filter { o -> o.cents != open.cents && o.line > items.last().line }.sumOf { o ->
                    val close = closes.filter { it.line > o.line || it.line == o.line && it.amount !== o.amount }.minByOrNull { it.line }
                    val isList = close != null && (blocks.any { b -> b.heading != null && b.heading.first > items.last().line && o.line in b.heading.last..b.lines.last } ||
                        (o.line + 1 until close.line).any { amounts[it].isNotEmpty() && PdfWords.date(plain[it]) != null })
                    if (isList) close!!.cents - o.cents else 0
                }
                val own = off(opens.filter { it.line <= items.first().line }.ifEmpty { opens }, closes, order) ?: return null
                return if (own == 0L) idle else own
            }
            val each = accounts.mapIndexed { i, a ->
                val from = if (i == 0) 0 else accounts[i].open.line
                val until = accounts.getOrNull(i + 1)?.open?.line ?: lines.size
                off(listOf(a.open), closes.filter { it.line in from until until }, a.items)
            }
            val wrong = each.filterNotNull().filter { it != 0L }
            return if (wrong.isNotEmpty()) wrong.sum().takeIf { it != 0L } ?: wrong.first() else if (null in each) null else 0
        }

        /**
         * Along the balances beside the lines: each is the one before it, with the lines in between. Also beside lines that
         * were not taken for transactions, as one of them could be missing. Null when they do not cover everything.
         */
        private fun along(isExpense: List<Boolean>, isOwed: Boolean): Long? {
            if (items.none { it.balance != null }) return null
            val at = items.indices.associateBy { items[it].line }
            val block = tables.last { items.last().line in it.block.lines }.block
            val far = minOf(block.lines.last + 1, items.last().line + 6)
            // Below the closing balance: the interest of the year, points, or a loan. Unless there are more dates.
            val isEnd = items.last().balance?.let { b -> closes.any { it.amount.cents(isOwed) == b.cents(isOwed) } } == true
            val closed = if (isNewestFirst) null else closes.firstOrNull { it.line > items.last().line }?.line ?: items.last().line.takeIf { isEnd }
            fun isDated(line: Int) = amounts[line].isNotEmpty() && PdfWords.date(plain[line])?.let { period.date(it.first, isDayFirst) }?.let { date -> period.end?.let { date <= it } } != false && PdfWords.date(plain[line]) != null
            val until = if (closed != null && closed < far && (closed + 1 until far).none(::isDated)) closed + 1 else far
            val span = (items.first().line until until).let { if (isNewestFirst) it.reversed() else it }
            var direction = if (isOwed) -1 else 1
            var isFresh = true
            var last = beforeFirst?.cents(isOwed)
            var sum = 0L
            // What is missing in one place can be too much in another.
            val wrong = ArrayList<Long>()
            var checked = 0
            var isOpen = false
            // Both balances can stand above the lines.
            var isTop = false
            var place = blockOf(items.first().line)
            for (line in span) {
                if (closed != null && line > closed && !isDated(line) && opens.none { it.line == line } && closes.none { it.line == line }) continue
                at[line]?.let { i -> sum += items[i].size * if (isExpense[i]) -direction else direction }
                val begins = opens.lastOrNull { it.line == line }
                if (line in at) isTop = false else if (begins != null) isTop = true else if (isTop && closes.any { it.line == line }) continue
                val now = (begins?.amount ?: balances[line])?.cents(isOwed) ?: continue
                val old = last
                if (begins != null) isFresh = true
                else if (isMixed && isFresh && old != null && sum != 0L) {
                    // This account can be a debt when the one before was not.
                    if (now == old - sum) { direction = -direction; sum = -sum }
                    isFresh = false
                }
                val isNewAccount = blockOf(line).let { b -> (b !== place && b != null && isNewAccount(b)).also { place = b } }
                when {
                    // Nothing says whether the first one is right.
                    old == null -> isOpen = isOpen || sum != 0L && items.none { it.amount!!.isMarked } && !hasNames
                    begins == null && isNewAccount && now != old + sum -> isOpen = true
                    begins == null -> { wrong += now - old - sum; checked++ }
                    // Another account can begin here.
                    now != old + sum && sum != 0L -> wrong += now - old - sum
                    now != old && closes.isNotEmpty() && closes.none { it.amount.cents(isOwed) == old } -> isOpen = true
                }
                last = now
                sum = 0
            }
            val end = last
            if (end != null && closes.isNotEmpty() && closes.none { it.amount.cents(isOwed) == end + sum }) {
                if (sum != 0L || !isNewestFirst) wrong += closes.map { it.amount.cents(isOwed) - end - sum }.minBy { abs(it) }
            } else if (sum != 0L && closes.isEmpty()) isOpen = true
            return wrong.sum().takeIf { it != 0L } ?: wrong.firstOrNull { it != 0L } ?: if (isOpen || checked == 0 || checked == 1 && opens.isEmpty()) null else 0L
        }
    }

    /** The amounts after [label] in the same line, or right below it. What also fits [except] is not meant. */
    private fun marks(label: Regex, except: Regex? = null, isBelow: Boolean = true): List<Mark> = lines.indices.flatMap { i ->
        cells[i].flatMapIndexed { n, cell ->
            val match = label.find(except?.replace(cell.text) { "|".repeat(it.value.length) } ?: cell.text) ?: return@flatMapIndexed emptyList()
            // In the same text right behind the label, or else the last one before the next text.
            val word = cell.from + cell.text.take(match.range.last + 1).count { it == ' ' }
            val next = cells[i].drop(n + 1).firstOrNull { it.isText }?.x ?: Double.MAX_VALUE
            val own = amounts[i].firstOrNull { it.from >= word && it.to <= cell.from + cell.words.size }
            // "Keep your balance over 4,000.00" says nothing about the balance.
            if (own != null && own.from > word) {
                val between = PdfWords.plain(PdfLine.textOf(lines[i].words.subList(word + 1, own.from)))
                if (PdfWords.dates(between).foldRight(between) { (_, from, to), left -> left.removeRange(from, to) }.replace(KNOWN, " ").replace(IS, " ").any(Char::isLetter)) return@flatMapIndexed emptyList()
            }
            val found = own ?: amounts[i].lastOrNull { it.x > cell.x && it.x < next && it.from >= word }
            if (found != null) return@flatMapIndexed listOf(Mark(i, cell.x, found))
            if (!isBelow || cell.text.length > 40 || amounts[i].isNotEmpty()) return@flatMapIndexed emptyList()
            (i + 1..minOf(i + 3, lines.lastIndex)).firstNotNullOfOrNull { below ->
                if (lines[below].page != lines[i].page || amounts[below].isEmpty()) null
                else amounts[below].filter { it.right > cell.x - 10 && it.x < cell.right + 10 && PdfWords.date(plain[below]) == null }
            }.orEmpty().take(1).map { Mark(i, cell.x, it) }
        }
    }

    companion object {
        private const val MAX_TEXT = 200
        private const val MAX_LINES = 4
        private const val MAX_DAYS = 400
        private const val MAX_DATES = 20
        private const val MAX_GROUP = 10
        private const val MAX_AHEAD = 60
        /** How sure a title is. */
        private const val NAMED = 3
        private const val LIKELY = 2
        private const val HINT = 1
        private const val CLEAR = 2
        /** More than three months is hardly the period of a statement. */
        private const val LONG = 100
        private const val SAME_COLUMN = 5.0
        private const val NEAR = 12.0
        /** How far a page can be printed to the side of the one before. */
        private const val SIDEWAYS = 40
        /** In letter heights: a gap that is more than a space. */
        private const val APART = 0.8
        private const val SPACE = 0.6
        /** In letter heights, from one line of a transaction to the next. */
        private const val NEXT_LINE = 2.6

        private val FRENCH = Regex("\\b(solde|releve|compte|montant|paiement|retraits?|depots?)\\b")
        private val ENGLISH = Regex("\\b(balance|statement|account|amount|payment|withdrawals?|deposits?)\\b")
        private val BETWEEN = Regex("[., ]*(-+|to|au|a|through|thru|until|jusqu'au|and|et)[ ]*(the|le)?[ ]*")
        private val PERIOD = Regex("statement|period|releve|^from|^du |^for |^pour ")
        private val STATEMENT_DATE = Regex("(statement|closing|bill(ing)?) ?(date|period|cycle)|period (ending|from)|date (du|de|d') ?(releve|cloture|fermeture)|periode (se terminant|du)|stmt\\.? date|statement (as )?(of|at)|statement for|releve( de compte| bancaire| mensuel)? (au|en date|du)|(as of|as at|en date du)")
        private val NEXT = Regex("\\bnext\\b|prochain|\\bfirst\\b|premier|\\bafter\\b|\\bapres\\b")
        private val SINCE = Regex("since|depuis|member|membre|copyright|expir|valid|valable")
        /** The end of something else, like an offer. */
        private val UNTIL = Regex("jusqu'au|\\buntil\\b|\\bbefore\\b|avant le|\\bends?\\b|garanti|guarante|\\boff(er|re)\\b|\\bpromo")
        private val DATE_LABEL = Regex("\\b(jour|mois|annee|day|month|year)\\b")
        private val SPACES = Regex(" +")
        private val MONTH_OF = Regex("(?<![\\d.,] ?)(?<![a-z\\d])([a-z]{3,9})\\.? ((?:19|20)\\d\\d)\\b(?=.*statement|.*releve|$)")
        private val SPACED_DATE = Regex("^\\d\\d {1,3}\\d\\d\\b")
        private val YEAR_FIRST = Regex("^(\\d\\d)[-/]\\d\\d[-/](\\d\\d)\\b")
        private val DAY_MONTH = Regex("\\bdd ?/? ?mm\\b|\\bjj ?/? ?mm\\b|\\bjour ?/? ?mois\\b")
        private val MONTH_DAY = Regex("\\bmm {0,3}/? ?dd\\b|\\bmm {0,3}/? ?jj\\b")
        private val D_M = Regex("^(date )?j {0,3}/? {0,3}m\\b|^jj {0,3}mm\\b|^dd {0,3}mm\\b")
        private val DATES = Regex("date|\\btrans|\\bpost|operation|\\bjour\\b|\\bmm\\b|\\bjj\\b|\\bdd\\b")
        private val WEEKDAY = Regex("(mon|tue|wed|thu|fri|sat|sun|lun|mar|mer|jeu|ven|sam|dim)[a-z]{0,6}[.,]*")
        private val CARD_NUMBER = Regex("[x*]{2,}[x*\\d]*|\\d{6,}")
        private val POSTED = Regex("\\bpost|inscription|\\breport")
        private val MADE = Regex("\\btrans|achat|purchase|operation")

        private val US_DOLLARS = Regex("\\busd\\b|\\bus ?\\$|\\bu\\.?s\\.? dollars?\\b|\\bdollars? (us|u\\.s\\.|americains?)\\b")
        private val ACCOUNT = Regex("\\b(account|chequing|checking|savings|visa|mastercard|card|statement|compte|cheques|epargne|carte|releve)\\b")
        private val ABROAD = Regex("rate|taux|convert|foreign|etrang|transaction|purchase|achat|fee|frais|cash|\\d[.,]\\d\\d")

        // Headings of columns.
        private val LABEL = Regex("\\bdate|description|\\btrans|details?\\b|activity|activite|particulars|operation|libelle|\\breference|\\bcode\\b|\\bposted|\\btype\\b|inscription|\\bmm\\b|\\bjj\\b|\\bdd\\b|merchant|marchand|\\bfee\\b|\\bitem|^(start(ed)?|ends?|plan|debut|fin)$")
        private val NOT_MONEY = Regex("#|\\bno\\b|\\bnumber|\\bnumero|remaining|restant|foreign|origin|devise|\\brate|taux|reward|points|remise|bonidollars|cash ?back|earned|spend|unit|\\bprice|categor|\\bref|\\bdue\\b|minimum|minimal|available|disponible|\\blimite?\\b|echeance|\\d")
        private val BALANCE = Regex("\\b(balance|solde)\\b")
        private val OUT = Regex("withdraw|\\bdebit|retrait|retire|funds out|money out|paid out|deduct|from your account|cheques?\\b|\\bcharges?\\b|\\bfrais\\b|\\bsorties?\\b|\\bpurchases?\\b|\\bachats?\\b|\\bchecks?\\b|\\badvances?\\b|\\bavances?\\b|\\bfees?\\b")
        private val IN = Regex("deposit|\\bcredit|depot|depose|funds in|money in|paid in|\\badded|to your account|\\bentrees?\\b|\\bloads?\\b")
        private val AMOUNT = Regex("\\b(amounts?|montants?)\\b")
        private val PAID = Regex("\\b(payments?|paiements?|prelevements?)\\b")
        private val INTEREST = Regex("(interest|interets?)( charged| charges| paid| factures?)?")
        private val MONEY_WORDS = Regex("\\b(cr|dr|od|cad|ca|cdn|ct|dt)\\b")

        private val NO_BALANCE = Regex("minimum|minimal|\\blimite?\\b|available|disponible|\\bdue\\b|echeance")
        private val AGAIN = Regex("continued|suite|page")

        // Titles above lines.
        private const val ANY = "^(your |vos |new |other |electronic |atm |debit card |service |& |and |et |autres? |nouveaux? |nouvelles? |details? (of|des?|on) )*(your |vos )?"
        private val SECTION_IN = Regex("$ANY(payments?|paiements?|credits?|deposits?|depots?|returns?|retours?|refunds?|remboursements?)\\b(?!.*(due|minimum|minimal|echeance|options?|information|plans?))")
        private val PAYMENTS = Regex("$ANY(payments?|paiements?)\\b")
        private val NOT_ONLY_PAYMENTS = Regex("credit|return|retour|refund|rembours")
        private val SECTION_OUT = Regex("$ANY(purchases?|achats?|charges?|debits?|withdrawals?|retraits?|interest|interets?|fees|frais|cash advances?|avances?|transactions?|cheques?|checks?|activity|activites?)\\b")

        private val MONEY_IN = Regex("deposit(?! box)|\\bdepot|\\bfrom\\b|received|\\brecu|interest paid|^interest$|^interets?$|interets? (paye|verse|crediteur)|refund|rembours|virement de ")
        private val HAS_CODE = Regex("\\bdate +code +(description|transaction)")
        private val CODE = Regex("^[A-Z]{2,4}\\s+")
        private val FOREIGN_PART = Regex("\\s+AMT\\s+[\\d.,]+\\s+[A-Z]{3}\\b.*")
        /** How a transaction begins. */
        private val KIND = Regex("^(e-?transfer|interac|atm|abm|pos|point of sale|purchase|withdrawal|deposit|transfer|payment|bill|pre-?auth|direct|cheque|internet|online|mobile|service|fees?|interest|misc|achat|retrait|depot|virement|paiement|prelevement|guichet|frais|interets?)\\b")
        /** At the end of a page. */
        private val NOTE = Regex("^(continued|suite|please|voir|see) (on|a|au|de|la|turn|page|next|reverse|verso)|^page \\d")

        /** Some statements have no spaces between the words. */
        private fun glued(pattern: String) = Regex(pattern.replace(" ", " ?"))
        private const val END = "(?!\\s*[a-z])"

        private val CARD = glued(
            "\\bmin(imum|\\.)?( amount)? (payment|amount|due|to pay|now due|a payer|exigible)|payment due|(total|amount) due|credit limit|amount owing|available credit|cash advances?|(paiement|versement|montant) (minimum|minimal|requis)|" +
                "limite (de credit|autorisee)|credit disponible|avances? de fonds|date d'echeance",
        )
        private val LIMIT = glued("credit limit|available credit|cash advances?|limite (de credit|autorisee)|credit disponible|avances? de fonds")
        /** "Minimum" with "payment" on the next line. */
        private val WRAPPED = Regex("(minimum|paiement|versement|montant|credit|payment|limite( de)?|avances?( de)?)$")
        /** Then it is an account, whatever else is on the page. */
        private val ACCOUNT_HEADING = Regex("withdraw|deposit|retrait|\\bdepot")
        private val LOAN = glued("line of credit|credit line|marge de credit|ligne de credit|balance owing|solde du$END|personal loan|pret personnel|home equity line|\\bheloc\\b|marge hypothecaire|loan statement|releve de pret")

        private val OVERDRAFT = Regex("overdraft|decouvert")
        private val ACCOUNT_NAME = Regex("\\b(chequing|checking|savings|cheques?|epargne|current|courant)\\b.*\\b(account|statement)\\b|\\bcompte\\b.*\\b(cheques?|epargne|courant|d'operations)\\b|^(chequing|checking|savings|cheques|epargne)( \\d+)?$")
        /** Cards can be called that too. */
        private val ANY_ACCOUNT = Regex("\\b(business|student|personal|joint|everyday|bank) account\\b|statement of account|releve de compte|\\baccount statement\\b")
        private val OPENED = Regex("^(opening|beginning) balance|^solde (d'ouverture|a l'ouverture|initial)")
        /** Titles and totals that a card does not have. */
        private val ACCOUNT_LISTS = Regex("^(total |electronic |other |atm )*(deposits|withdrawals|checks|cheques)\\b|^(total (des )?|autres )*(depots|retraits)\\b")
        private val PAID_FROM = Regex("\\b(from|auto-?pay|payments?|preleve|prelevements?|paiements?)\\b")
        private val RATE = Regex(" *\\d[\\d.,]* ?%$")
        /** On a debt, interest is something to pay. */
        private val COST = Regex("interest|interets?")
        private val BRAND = Regex("(?<!\\bdebit )\\b(visa|mastercard|master card|amex|american express)\\b(?! debit)|\\b(credit|charge|store|rewards) card\\b|\\bcarte de credit\\b|\\breleve de (la )?carte\\b(?! de debit)")
        /** Advertising, not a title. */
        private val OFFER = Regex("[?!]|\\d ?%|\\b(ask|apply|call|visit|need|offers?|get|learn|eligible|today|about|want|if|when|demandez|appelez|visitez|offres?|besoin|obtenez|aujourd'hui|propos|si|voulez)\\b")
        /** A list of the balance of every day. */
        private val DAILY = Regex("^(your |vos )?(daily|ending daily)( (ending|closing|ledger|account))? balances?\\b|^balances? (by|per) (day|date)\\b|^(vos )?soldes? (quotidiens?|de chaque jour|par jour)\\b")

        private const val OF_ACCOUNT = "( statement| account| total| principal| month'?s?| amount| credit card)*"
        private const val OF_ACCOUNT_FR = "( de compte| du compte| total| du releve)*"
        private val OPENING = glued(
            "(previous|opening|starting|beginning|prior|last)$OF_ACCOUNT (balance|owing)|balance (brought |carried )?forward|" +
                "balance (from|on|at) (your |the )?(last statement|previous statement|beginning|start)|amount owing (on )?last (month|statement)|" +
                "solde$OF_ACCOUNT_FR (precedent|anterieur|d'ouverture|reporte|initial|de depart|au debut|a l'ouverture|en debut)|ancien solde|report du solde|" +
                "solde (du|au|de l') ?(dernier|ancien|mois|releve) (releve|precedent)|montant du precedent",
        )
        private val CLOSING = glued(
            "\\b(new|closing|ending|final|statement|current|total|credit|your|outstanding)$OF_ACCOUNT (balance|owing)|balance (due|owing)|nouveau$OF_ACCOUNT_FR solde|" +
                "(?<!minimum )(?<!minimum)(total amount|amount|total) (due|owing|you owe)$END|" +
                "solde$OF_ACCOUNT_FR (total|courant|actuel|exigible|impaye|a payer|a ce jour|de cloture|de fermeture|final|de fin|a la (fin|fermeture|cloture)|du releve|en date)|" +
                "(solde|montant|montant total) du$END|votre solde$END|balance (on|as of|as at|at end)|solde (au|le) \\d",
        )
        private val DATED = Regex("^[a-z]{3,9}\\.? \\d{1,2}(, \\d{4})? balance$")
        private val TOTAL_OUT = Regex("purchases|debits|withdrawals|charges|achats|retraits|\\bfrais")
        private val TOTAL_IN = Regex("payments|credits|deposits|paiements|depots")
        private val TOTALS = Regex("total|totaux")
        private val SUMMARY = Regex(
            "^(your |votre |vos )?($CARRY|${OPENING.pattern}|${CLOSING.pattern}|((page|statement|account|grand|monthly) )?(sub-? ?)?totals?\\b|sous-? ?tota(l|ls|ux)\\b|totaux\\b|closing totals?|net amount|starting|" +
                "minimum payment|paiement minimum|credit limit|limite de credit|no transactions|aucune (transaction|operation))",
        )
        /** What goes over to the next page, or comes from the one before. */
        private const val CARRY = "(totals? )?((carried|brought) (forward|down|over)|(montant |total )?a reporter|(montant |total )?report(e|er)?( de la page precedente)?$)"
        private val CARRIED = Regex("^$CARRY")
        private val SHOP_NUMBER = Regex("^ *#? ?\\d{3,}\\b")
        private val SHOPS = setOf("total", "new balance")
        private val CHEQUE = Regex("\\bche(que|ck)s?\\b")
        /** "Total for John". */
        private val WHOSE = Regex("^ *(for|pour|de|of)\\b")
        /** What the label of a balance or a total goes on with. */
        private val IS = Regex("\\b(is|was|est|etait|ca)\\b")
        private val KNOWN = Regex(
            "\\b(of|the|for|your|this|on|as|at|in|from|to|and|other|all|page|period|months?|monthly|activity|statement|account|card|number|new|previous|last|total|totals|totaux|balance|solde|deposits?|credits?|debits?|" +
                "withdrawals?|purchases?|payments?|fees?|interest|charges?|cash|advances?|transactions?|amounts?|items?|cheques?|due|owing|de|des|du|d|le|la|les|au|aux|et|pour|votre|vos|retraits?|depots?|achats?|paiements?|" +
                "frais|interets?|avances?|operations?|compte|carte|releve|periode|mois|montant|precedent|nouveau|cloture|cad|cdn|canadian|dollars?|forward|brought|carried|checks?|paid|additions?|subtractions?|electronic|atm|debit|service|daily|" +
                "jan[a-z]*|feb[a-z]*|fev[a-z]*|mar|march|mars|apr[a-z]*|avr[a-z]*|may|mai|june?|juin|jul[a-z]*|juil[a-z]*|aug[a-z]*|aout|sep[a-z]*|oct[a-z]*|nov[a-z]*|dec[a-z]*)\\b",
        )
    }
}
