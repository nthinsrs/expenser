package app.expenser.domain

import kotlinx.datetime.LocalDate

enum class Kind(val dbValue: String) {
    EXPENSE("expense"),
    INCOME("income");

    companion object {
        fun fromDb(value: String): Kind = entries.first { it.dbValue == value }
    }
}

data class Category(
    val id: String,
    val name: String,
    val parentId: String?,
    val kind: Kind,
    val colour: Long,
    val icon: String,
    val sortOrder: Int = 0,
    val archived: Boolean = false,
    val monthlyBudgetCents: Long? = null,
    /** The month from which unused budget moves on to the next one. Null: it does not. */
    val carryFrom: MonthKey? = null,
) {
    companion object {
        /** For a new category: the colour of its [parent], or the one of [colours] that the others of its kind use the least. */
        fun colourFor(kind: Kind, parent: Category?, others: Collection<Category>, colours: List<Long>): Long {
            if (parent != null) return parent.colour
            val used = others.filter { it.kind == kind && it.parentId == null && !it.archived }.groupingBy { it.colour }.eachCount()
            return colours.minBy { used[it] ?: 0 }
        }
    }
}

data class Entry(
    val id: String,
    val amountCents: Long,
    val kind: Kind,
    val categoryId: String,
    val description: String,
    val date: LocalDate,
    val recurringId: String? = null,
    /** The id of the main entry when a purchase is split over several categories, on the main entry too. */
    val splitId: String? = null,
    val tagIds: List<String> = emptyList(),
) {
    init {
        require(amountCents > 0) { "amountCents must be > 0" }
    }

    companion object {
        /** The oldest first, with the parts of a split purchase together and its main entry first. */
        val byDate: Comparator<Entry> = compareBy<Entry> { it.date }.thenBy { it.splitId ?: it.id }.thenBy { it.id != it.splitId }.thenBy { it.id }
    }
}

/** An entry to add again with one tap. Without an amount the form asks for it. */
data class Favourite(
    val id: String,
    val kind: Kind,
    val categoryId: String,
    val amountCents: Long?,
    val description: String,
    val sortOrder: Int = 0,
)
