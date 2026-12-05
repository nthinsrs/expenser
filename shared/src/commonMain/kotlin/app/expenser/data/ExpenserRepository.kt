package app.expenser.data

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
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

    companion object {
        const val SEED_KEY = "seed.version"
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
