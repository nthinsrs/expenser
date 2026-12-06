package app.expenser.data

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.coroutines.mapToOneOrNull
import app.expenser.domain.Recurrence
import app.expenser.domain.RecurrenceRule
import app.expenser.domain.Recurring
import app.expenser.db.ExpenserDatabase
import app.expenser.domain.Category
import app.expenser.domain.Entry
import app.expenser.domain.Kind
import app.expenser.domain.MonthKey
import app.expenser.domain.Seed
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlin.time.Clock
import kotlin.uuid.Uuid
import app.expenser.db.Category as CategoryRow
import app.expenser.db.Entry as EntryRow
import app.expenser.db.Recurring as RecurringRow

class ExpenserRepository(
    private val db: ExpenserDatabase,
    private val io: CoroutineDispatcher = Dispatchers.Default,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val q get() = db.expenserQueries

    val categories: Flow<List<Category>> =
        q.allCategories().asFlow().mapToList(io).map { rows -> rows.map { it.toDomain() } }

    fun entriesForMonth(month: MonthKey): Flow<List<Entry>> =
        q.entriesBetween(month.firstDay.toString(), month.lastDay.toString())
            .asFlow().mapToList(io).map { rows -> rows.map { it.toDomain() } }

    suspend fun entry(id: String): Entry? = withContext(io) {
        q.entryById(id).executeAsOneOrNull()?.takeIf { !it.deleted }?.toDomain()
    }

    suspend fun saveEntry(entry: Entry) = withContext(io) {
        q.upsertEntry(
            id = entry.id,
            amount_cents = entry.amountCents,
            kind = entry.kind.dbValue,
            category_id = entry.categoryId,
            description = entry.description.trim(),
            date = entry.date.toString(),
            recurring_id = entry.recurringId,
            updated_at = now(),
            deleted = false,
        )
    }

    /** Soft delete: keeps a tombstone so a future sync can propagate it. */
    suspend fun deleteEntry(id: String) = withContext(io) {
        q.softDeleteEntry(updatedAt = now(), id = id)
    }

    suspend fun descriptionSuggestions(categoryId: String, prefix: String): List<String> = withContext(io) {
        q.descriptionSuggestions(categoryId, prefix.trim()).executeAsList()
    }

    suspend fun setting(key: String): String? = withContext(io) { q.settingValue(key).executeAsOneOrNull() }

    suspend fun putSetting(key: String, value: String) = withContext(io) {
        q.upsertSetting(newId(), key, value, now())
    }

    /** Inserts the starter categories once per seed version. */
    suspend fun seedIfNeeded() = withContext(io) {
        val done = q.settingValue(SEED_KEY).executeAsOneOrNull()
        if (done == Seed.VERSION) return@withContext
        db.transaction {
            if (q.countCategories().executeAsOne() == 0L) {
                val t = now()
                Seed.categories.forEach { c ->
                    q.upsertCategory(
                        c.id, c.name, c.parentId, c.kind.dbValue, c.colour, c.icon, c.sortOrder.toLong(),
                        c.archived, c.monthlyBudgetCents, t, false,
                    )
                }
            }
            q.upsertSetting(newId(), SEED_KEY, Seed.VERSION, now())
        }
    }

    /** Sets or clears the monthly budget of a category. */
    suspend fun setBudget(category: Category, budgetCents: Long?) = withContext(io) {
        q.upsertCategory(
            category.id, category.name, category.parentId, category.kind.dbValue, category.colour, category.icon,
            category.sortOrder.toLong(), category.archived, budgetCents, now(), false,
        )
    }


    // ---- Milestone 2 ----

    val allEntries: Flow<List<Entry>> =
        q.allEntries().asFlow().mapToList(io).map { rows -> rows.map { it.toDomain() } }

    val recurring: Flow<List<Recurring>> =
        q.allRecurring().asFlow().mapToList(io).map { rows -> rows.mapNotNull { it.toDomain() } }

    fun settingFlow(key: String): Flow<String?> = q.settingValue(key).asFlow().mapToOneOrNull(io)

    suspend fun recurringById(id: String): Recurring? = withContext(io) {
        q.recurringById(id).executeAsOneOrNull()?.toDomain()
    }

    /** Creates or updates a category (also used to archive and to set its budget). */
    suspend fun saveCategory(c: Category) = withContext(io) {
        q.upsertCategory(
            c.id, c.name, c.parentId, c.kind.dbValue, c.colour, c.icon, c.sortOrder.toLong(),
            c.archived, c.monthlyBudgetCents, now(), false,
        )
    }

    /** Persists a new order for sibling categories (index = sort order). */
    suspend fun reorderCategories(idsInOrder: List<String>) = withContext(io) {
        val t = now()
        db.transaction { idsInOrder.forEachIndexed { i, id -> q.setCategorySortOrder(i.toLong(), t, id) } }
    }

    suspend fun saveRecurring(r: Recurring, today: LocalDate) = withContext(io) {
        q.upsertRecurring(
            r.id, r.amountCents, r.kind.dbValue, r.categoryId, r.description.trim(), r.rule.encode(),
            r.startDate.toString(), r.endDate?.toString(), r.paused, now(),
        )
        generateRecurring(today)
    }

    suspend fun deleteRecurring(id: String) = withContext(io) { q.softDeleteRecurring(updatedAt = now(), id = id) }

    /**
     * Creates any occurrences that are due up to [today]. Ids are UUID v5 of recurring id + date,
     * so running this again (or on another device) never duplicates, and deleted occurrences stay deleted.
     */
    suspend fun generateRecurring(today: LocalDate): Int = withContext(io) {
        val rules = q.allRecurring().executeAsList().mapNotNull { it.toDomain() }
        var created = 0
        db.transaction {
            val t = now()
            rules.forEach { r ->
                Recurrence.dueEntries(r, today).forEach { e ->
                    q.insertEntryIfAbsent(
                        e.id, e.amountCents, e.kind.dbValue, e.categoryId, e.description, e.date.toString(), e.recurringId, t,
                    )
                    created++
                }
            }
        }
        created
    }

    suspend fun allEntriesOnce(): List<Entry> = withContext(io) { q.allEntries().executeAsList().map { it.toDomain() } }
    companion object {
        const val SEED_KEY = "seed.version"
        const val OVERALL_BUDGET_KEY = "budget.overall_cents"
        const val LOCK_KEY = "lock.enabled"
        const val UPDATE_AUTO_KEY = "update.auto"
        fun newId(): String = Uuid.random().toString()
    }
}

private fun CategoryRow.toDomain() = Category(
    id = id,
    name = name,
    parentId = parent_id,
    kind = Kind.fromDb(kind),
    colour = colour,
    icon = icon,
    sortOrder = sort_order.toInt(),
    archived = archived,
    monthlyBudgetCents = monthly_budget_cents,
)

private fun EntryRow.toDomain() = Entry(
    id = id,
    amountCents = amount_cents,
    kind = Kind.fromDb(kind),
    categoryId = category_id,
    description = description,
    date = LocalDate.parse(date),
    recurringId = recurring_id,
)

private fun RecurringRow.toDomain(): Recurring? {
    val parsed = RecurrenceRule.parse(rule) ?: return null
    return Recurring(
        id = id,
        amountCents = amount_cents,
        kind = Kind.fromDb(kind),
        categoryId = category_id,
        description = description,
        rule = parsed,
        startDate = LocalDate.parse(start_date),
        endDate = end_date?.let(LocalDate::parse),
        paused = paused,
    )
}
