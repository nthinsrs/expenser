package app.expenser.domain

/** CSV export: one row per entry, amounts as plain decimals with a dot, UTF-8 with header. */
object Csv {
    val header = listOf("date", "kind", "amount", "category", "subcategory", "description", "tags")

    fun export(entries: List<Entry>, categories: List<Category>, tags: List<Tag> = emptyList(), nameOf: (Category) -> String): String {
        val byId = categories.associateBy { it.id }
        val tagNames = tags.associate { it.id to it.name }
        val sb = StringBuilder()
        sb.append(header.joinToString(",")).append("\r\n")
        entries.sortedWith(Entry.byDate).forEach { e ->
            val cat = byId[e.categoryId]
            val parent = cat?.parentId?.let { byId[it] }
            val top = parent ?: cat
            val sub = if (parent != null) cat else null
            val row = listOf(
                e.date.toString(),
                e.kind.dbValue,
                plainAmount(e.amountCents),
                top?.let(nameOf).orEmpty(),
                sub?.let(nameOf).orEmpty(),
                e.description,
                e.tagIds.mapNotNull(tagNames::get).joinToString("; "),
            )
            sb.append(row.joinToString(",") { escape(it) }).append("\r\n")
        }
        return sb.toString()
    }

    fun plainAmount(cents: Long): String {
        val sign = if (cents < 0) "-" else ""
        val a = kotlin.math.abs(cents)
        return "$sign${a / 100}.${(a % 100).toString().padStart(2, '0')}"
    }

    /** Quotes fields with commas, quotes or line breaks; neutralises spreadsheet formulas. */
    fun escape(field: String): String {
        var f = field
        if (f.isNotEmpty() && f[0] in "=+-@\t\r") f = "'$f"
        return if (f.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + f.replace("\"", "\"\"") + "\"" else f
    }
}
