package app.expenser.domain

import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlin.math.abs

/** A line of a statement that was not imported before. */
class StatementLine(
    /** Its place in the file, which stays the same when the user changes how the file is read. */
    val index: Int,
    /** The id of the entry it becomes. */
    val id: String,
    val row: ImportRow,
    /** Of the shop, readable. */
    val name: String,
    val key: String,
    /** Why it is left out unless the user ticks it. */
    val doubt: Doubt?,
    /** The entry that is probably the same purchase. */
    val twin: Entry? = null,
)

/** The lines of one shop, to choose together where they go. */
class Shop(
    val key: String,
    val kind: Kind,
    val name: String,
    val lines: List<StatementLine>,
    /** Where they probably belong. Null when nothing is known about this shop. */
    val categoryId: String?,
)

/** Works out what a statement would add to what is already there. */
object StatementPlan {
    /** A purchase reaches the statement some days after it was made. */
    private const val DAYS_LATER = 7
    private const val DAYS_EARLIER = 2

    /** The same between a file and another file of the same account, where one may give the day it was posted. */
    private const val DAYS_BETWEEN_FILES = 3

    /** [knownIds] are the ids of all entries, deleted ones too: a line that was imported before does not come back. */
    fun lines(rows: List<ImportRow>, entries: List<Entry>, knownIds: Set<String>): List<StatementLine> {
        val ids = ImportPlan.idsOf(rows)
        val idsInFile = ids.toHashSet()
        val known = rows.indices.filterTo(HashSet()) { ids[it] in knownIds }
        // A file of the same account has new lines after the known ones, and hardly any between them. The same fee can be in the
        // file of another account, though: such lines can still be ticked.
        val isOtherAccount = known.maxOfOrNull { rows[it].date }?.let { last -> rows.indices.count { it !in known && rows[it].date < last } > known.size } == true
        val again = known.filterTo(HashSet()) { isOtherAccount && rows[it].bankId == null }
        val open = rows.indices.filter { it !in known || it in again }
        val names = HashMap<String, Pair<String, String>>()
        val shops = open.associateWith { i -> names.getOrPut(rows[i].description) { Merchant.name(rows[i].description).let { it to Merchant.key(it) } } }
        // An entry that a line of this file made already is that line, and nothing else.
        val others = entries.filter { (it.splitId ?: it.id) !in idsInFile }
        val twins = twins(open.filter { rows[it].doubt != Doubt.TRANSFER && it !in again }, rows, { shops.getValue(it).second }, others)
        val byId = if (again.isEmpty()) emptyMap() else entries.associateBy { it.id }
        val used = if (again.isEmpty()) hashSetOf() else (knownIds + idsInFile).toHashSet()
        return open.map { i ->
            val (name, key) = shops.getValue(i)
            val twin = twins[i] ?: byId[ids[i]].takeIf { i in again }
            val id = if (i in again) ImportPlan.freeId(rows[i], used).also(used::add) else ids[i]
            StatementLine(i, id, rows[i], name, key, if (twin != null || i in again) Doubt.ALREADY_HERE else rows[i].doubt, twin)
        }
    }

    /** What is already there for the same amount around the same day. Every entry stands for one line only. */
    private fun twins(lines: List<Int>, rows: List<ImportRow>, keyOf: (Int) -> String, entries: List<Entry>): Map<Int, Entry> {
        if (lines.isEmpty()) return emptyMap()
        val first = rows.minOf { it.date }
        val last = rows.maxOf { it.date }
        // A split purchase is one line on the statement.
        val purchases = entries.groupBy { it.splitId ?: it.id }.values.map { parts ->
            (parts.firstOrNull { it.id == it.splitId } ?: parts.first()) to parts.sumOf { it.amountCents }
        }.groupBy({ (entry, total) -> entry.kind to total }, { it.first })
        val keys = HashMap<String, String>()

        class Pair(val line: Int, val entry: Entry, val isSameShop: Boolean, val days: Int, val isSameAmount: Boolean = true, val isInPeriod: Boolean = true)
        val recurring = entries.filter { it.recurringId != null && it.description.isNotBlank() }
        val pairs = lines.flatMap { i ->
            val row = rows[i]
            purchases[row.kind to row.cents].orEmpty().mapNotNull { e ->
                val days = e.date.daysUntil(row.date)
                if (days !in -DAYS_LATER..DAYS_LATER) return@mapNotNull null
                val isSameShop = e.description.isNotBlank() && Merchant.areAlike(keys.getOrPut(e.description) { Merchant.key(e.description) }, keyOf(i))
                val fits = if (isFromFile(e)) isSameShop && abs(days) <= DAYS_BETWEEN_FILES else days >= -DAYS_EARLIER
                if (fits) Pair(i, e, isSameShop, abs(days), isInPeriod = !isFromFile(e) || e.date in first..last) else null
            } + recurring.mapNotNull { e ->
                // The price of a subscription changes and its day moves, the recurring entry does not know that.
                val days = abs(e.date.daysUntil(row.date))
                val isNear = e.kind == row.kind && days <= DAYS_LATER && abs(e.amountCents - row.cents) * 4 <= e.amountCents
                if (isNear && Merchant.areAlike(keys.getOrPut(e.description) { Merchant.key(e.description) }, keyOf(i))) Pair(i, e, true, days, isSameAmount = e.amountCents == row.cents) else null
            }
        }.sortedWith(compareBy({ !it.isSameAmount }, { !it.isSameShop }, { it.days }))
        val used = HashSet<String>()
        val found = HashMap<Int, Entry>()
        fun match(some: List<Pair>) = some.forEach { if (it.line !in found && used.add(it.entry.id)) found[it.line] = it.entry }
        // One from last month's file is not the same as this month's coffee for the same price. But when the same period is here
        // already, from another kind of file, its first and last lines can lie just outside.
        val (inside, around) = pairs.partition { it.isInPeriod }
        match(inside)
        if (found.values.any(::isFromFile)) match(around)
        return found
    }

