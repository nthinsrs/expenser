package app.expenser.domain

import kotlinx.datetime.LocalDate

/** A label for entries that belong together, such as a trip or a project. */
data class Tag(val id: String, val name: String)

/** What the entries with one tag come to. [from] and [to] are the dates of the first and the last one. */
data class TagTotal(val tag: Tag, val spentCents: Long, val incomeCents: Long, val count: Int, val from: LocalDate?, val to: LocalDate?) {
    companion object {
        /** One for every tag. The one used last comes first, and those not used yet before that. */
        fun of(tags: List<Tag>, entries: List<Entry>): List<TagTotal> {
            val byTag = HashMap<String, MutableList<Entry>>()
            entries.forEach { e -> e.tagIds.forEach { byTag.getOrPut(it) { mutableListOf() } += e } }
            return tags.map { tag ->
                val list = byTag[tag.id].orEmpty()
                val (spent, earned) = list.partition { it.kind == Kind.EXPENSE }
                TagTotal(tag, spent.sumOf { it.amountCents }, earned.sumOf { it.amountCents }, list.size, list.minOfOrNull { it.date }, list.maxOfOrNull { it.date })
            }.sortedWith(compareByDescending<TagTotal> { it.to == null }.thenByDescending { it.to })
        }
    }
}
