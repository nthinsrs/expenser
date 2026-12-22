package app.expenser.domain

import kotlinx.datetime.LocalDate

/** Search and filters for the all-entries list. */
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
        val q = query.trim().lowercase()
        val tagsFound = if (q.isEmpty()) emptySet() else tags.filter { it.name.lowercase().contains(q) }.mapTo(HashSet()) { it.id }
        return entries.filter { e ->
            (kind == null || e.kind == kind) &&
                (from == null || e.date >= from) &&
                (to == null || e.date <= to) &&
                (tagId == null || tagId in e.tagIds) &&
                (rootCategoryId == null || MonthAggregator.rootId(e.categoryId, byId) == rootCategoryId) &&
                (q.isEmpty() || e.description.lowercase().contains(q) ||
                    byId[e.categoryId]?.let { c ->
                        nameOf(c).lowercase().contains(q) ||
                            c.parentId?.let(byId::get)?.let { nameOf(it).lowercase().contains(q) } == true
                    } == true ||
                    e.tagIds.any { it in tagsFound } ||
                    Money.plainMatch(e.amountCents, q))
        }.sortedByDescending { it.date }
    }
}