    /** Entries typed by hand have random ids (version 4). Imported ones have ids made from the file (version 5). */
    private fun isFromFile(e: Entry) = e.recurringId == null && e.id.getOrNull(14) == '5'

    /** Shops that nothing is known about come first, then the largest. */
    fun shops(lines: List<StatementLine>, entries: List<Entry>, categories: List<Category>): List<Shop> {
        val habits = Habits(entries, categories)
        return lines.groupBy { it.row.kind to it.key }.map { (id, list) ->
            val (kind, key) = id
            // The name written most often, as one shop can have several.
            val name = list.groupingBy { it.name }.eachCount().maxBy { it.value }.key
            Shop(key, kind, name, list, habits.categoryFor(key, kind))
        }.sortedWith(compareBy<Shop>({ it.kind }, { it.categoryId != null }).thenByDescending { s -> s.lines.sumOf { it.row.cents } })
    }

    /** Where the lines go that nothing is known about. */
    fun fallback(kind: Kind, categories: List<Category>): Category? {
        val open = categories.filter { it.kind == kind && !it.archived }
        return open.firstOrNull { it.id == Seed.idFor(if (kind == Kind.EXPENSE) "other" else "other_income") }
            ?: open.filter { it.parentId == null }.maxByOrNull { it.sortOrder }
    }

    fun entry(line: StatementLine, shopName: String, categoryId: String) =
        Entry(line.id, line.row.cents, line.row.kind, categoryId, shopName, line.row.date)

    /** Where the user puts each shop: the choices made earlier, or else what the shop is known for. */
    private class Habits(entries: List<Entry>, private val categories: List<Category>) {
        private val open = categories.filter { !it.archived }.associateBy { it.id }
        private val chosen: Map<Kind, Map<String, String>>

        init {
            val keys = HashMap<String, String>()
            val fallbacks = Kind.entries.mapNotNull { fallback(it, categories)?.id }
            chosen = entries.filter { it.splitId == null && it.description.isNotBlank() && it.categoryId in open }
                .groupBy { it.kind }
                .mapValues { (_, list) ->
                    list.groupBy { keys.getOrPut(it.description) { Merchant.key(it.description) } }.mapValues { (_, same) ->
                        // The usual one of the last few, and the latest when they are all different.
                        val last = same.sortedByDescending { it.date }.take(5).map { it.categoryId }
                        // Where unknown shops go was never a choice, unless it came after another one.
                        val recent = if (last.first() in fallbacks) last else last.filter { it !in fallbacks }
                        recent.maxBy { id -> recent.count { it == id } }
                    }
                }
        }

        fun categoryFor(key: String, kind: Kind): String? {
            val mine = chosen[kind].orEmpty()
            mine[key]?.let { return it }
            // "Costco" and "Costco Gas" are alike, but not the same kind of shop.
            val known = Merchant.usualCategory(key, kind)
            fun isOther(shop: String) = known != null && Merchant.usualCategory(shop, kind).let { it != null && it != known }
            mine.keys.filter { Merchant.areAlike(it, key) && !isOther(it) }.maxByOrNull { it.length }?.let { return mine[it] }
            val usual = known ?: return null
            // A starter category that was deleted leaves the one it belonged to.
            val seed = Seed.categories.first { it.id == Seed.idFor(usual) }
            return listOfNotNull(seed.id, seed.parentId).firstOrNull { it in open }
        }
    }
}
