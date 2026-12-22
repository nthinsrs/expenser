package app.expenser.domain

import kotlinx.datetime.LocalDate

/** Everything a report shows for a stretch of days, both ends included. */
data class Report(
    val from: LocalDate,
    val to: LocalDate,
    val summary: MonthSummary,
    /** One total per month; only filled when the report spans more than one. */
    val months: List<MonthTotal>,
    /** Oldest first. */
    val entries: List<Entry>,
) {
    companion object {
        fun of(categories: List<Category>, all: List<Entry>, from: LocalDate, to: LocalDate): Report {
            val entries = all.filter { it.date in from..to }.sortedWith(compareBy<Entry> { it.date }.thenBy { it.id })
            val first = MonthKey.of(from)
            val last = MonthKey.of(to)
            val span = first.monthsUntil(last) + 1
            val single = span == 1 && from == first.firstDay && to == last.lastDay
            return Report(
                from, to,
                // A budget is per calendar month, so it only means something for exactly one month.
                summary = MonthAggregator.summarize(
                    if (single) categories else categories.map { it.copy(monthlyBudgetCents = null) }, entries,
                ),
                months = if (span > 1) Trends.months(entries, last, span) else emptyList(),
                entries = entries,
            )
        }
    }
}
