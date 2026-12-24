package app.expenser.domain

import kotlinx.datetime.LocalDate

/** Where each group of imported rows goes. */
object ImportPlan {
    /** What other apps call the starter categories. */
    private val known = mapOf(
        "groceries" to listOf("grocery", "food", "nourriture", "alimentation", "epicerie", "courses", "supermarket", "supermarche"),
        "restaurants" to listOf("restaurant", "eating out", "dining", "dining out", "restos", "sorties au restaurant"),
        "coffee" to listOf("cafe", "cafes", "coffee"),
        "transport" to listOf("transportation", "transports", "car", "voiture", "auto", "taxi"),
        "fuel" to listOf("gas", "gasoline", "essence", "carburant"),
        "transit" to listOf("bus", "metro", "public transport", "transport en commun"),
        "housing" to listOf("house", "home", "rent", "maison", "logement", "loyer"),
        "utilities" to listOf("bills", "factures", "communications", "phone", "telephone", "electricity", "electricite"),
        "health" to listOf("medical", "pharmacy", "sante", "pharmacie", "soins"),
        "entertainment" to listOf("fun", "leisure", "loisirs", "divertissement", "divertissements"),
        "shopping" to listOf("clothes", "clothing", "vetements", "achats", "magasinage"),
        "subscriptions" to listOf("subscription", "abonnement", "abonnements"),
        "other" to listOf("others", "misc", "miscellaneous", "autre", "autres", "divers", ""),
        "pay" to listOf("salary", "salaire", "paie", "wages", "paycheck"),
        "other_income" to listOf("other", "others", "income", "deposits", "deposit", "autre", "autres", "revenu", "revenus", "depot", "depots", ""),
    ).mapKeys { Seed.idFor(it.key) }

    /** The category that [group] most likely means, or null to make a new one. */
    fun match(group: ImportGroup, categories: List<Category>, nameOf: (Category) -> String): Category? {
        val open = categories.filter { it.kind == group.kind && !it.archived }
        val name = CsvFile.plain(group.category)
        val sub = CsvFile.plain(group.subcategory)
        val top = open.filter { CsvFile.plain(nameOf(it)) == name }.minByOrNull { if (it.parentId == null) 0 else 1 }
            ?: open.firstOrNull { name in known[it.id].orEmpty() }
        if (sub.isEmpty() || sub == name) return top
        return open.firstOrNull { it.parentId != null && it.parentId == top?.id && (CsvFile.plain(nameOf(it)) == sub || sub in known[it.id].orEmpty()) }
    }

    class Result(val newCategories: List<Category>, val entries: List<Entry>)

    /**
     * Makes the entries. Groups without a category in [targets] get a new one. The ids come from what is in the file,
     * so importing it again adds nothing twice.
     */
    fun build(
        rows: List<ImportRow>, targets: Map<ImportGroup, String>, categories: List<Category>, colours: List<Long>, nameOf: (Category) -> String,
        /** Places of rows that are not wanted. */
        leaveOut: Set<Int> = emptySet(),
    ): Result {
        val created = LinkedHashMap<String, Category>()

        fun create(kind: Kind, name: String, parent: Category?): Category {
            val id = Uuid5.from(NAMESPACE, "category|${kind.dbValue}|${parent?.id.orEmpty()}|${CsvFile.plain(name)}")
            return created.getOrPut(id) {
                val siblings = categories.count { it.kind == kind && it.parentId == parent?.id } + created.values.count { it.kind == kind && it.parentId == parent?.id }
                Category(id, name, parent?.id, kind, Category.colourFor(kind, parent, categories + created.values, colours), "label", siblings)
            }
        }

        fun categoryFor(group: ImportGroup): String = targets[group] ?: run {
            val name = group.category.ifBlank { "?" }
            if (group.subcategory.isBlank()) return@run create(group.kind, name, null).id
            val parent = match(group.copy(subcategory = ""), categories, nameOf)?.takeIf { it.parentId == null } ?: create(group.kind, name, null)
            create(group.kind, group.subcategory, parent).id
        }

        val ids = idsOf(rows)
        val entries = rows.indices.filter { it !in leaveOut }.map { i ->
            rows[i].let { r -> Entry(ids[i], r.cents, r.kind, categoryFor(r.group), r.description, r.date) }
        }
        return Result(created.values.toList(), entries)
    }

    /** [imported] came in with the same file before, [likely] has an entry of the same day and amount. By place in the list of rows. */
    class Here(val imported: Set<Int>, val likely: Map<Int, Entry>)

    /** What is here already. [knownIds] are the ids of all entries, deleted ones too. */
    fun alreadyHere(rows: List<ImportRow>, entries: List<Entry>, knownIds: Set<String>): Here {
        val ids = idsOf(rows)
        val idsInFile = ids.toHashSet()
        val imported = rows.indices.filterTo(HashSet()) { ids[it] in knownIds }
        val others = entries.filter { (it.splitId ?: it.id) !in idsInFile }
        val likely = HashMap<Int, Entry>()

        // Every entry stands for one row only.
        fun match(open: Map<Triple<LocalDate, Kind, Long>, MutableList<Entry>>, isTwin: (ImportRow, Entry) -> Boolean) = rows.forEachIndexed { i, r ->
            if (i in imported || i in likely) return@forEachIndexed
            val there = open[Triple(r.date, r.kind, r.cents)] ?: return@forEachIndexed
            val twin = there.indexOfFirst { isTwin(r, it) }
            if (twin >= 0) likely[i] = there.removeAt(twin)
        }

        val single = others.groupByTo(HashMap()) { Triple(it.date, it.kind, it.amountCents) }
        match(single) { row, entry -> CsvFile.plain(entry.description) == CsvFile.plain(row.description) }
        match(single) { _, _ -> true }
        // Our own export has a row for each part of a split purchase, another app has one for all of it.
        val used = likely.values.mapNotNullTo(HashSet()) { it.splitId }
        val whole = others.filter { it.splitId != null && it.splitId !in used }.groupBy { it.splitId }.values.map { parts ->
            (parts.firstOrNull { it.id == it.splitId } ?: parts.first()) to parts.sumOf { it.amountCents }
        }.groupByTo(HashMap(), { (main, total) -> Triple(main.date, main.kind, total) }, { it.first })
        match(whole) { _, _ -> true }
        return Here(imported, likely)
    }

    /** The same line of a file always gets the same id. */
    fun idsOf(rows: List<ImportRow>): List<String> {
        val seen = HashMap<String, Int>()
        return rows.map { r ->
            val content = contentOf(r)
            // Two coffees on the same day are two entries.
            val nth = (seen[content] ?: 0) + 1
            seen[content] = nth
            Uuid5.from(NAMESPACE, "$content|$nth")
        }
    }

    /** For a line that looks like one that was imported before, but is another purchase. */
    fun freeId(row: ImportRow, used: Set<String>): String =
        generateSequence(1) { it + 1 }.map { Uuid5.from(NAMESPACE, "${contentOf(row)}|$it") }.first { it !in used }

    private fun contentOf(r: ImportRow): String =
        if (r.bankId != null) listOf("bank", r.bankId, r.date, r.kind.dbValue, r.cents).joinToString("|")
        // Two statements can each have a bus ticket of the same day. The day it was posted tells them apart.
        else (listOf(r.date, r.kind.dbValue, r.cents, r.category, r.subcategory, r.description) + listOfNotNull(r.posted)).joinToString("|")

    private const val NAMESPACE = "6f1c1f0e-6a55-4d0c-9d52-6c1f0c2f4b7a"
}
