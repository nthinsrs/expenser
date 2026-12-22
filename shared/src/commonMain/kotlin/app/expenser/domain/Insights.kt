package app.expenser.domain

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlin.math.abs

/** Something worth knowing about the spending: figures only, never a judgement. [entries] are the ones it is made of. */
sealed interface Insight {
    val entries: List<Entry>

    /** The same shop at regular intervals, without being a recurring entry. */
    data class Regular(
        val name: String,
        val key: String,
        val rule: RecurrenceRule,
        val cents: Long,
        val since: LocalDate,
        val next: LocalDate,
        val categoryId: String,
        override val entries: List<Entry>,
    ) : Insight

    data class PriceChange(val name: String, val beforeCents: Long, val afterCents: Long, val perYearCents: Long, override val entries: List<Entry>) : Insight

    /** Paid last year around the days to come, and not since. */
    data class YearlyBill(val name: String, val cents: Long, val date: LocalDate, override val entries: List<Entry>) : Insight

    /** What was spent up to today, next to the same days of earlier months. Without recurring entries. */
    data class SameDays(val cents: Long, val usualCents: Long, override val entries: List<Entry>) : Insight

    /** A category that was outside its usual range in the last full month. */
    data class CategoryMonth(
        val categoryId: String,
        val month: MonthKey,
        val cents: Long,
        val usualCents: Long,
        /** Of how many months this one is the highest or the lowest. */
        val months: Int,
        override val entries: List<Entry>,
    ) : Insight {
        val isHighest get() = cents > usualCents
    }

    /** What recurring entries cost in a month, and what the rest usually comes to. */
    data class FixedPart(val fixedCents: Long, val variableCents: Long, override val entries: List<Entry>) : Insight

    /** What was left of the income over some months; negative when more was spent than earned. */
    data class LeftOver(val cents: Long, val incomeCents: Long, val months: Int, override val entries: List<Entry>) : Insight

    data class SmallPurchases(val month: MonthKey, val cents: Long, val limitCents: Long, override val entries: List<Entry>) : Insight

    /** The last [months] full months and the same ones a year before. */
    data class YearBefore(val cents: Long, val beforeCents: Long, val months: Int, override val entries: List<Entry>) : Insight
}

/** What was spent at one shop. */
data class ShopTotal(val name: String, val cents: Long, val entries: List<Entry>)

object Insights {
    private const val MONTHS = 6
    private const val MIN_MONTHS = 3
    private const val SMALL = 15_00L

    /** Days without an entry that are still normal. */
    private const val GAP = 5

    /** The most useful first. [hidden] are the keys of shops that the user said are not regular payments. */
    fun of(all: List<Entry>, recurring: List<Recurring>, categories: List<Category>, today: LocalDate, hidden: Set<String> = emptySet()): List<Insight> {
        val past = all.filter { it.date <= today }.sortedBy { it.date }
        if (past.isEmpty()) return emptyList()
        val shops = Shops()
        val expenses = past.filter { it.kind == Kind.EXPENSE }
        val series = series(expenses, shops, today)
        val rules = recurring.filter { it.kind == Kind.EXPENSE }
        val active = rules.filter { it.isActive(today) }
        // Paid before the recurring entry was made, so they do not say that they belong to it.
        val renamed = series.filter { active.any(it::isSame) }.flatMapTo(HashSet()) { s -> s.entries.map { it.id } }
        val amounts = active.groupBy({ shops.keyOf(it.description) }, { it.amountCents }) - ""
        // Parts of a split recurring entry belong to it, too.
        val splits = expenses.mapNotNullTo(HashSet()) { e -> e.splitId?.takeIf { e.recurringId != null } }
        val variable = expenses.filter { e ->
            e.recurringId == null && e.splitId !in splits && e.id !in renamed && amounts[shops.keyOf(e.description)].orEmpty().none { isNear(e.amountCents, it) }
        }
        val thisMonth = MonthKey.of(today)
        // What the app adds itself says nothing about whether the rest was recorded.
        val recorded = past.filter { it.recurringId == null }
        val full = fullMonths(recorded, thisMonth)
        val byMonth = variable.groupBy { MonthKey.of(it.date) }

        return buildList {
            val payments = payments(series, rules, hidden, shops, expenses, today)
            addAll(payments)
            val known = rules.map { shops.keyOf(it.description) } + payments.filterIsInstance<Insight.Regular>().map { it.key }
            addAll(yearlyBills(variable, known.toSet(), shops, today))
            if (recorded.isNotEmpty() && recorded.last().date.daysUntil(today) <= GAP) sameDays(byMonth, full, today)?.let(::add)
            addAll(categories(expenses.groupBy { MonthKey.of(it.date) }, full, categories, thisMonth.plus(-1)))
            fixedPart(byMonth, full, recurring, expenses, today)?.let(::add)
            leftOver(past, full, thisMonth)?.let(::add)
            smallPurchases(byMonth, full, thisMonth.plus(-1))?.let(::add)
            yearBefore(expenses, full, thisMonth)?.let(::add)
        }
    }

