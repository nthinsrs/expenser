package app.expenser.domain

/**
 * Starter categories. Names beginning with "@" are built-in keys that the UI translates,
 * so the starter set follows the device language. Ids are fixed UUIDs so seeding is idempotent.
 */
object Seed {
    const val VERSION = "1"

    private val keys = listOf(
        "groceries", "restaurants", "coffee", "transport", "fuel", "transit", "parking", "housing",
        "utilities", "health", "entertainment", "shopping", "subscriptions", "other", "pay", "other_income",
    )

    /** Fixed, valid UUIDs so every device seeds the same ids and a later sync can merge them. */
    fun idFor(key: String): String {
        val index = keys.indexOf(key)
        require(index >= 0) { "unknown seed key $key" }
        return "e7e5e000-0000-4000-8000-" + (index + 1).toString().padStart(12, '0')
    }

    val categories: List<Category> = listOf(
        expense("groceries", 0xFF2E9E6B, "groceries", 0),
        expense("restaurants", 0xFFF08A24, "restaurants", 1),
        expense("coffee", 0xFFB0703A, "coffee", 0, parent = "restaurants"),
        expense("transport", 0xFF3A7BDB, "transport", 2),
        expense("fuel", 0xFF3A7BDB, "fuel", 0, parent = "transport"),
        expense("transit", 0xFF3A7BDB, "transit", 1, parent = "transport"),
        expense("parking", 0xFF3A7BDB, "parking", 2, parent = "transport"),
        expense("housing", 0xFF7A5AF8, "housing", 3),
        expense("utilities", 0xFF00A3BF, "utilities", 4),
        expense("health", 0xFFE5484D, "health", 5),
        expense("entertainment", 0xFFD6409F, "entertainment", 6),
        expense("shopping", 0xFFE8B10E, "shopping", 7),
        expense("subscriptions", 0xFF5B6CFF, "subscriptions", 8),
        expense("other", 0xFF8B8D98, "other", 9),
        income("pay", 0xFF2E9E6B, "pay", 0),
        income("other_income", 0xFF00A3BF, "other_income", 1),
    )

    private fun expense(key: String, colour: Long, icon: String, order: Int, parent: String? = null) =
        Category(
            id = idFor(key),
            name = "@$key",
            parentId = parent?.let { idFor(it) },
            kind = Kind.EXPENSE,
            colour = colour,
            icon = icon,
            sortOrder = order,
        )

    private fun income(key: String, colour: Long, icon: String, order: Int) =
        Category(idFor(key), "@$key", null, Kind.INCOME, colour, icon, order)
}
