package app.expenser.domain

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus

/**
 * A statement as a PDF. Every bank has its own layout, so this goes by what they all have: lines with a date, a text and an
 * amount in a column. The balances on the statement then tell whether everything was read, and read the right way around.
 */
class PdfStatement internal constructor(
    private val found: List<Found>,
    private val isCard: Boolean,
    override val isDirectionSure: Boolean,
    override val isDateUnclear: Boolean,
    override val isProbablyDayFirst: Boolean,
    private val period: Period,
    override val offBy: Long?,
    override val otherCurrency: String?,
) : ImportFile {
    override val isStatement get() = true
    override val isDocument get() = true
    override val lineCount get() = found.size

    /** The same, for when nothing on the statement tells spending from income. */
    internal fun unsure() = PdfStatement(found, isCard, false, isDateUnclear, isProbablyDayFirst, period, offBy, otherCurrency)

    override fun rows(dayFirst: Boolean, swap: Boolean): List<ImportRow> = found.mapNotNull { line ->
        val isDayFirst = if (isDateUnclear) dayFirst else isProbablyDayFirst
        val date = period.date(line.day, isDayFirst) ?: return@mapNotNull null
        val kind = if (line.isExpense != swap) Kind.EXPENSE else Kind.INCOME
        ImportRow(
            date, line.cents, kind, category = "", subcategory = "", description = line.text,
            doubt = when {
                isTransfer(line, kind) -> Doubt.TRANSFER
                kind == Kind.INCOME && isCard && !Merchant.isPay(line.text) -> Doubt.REFUND
                else -> null
            },
            posted = line.posted?.let { period.date(it, isDayFirst) },
        )
    }

    private fun isTransfer(line: Found, kind: Kind) = when {
        kind == Kind.INCOME && Merchant.isOnlyPayment(line.text.substringBefore(Merchant.GAP)) -> true
        !isCard -> Merchant.isTransfer(line.text)
        kind == Kind.INCOME -> line.isPayment || Merchant.isMoneyToCard(line.text)
        else -> Merchant.isBalanceTransfer(line.text)
    }

    /** A line of the statement. [cents] is positive, and [isPayment] when it stands under a title like "Payments". */
    internal class Found(val day: Day, val posted: Day?, val text: String, val cents: Long, val isExpense: Boolean, val isPayment: Boolean)

    /** A date as it is written. Without a name for the month, [first] and [second] can be either. */
    internal class Day(val first: Int, val second: Int, val year: Int?, val style: Char) {
        /** Then [first] is the day. */
        val isNamed get() = style in "dmi"
        fun parts(dayFirst: Boolean) = if (isNamed || dayFirst) first to second else second to first
    }

    /** What the dates without a year are compared with. */
    internal class Period(val start: LocalDate?, val end: LocalDate?) {
        fun date(day: Day, dayFirst: Boolean): LocalDate? {
            val (d, m) = day.parts(dayFirst)
            if (day.year != null) return at(day.year, m, d)
            val last = (end ?: return null).plus(DatePeriod(days = DAYS_AFTER))
            val dates = (0..1).mapNotNull { back -> at(last.year - back, m, d)?.takeIf { it <= last } }
            return dates.firstOrNull { start != null && it in start..end } ?: dates.firstOrNull()
        }

        /** Between the first and last day, or nearly. */
        fun isInside(date: LocalDate): Boolean = end == null || date <= end.plus(DatePeriod(days = DAYS_AFTER)) && date >= (start ?: end.minus(DatePeriod(days = 31))).minus(DatePeriod(days = DAYS_AFTER))

        fun has(date: LocalDate): Boolean = (end == null || date <= end.plus(DatePeriod(days = DAYS_AFTER))) &&
            (if (start != null) date >= start.minus(DatePeriod(days = DAYS_BEFORE)) else end == null || date >= end.minus(DatePeriod(days = LONGEST)))

        private fun at(year: Int, month: Int, day: Int) = runCatching { LocalDate(year, month, day) }.getOrNull()
    }

    companion object {
        /** Lines are sometimes written after the last day, or long after the purchase. */
        private const val DAYS_AFTER = 7
        private const val DAYS_BEFORE = 62
        private const val LONGEST = 160

        /** Null when no transactions are found. */
        internal fun read(pages: List<PdfPage>): PdfStatement? = PdfStatementReader(PdfLines.unfold(PdfLines.of(pages))).read()
    }
}