    /** The shops where most was spent. Empty when most entries do not say where. */
    fun topShops(expenses: List<Entry>, nameOfCategory: (String) -> String, count: Int = 5): List<ShopTotal> {
        val named = expenses.filter { it.description.isNotBlank() }
        if (named.size < expenses.size * 0.6) return emptyList()
        val shops = Shops()
        // "Groceries" in Groceries is no shop, and the category shows it already.
        return named.filter { shops.keyOf(it.description) != shops.keyOf(nameOfCategory(it.categoryId)) }
            .groupBy { shops.keyOf(it.description) }.values
            .map { list -> ShopTotal(nameIn(list), list.sumOf { it.amountCents }, list) }
            .sortedByDescending { it.cents }.take(count)
    }

    private class Shops {
        private val keys = HashMap<String, String>()
        fun keyOf(description: String): String = if (description.isBlank()) "" else keys.getOrPut(description) { Merchant.key(description) }
    }

    /** The way it was written last. */
    private fun nameIn(entries: List<Entry>) = entries.maxBy { it.date }.description.trim()

    /** Months before this one that were recorded from start to end. A month with far fewer entries than usual was not. */
    private fun fullMonths(recorded: List<Entry>, thisMonth: MonthKey): Set<MonthKey> {
        if (recorded.isEmpty()) return emptySet()
        val counts = recorded.groupingBy { MonthKey.of(it.date) }.eachCount()
        val usual = median(counts.filterKeys { it < thisMonth }.values.map { it.toLong() })
        val first = recorded.first().date
        // A statement can end in the middle of a month.
        val last = recorded.last().date
        return counts.keys.filterTo(HashSet()) {
            it < thisMonth && it.firstDay.daysUntil(first) < GAP && last.daysUntil(it.lastDay) <= GAP && counts.getValue(it) * 2 >= usual
        }
    }

    private fun before(month: MonthKey, full: Set<MonthKey>): List<MonthKey> =
        (1..MONTHS).map { month.plus(-it) }.filter { it in full }

    internal fun median(values: List<Long>): Long {
        if (values.isEmpty()) return 0
        val sorted = values.sorted()
        return (sorted[(sorted.size - 1) / 2] + sorted[sorted.size / 2]) / 2
    }

    private class Rhythm(val gaps: IntRange, val times: Int, val rule: RecurrenceRule, val perYear: Int)

    private val RHYTHMS = listOf(
        Rhythm(6..8, 5, RecurrenceRule(RecurrenceRule.Frequency.WEEKLY, 1), 52),
        Rhythm(13..15, 4, RecurrenceRule(RecurrenceRule.Frequency.WEEKLY, 2), 26),
        Rhythm(28..28, 4, RecurrenceRule(RecurrenceRule.Frequency.WEEKLY, 4), 13),
        Rhythm(26..35, 3, RecurrenceRule(RecurrenceRule.Frequency.MONTHLY, 1), 12),
        Rhythm(56..66, 3, RecurrenceRule(RecurrenceRule.Frequency.MONTHLY, 2), 6),
        Rhythm(84..98, 3, RecurrenceRule(RecurrenceRule.Frequency.MONTHLY, 3), 4),
        Rhythm(355..375, 2, RecurrenceRule(RecurrenceRule.Frequency.YEARLY, 1), 1),
    )

    /** Payments at one shop that come back at the same interval. */
    private class Series(val key: String, val rhythm: Rhythm, val entries: List<Entry>) {
        val last get() = entries.last()

        /** Whether [recurring] is this one under another name. */
        fun isSame(recurring: Recurring) =
            recurring.rule == rhythm.rule && recurring.amountCents == last.amountCents && recurring.categoryId == last.categoryId
    }

    private fun isNear(cents: Long, other: Long) = abs(cents - other) * 4 <= other

    private fun series(expenses: List<Entry>, shops: Shops, today: LocalDate): List<Series> {
        val since = today.minus(800, DateTimeUnit.DAY)
        return expenses.filter { it.date >= since && it.splitId == null }.groupBy { shops.keyOf(it.description) }.mapNotNull { (key, list) ->
            if (key.isEmpty()) return@mapNotNull null
            // A shop can have one payment that repeats among others, always for the same amount.
            rhythmOf(list, today)?.let { Series(key, it, list) }
                ?: list.groupBy { it.amountCents }.values.filter { it.size > 2 }.firstNotNullOfOrNull { same -> rhythmOf(same, today)?.let { Series(key, it, same) } }
        }
    }

