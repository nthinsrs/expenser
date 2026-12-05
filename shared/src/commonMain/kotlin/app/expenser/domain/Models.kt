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
)

data class Entry(
    val id: String,
    val amountCents: Long,
    val kind: Kind,
    val categoryId: String,
    val description: String,
    val date: LocalDate,
    val recurringId: String? = null,
) {
    init {
        require(amountCents > 0) { "amountCents must be > 0" }
    }
}
