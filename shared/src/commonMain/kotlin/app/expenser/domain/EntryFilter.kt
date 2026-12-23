package app.expenser.domain

import kotlinx.datetime.LocalDate

/** Search and filters for the all-entries list. Accents and capitals make no difference to the search. */
data class EntryFilter(
    val query: String = "",
    val kind: Kind? = null,
    /** A top-level category id; its sub-categories are included. */
    val rootCategoryId: String? = null,
    val from: LocalDate? = null,
    val to: LocalDate? = null,
    val tagId: String? = null,
) {
    fun apply(entries: List<Entry>, categories: List<Category>, tags: List<Tag> = emptyList(), nameOf: (Category) -> String): List<Entry> {
        val byId = categories.associateBy { it.id }
        val q = CsvFile.plain(query)
        val tagsFound = if (q.isEmpty()) emptySet() else tags.filter { q in CsvFile.plain(it.name) }.mapTo(HashSet()) { it.id }
        val named = if (q.isEmpty()) emptySet() else categories.filter { q in CsvFile.plain(nameOf(it)) }.mapTo(HashSet()) { it.id }
        val hasAmount = Money.matcher(q)
        return entries.filter { e ->
            (kind == null || e.kind == kind) &&
                (from == null || e.date >= from) &&
                (to == null || e.date <= to) &&
                (tagId == null || tagId in e.tagIds) &&
                (rootCategoryId == null || MonthAggregator.rootId(e.categoryId, byId) == rootCategoryId) &&
                (q.isEmpty() || e.categoryId in named || byId[e.categoryId]?.parentId in named ||
                    e.tagIds.any { it in tagsFound } || hasAmount(e.amountCents) || q in CsvFile.plain(e.description))
        }.sortedByDescending { it.date }
    }
}