    /** Null when the dates are not regular, the amounts change more than once, or it has stopped. */
    private fun rhythmOf(entries: List<Entry>, today: LocalDate): Rhythm? {
        if (entries.size < 2) return null
        val gaps = entries.zipWithNext { a, b -> a.date.daysUntil(b.date) }
        val rhythm = RHYTHMS.firstOrNull { r -> entries.size >= r.times && gaps.all { it in r.gaps } } ?: return null
        if (entries.last().date.daysUntil(today) > rhythm.gaps.last * 3 / 2) return null
        val steps = entries.zipWithNext().filter { (a, b) -> a.amountCents != b.amountCents }
        // Two visits a year apart are only a yearly payment when they cost nearly the same.
        val isSteady = steps.isEmpty() || steps.size == 1 && steps[0].let { (a, b) ->
            if (entries.size > 2) isNear(b.amountCents, a.amountCents) else abs(b.amountCents - a.amountCents) * 10 <= a.amountCents
        }
        return rhythm.takeIf { isSteady }
    }

    /** Regular payments with a new price, and those that are no recurring entry yet. Each shop once. */
    private fun payments(series: List<Series>, rules: List<Recurring>, hidden: Set<String>, shops: Shops, expenses: List<Entry>, today: LocalDate): List<Insight> {
        val known = rules.mapTo(HashSet()) { shops.keyOf(it.description) }
        val open = series.filter { it.key !in hidden || it.key in known }
        val changes = open.mapNotNull { s -> priceChange(s, today)?.let { s to it } }.sortedByDescending { abs(it.second.perYearCents) }.take(2)
        val regular = (open - changes.mapTo(HashSet()) { it.first }).filter { s ->
            s.key !in known && s.entries.none { it.recurringId != null } && rules.none(s::isSame)
        }.sortedByDescending { it.last.amountCents }.take(2)
        return regular.map { s ->
            val older = expenses.filter { it.date < s.entries.first().date && shops.keyOf(it.description) == s.key }.asReversed()
            var since = s.entries.first().date
            for (e in older) if (e.date.daysUntil(since) in s.rhythm.gaps) since = e.date else break
            Insight.Regular(nameIn(s.entries), s.key, s.rhythm.rule, s.last.amountCents, since, nextOf(s), s.last.categoryId, s.entries)
        } + changes.map { it.second }
    }

    private fun nextOf(s: Series): LocalDate {
        val last = s.last.date
        val next = Recurrence.nextOccurrence(s.rhythm.rule, last, null, last.plus(1, DateTimeUnit.DAY)) ?: last
        if (s.rhythm.rule.frequency != RecurrenceRule.Frequency.MONTHLY || last != MonthKey.of(last).lastDay) return next
        // Paid on the 28th of February, but on the 31st before that.
        val month = MonthKey.of(next)
        return LocalDate(month.year, month.month, minOf(s.entries.maxOf { it.date.day }, month.lastDay.day))
    }

    private fun priceChange(s: Series, today: LocalDate): Insight.PriceChange? {
        val before = s.entries.lastOrNull { it.amountCents != s.last.amountCents } ?: return null
        val changedOn = s.entries.first { it.date > before.date }.date
        val difference = s.last.amountCents - before.amountCents
        if (s.entries.size < 3 || changedOn.daysUntil(today) > 60 || abs(difference) < 50 || abs(difference) * 50 < before.amountCents) return null
        return Insight.PriceChange(nameIn(s.entries), before.amountCents, s.last.amountCents, difference * s.rhythm.perYear, s.entries)
    }

    /** [known] are the shops that are a recurring entry, or that are suggested as one. */
    private fun yearlyBills(variable: List<Entry>, known: Set<String>, shops: Shops, today: LocalDate): List<Insight> {
        val year = DatePeriod(years = 1)
        val from = today.plus(1, DateTimeUnit.DAY).minus(year)
        val to = today.plus(60, DateTimeUnit.DAY).minus(year)
        val large = maxOf(75_00L, 2 * median(variable.map { it.amountCents }))
        return variable.filter { it.date in from..to && it.amountCents >= large && it.splitId == null && it.description.isNotBlank() }
            .filter { bill ->
                val key = shops.keyOf(bill.description)
                val same = variable.filter { it.date >= from && shops.keyOf(it.description) == key }
                key !in known && same.size <= 2 && same.none { it.date > bill.date }
            }
            .sortedByDescending { it.amountCents }.take(2)
            .map { Insight.YearlyBill(it.description.trim(), it.amountCents, it.date, listOf(it)) }
    }

