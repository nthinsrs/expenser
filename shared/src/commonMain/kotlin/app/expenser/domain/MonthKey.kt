package app.expenser.domain

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.number
import kotlinx.datetime.plus

/** A calendar month, independent of any time zone. */
data class MonthKey(val year: Int, val month: Int) : Comparable<MonthKey> {
    init {
        require(month in 1..12)
    }

    val firstDay: LocalDate get() = LocalDate(year, month, 1)
    val lastDay: LocalDate get() = firstDay.plus(1, DateTimeUnit.MONTH).minus(1, DateTimeUnit.DAY)

    val days: ClosedRange<LocalDate> get() = firstDay..lastDay

    fun plus(months: Int): MonthKey {
        val index = year * 12 + (month - 1) + months
        return MonthKey(index.floorDiv(12), index.mod(12) + 1)
    }

    fun monthsUntil(other: MonthKey): Int = (other.year * 12 + other.month) - (year * 12 + month)

    fun contains(date: LocalDate): Boolean = date.year == year && date.month.number == month

    /** As it is stored, for example 2026-12. */
    val text: String get() = firstDay.toString().take(7)

    override fun compareTo(other: MonthKey): Int = compareValuesBy(this, other, { it.year }, { it.month })

    companion object {
        fun of(date: LocalDate): MonthKey = MonthKey(date.year, date.month.number)

        fun parse(text: String): MonthKey? = LocalDate.Formats.ISO.parseOrNull("$text-01")?.let(::of)
    }
}
