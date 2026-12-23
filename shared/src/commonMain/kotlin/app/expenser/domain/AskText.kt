package app.expenser.domain

import kotlinx.datetime.LocalDate

/** What [AskText] is written with, in the language of the app. "%1$s" stands for what is filled in. */
class AskWords(
    /** What the AI is asked to do. */
    val request: String,
    /** With the first and the last day. */
    val period: String,
    /** With a month. */
    val unfinished: String,
    val facts: String,
    val total: String,
    val shops: String,
    val noDescription: String,
    val eTransfers: String,
    /** With a number of purchases, and of shops. */
    val times: String,
    val rest: String,
    /** With a name and an amount. */
    val line: String,
    val date: (LocalDate) -> String,
    /** As a title, and in the middle of a line. */
    val month: (MonthKey) -> String,
    val monthInText: (MonthKey) -> String,
    val money: (Long) -> String,
    val nameOf: (Category) -> String,
)

/**
 * What was spent, as a text for an AI app: totals by category for each month and, if wanted, for each shop.
 * All the adding up is done here, because those apps are bad at it. Never anything about income, tags or photos.
 */
object AskText {
    /** ChatGPT turns a longer text into an attachment. */
    const val MAX_LENGTH = 9_000

    /** What the shops get at least, however long the rest is. */
    private const val SHOPS_LENGTH = 2_000

    /** Kept free for the last line. */
    private const val REST_LENGTH = 60
    private const val NAME_LENGTH = 60
    private val SPACES = Regex("\\s+")

    private class Shop(val name: String, val cents: Long, val count: Int, val month: MonthKey)

    /** The last [months] months with the current one, or from the first expense on. Null when nothing was spent. */
    fun of(entries: List<Entry>, categories: List<Category>, today: LocalDate, months: Int, withShops: Boolean, words: AskWords): String? {
        // Not what is planned for later this month.
        val all = entries.filter { it.kind == Kind.EXPENSE && it.date <= today }
        val last = MonthKey.of(today)
        val from = maxOf(last.plus(1 - months).firstDay, all.minOfOrNull { it.date } ?: return null)
        val expenses = all.filter { it.date >= from }
        if (expenses.isEmpty()) return null

        fun totals(title: String, list: List<Entry>): String {
            val sum = MonthAggregator.summarize(categories, list, MonthBudgets.NONE)
            val rows = sum.expenseRows.map { "- " + words.line.fill(words.nameOf(it.category), words.money(it.totalCents)) }
            return (listOf(words.line.fill(title, words.money(sum.spentCents))) + rows).joinToString("\n")
        }

        val first = MonthKey.of(from)
        val period = (0..first.monthsUntil(last)).map(first::plus)
        val byMonth = expenses.groupBy { MonthKey.of(it.date) }
        val about = listOfNotNull(
            words.period.fill(words.date(from), words.date(today)),
            words.unfinished.fill(words.month(last)).takeIf { today != last.lastDay },
            words.facts,
        )
        val parts = listOf(words.request, about.joinToString(" ")) +
            // With one month the total is the same.
            listOfNotNull(totals(words.total, expenses).takeIf { period.size > 1 }) +
            period.map { totals(words.month(it), byMonth[it].orEmpty()) }
        val text = parts.joinToString("\n\n")
        return if (withShops) text + "\n\n" + shops(expenses, categories, words, room = maxOf(MAX_LENGTH - text.length, SHOPS_LENGTH)) else text
    }

    private fun shops(expenses: List<Entry>, categories: List<Category>, words: AskWords, room: Int): String {
        val byId = categories.associateBy { it.id }
        val keys = HashMap<String, String>()
        // To whom money was sent stays out of it.
        fun key(e: Entry) = when {
            e.description.isBlank() -> words.noDescription
            Merchant.isToSomeone(e.description) -> words.eTransfers
            else -> null
        }

        val shops = expenses.groupBy { e -> keys.getOrPut(e.description) { key(e) ?: Merchant.key(e.description) } to e.categoryId }.map { (id, same) ->
            val latest = same.maxBy { it.date }
            val name = key(latest) ?: latest.description.trim().replace(SPACES, " ").take(NAME_LENGTH)
            val category = byId[id.second] ?: MonthAggregator.unknownCategory(id.second, Kind.EXPENSE)
            val path = listOfNotNull(category.parentId?.let(byId::get), category).joinToString(" › ", transform = words.nameOf)
            Shop("$name ($path)", same.sumOf { it.amountCents }, same.size, MonthKey.of(latest.date))
        }.sortedByDescending { it.cents }

        val text = StringBuilder(words.shops)
        val listed = shops.takeWhile { shop ->
            val often = if (shop.count == 1) words.monthInText(shop.month) else words.times.fill(shop.count.toString())
            val line = "\n- " + words.line.fill(shop.name, words.money(shop.cents) + ", " + often)
            (text.length + line.length <= room - REST_LENGTH).also { fits -> if (fits) text.append(line) }
        }
        val rest = shops.drop(listed.size)
        if (rest.isNotEmpty()) text.append("\n- ").append(words.line.fill(words.rest.fill(rest.size.toString()), words.money(rest.sumOf { it.cents })))
        return text.toString()
    }

    /** Only looks at the words themselves: a name can hold anything. */
    private fun String.fill(vararg values: String) = PLACE.replace(this) { values[it.groupValues[1].toInt() - 1] }

    private val PLACE = Regex("%(\\d)\\\$s")
}