    private fun sameDays(byMonth: Map<MonthKey, List<Entry>>, full: Set<MonthKey>, today: LocalDate): Insight? {
        val month = MonthKey.of(today)
        val reference = before(month, full)
        if (today.day < 6 || reference.size < MIN_MONTHS) return null
        val isLastDay = today == month.lastDay
        val totals = reference.map { m -> byMonth[m].orEmpty().filter { isLastDay || it.date.day <= today.day }.sumOf { it.amountCents } }
        val now = byMonth[month].orEmpty()
        val usual = median(totals)
        if (now.isEmpty() || usual == 0L) return null
        return Insight.SameDays(now.sumOf { it.amountCents }, usual, now)
    }

    private fun categories(byMonth: Map<MonthKey, List<Entry>>, full: Set<MonthKey>, categories: List<Category>, month: MonthKey): List<Insight> {
        val reference = before(month, full)
        if (month !in full || reference.size < MIN_MONTHS) return emptyList()
        val byId = categories.associateBy { it.id }
        fun perCategory(m: MonthKey) = byMonth[m].orEmpty().groupBy { MonthAggregator.rootId(it.categoryId, byId) }
        val now = perCategory(month)
        val earlier = reference.map(::perCategory)
        return (now.keys + earlier.flatMap { it.keys }).toSet().mapNotNull { id ->
            val entries = now[id].orEmpty()
            val cents = entries.sumOf { it.amountCents }
            val totals = earlier.map { m -> m[id].orEmpty().sumOf { it.amountCents } }
            val usual = median(totals)
            val gap = abs(cents - usual)
            val isOutside = cents > totals.max() || cents < totals.min()
            // With nothing in half of the months, what lies in the middle was never spent.
            val isUsual = totals.count { it > 0 } * 2 > totals.size
            if (id !in byId || !isUsual || !isOutside || gap < 20_00 || gap * 100 < usual * 15) return@mapNotNull null
            Insight.CategoryMonth(id, month, cents, usual, reference.size + 1, entries)
        }.sortedByDescending { abs(it.cents - it.usualCents) }.take(3)
    }

    private fun fixedPart(byMonth: Map<MonthKey, List<Entry>>, full: Set<MonthKey>, recurring: List<Recurring>, expenses: List<Entry>, today: LocalDate): Insight? {
        val fixed = RecurringTotals.of(recurring, today).monthCents
        val reference = before(MonthKey.of(today), full)
        if (fixed <= 0 || reference.size < MIN_MONTHS) return null
        val variable = median(reference.map { m -> byMonth[m].orEmpty().sumOf { it.amountCents } })
        // The latest payment of each one.
        val active = recurring.filter { it.isActive(today) }.mapTo(HashSet()) { it.id }
        val last = expenses.filter { it.recurringId in active }.groupBy { it.recurringId }.values.map { it.last() }.sortedByDescending { it.date }
        return Insight.FixedPart(fixed, variable, last)
    }

    private fun leftOver(past: List<Entry>, full: Set<MonthKey>, thisMonth: MonthKey): Insight? {
        val byMonth = past.groupBy { MonthKey.of(it.date) }
        // Pay every two weeks makes some months look better than others, so the longest period comes first.
        val months = listOf(12, 6, 3).firstOrNull { n ->
            (1..n).all { back -> thisMonth.plus(-back).let { m -> m in full && byMonth[m].orEmpty().any { it.kind == Kind.INCOME } } }
        } ?: return null
        val entries = (1..months).flatMap { byMonth[thisMonth.plus(-it)].orEmpty() }
        val income = entries.filter { it.kind == Kind.INCOME }.sumOf { it.amountCents }
        return Insight.LeftOver(income - entries.filter { it.kind == Kind.EXPENSE }.sumOf { it.amountCents }, income, months, entries)
    }

    private fun smallPurchases(byMonth: Map<MonthKey, List<Entry>>, full: Set<MonthKey>, month: MonthKey): Insight? {
        val entries = byMonth[month].orEmpty()
        val small = entries.filter { it.amountCents < SMALL && it.splitId == null }
        val cents = small.sumOf { it.amountCents }
        if (month !in full || small.size < 8 || cents * 20 < entries.sumOf { it.amountCents }) return null
        return Insight.SmallPurchases(month, cents, SMALL, small)
    }

    private fun yearBefore(expenses: List<Entry>, full: Set<MonthKey>, thisMonth: MonthKey): Insight? {
        val now = (1..MIN_MONTHS).map { thisMonth.plus(-it) }
        val before = now.map { it.plus(-12) }
        if (!full.containsAll(now + before)) return null
        val entries = expenses.filter { MonthKey.of(it.date) in now }
        val earlier = expenses.filter { MonthKey.of(it.date) in before }
        if (entries.size < 10 || earlier.size < 10) return null
        return Insight.YearBefore(entries.sumOf { it.amountCents }, earlier.sumOf { it.amountCents }, MIN_MONTHS, entries)
    }
}
