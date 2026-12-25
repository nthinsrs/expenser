package app.expenser.data

import app.cash.sqldelight.Query
import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.coroutines.mapToOne
import app.cash.sqldelight.coroutines.mapToOneOrNull
import app.expenser.db.Category as CategoryRow
import app.expenser.db.Entry as EntryRow
import app.expenser.db.ExpenserDatabase
import app.expenser.db.Favourite as FavouriteRow
import app.expenser.db.Recurring as RecurringRow
import app.expenser.domain.Budgets
import app.expenser.domain.Category
import app.expenser.domain.Deposit
import app.expenser.domain.Entry
import app.expenser.domain.Favourite
import app.expenser.domain.Forecast
import app.expenser.domain.Goal
import app.expenser.domain.Kind
import app.expenser.domain.MonthAggregator
import app.expenser.domain.MonthBudgets
import app.expenser.domain.MonthKey
import app.expenser.domain.MonthOverview
import app.expenser.domain.PastBudget
import app.expenser.domain.Recurrence
import app.expenser.domain.RecurrenceRule
import app.expenser.domain.Recurring
import app.expenser.domain.Reminder
import app.expenser.domain.Reminders
import app.expenser.domain.Seed
import app.expenser.domain.Tag
import app.expenser.domain.Uuid5
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.todayIn

class StorageFullException : Exception()

class ExpenserRepository(
    private val db: ExpenserDatabase,
    private val io: CoroutineDispatcher = Dispatchers.Default,
    private val hasRoom: () -> Boolean = { true },
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val q get() = db.expenserQueries

    /** For what makes the database larger. A full phone is noticed before anything is written. */
    private fun <T> add(block: () -> T): T {
        needRoom()
        return db.transactionWithResult { block() }
    }

    private fun needRoom() {
        if (!hasRoom()) throw StorageFullException()
    }

    /** Also turns the rows into entries off the main thread: there can be thousands. */
    private fun Query<EntryRow>.asEntries(): Flow<List<Entry>> = asFlow().mapToList(io).map { rows -> rows.map { it.toDomain() } }.flowOn(io)

    val categories: Flow<List<Category>> =
        q.allCategories().asFlow().mapToList(io).map { rows -> rows.map { it.toDomain() } }

    fun entriesForMonth(month: MonthKey): Flow<List<Entry>> = entriesBetween(month.firstDay, month.lastDay)

    suspend fun entry(id: String): Entry? = withContext(io) {
        q.entryById(id).executeAsOneOrNull()?.takeIf { !it.deleted }?.toDomain()
    }

    fun entriesBetween(from: LocalDate, to: LocalDate): Flow<List<Entry>> =
        q.entriesBetween(from.toString(), to.toString()).asEntries()

    suspend fun firstEntryDate(): LocalDate? = withContext(io) { q.firstEntryDate().executeAsOneOrNull()?.MIN?.let(LocalDate::parse) }

    /**
     * The whole purchase that entry [id] is part of, the main entry first. Just the entry itself when it is not
     * split, or when its main entry is gone (deleted on another device before a backup was merged).
     */
    suspend fun purchase(id: String): List<Entry> {
        val entry = entry(id) ?: return emptyList()
        val all = entry.splitId?.let { withContext(io) { q.entriesOfSplit(it).executeAsList() } }.orEmpty().map { it.toDomain() }
        val main = all.firstOrNull { it.id == entry.splitId } ?: return listOf(entry)
        return listOf(main) + (all - main)
    }

    /**
     * Saves an entry together with the photos added to it and removed from it. With [parts] it is a split purchase:
     * [entry] is the main one, and parts saved before that are not in the list any more are deleted.
     *
     * With [repeat] it is also the first of a new recurring entry. That one goes on from [today]: earlier days get no entry,
     * they may well have one that was added by hand. The day of [entry] itself is skipped too, as it has an id of its own.
     * With the same [repeatId], saving once more changes that recurring entry and does not make another one.
     */
    suspend fun saveEntry(
        entry: Entry,
        addReceipts: List<NewReceipt> = emptyList(),
        removeReceipts: List<String> = emptyList(),
        parts: List<Entry> = emptyList(),
        repeat: RecurrenceRule? = null,
        repeatId: String = newId(),
        today: LocalDate = entry.date,
    ) = withContext(io) {
        add {
            val t = now()
            val rule = repeat?.let { Recurring(repeatId, entry.amountCents, entry.kind, entry.categoryId, entry.description, it, entry.date) }
            q.softDeleteSplit(updatedAt = t, splitId = entry.id)
            val splitId = entry.id.takeIf { parts.isNotEmpty() }
            (listOf(entry) + parts).forEach { e ->
                q.upsertEntry(
                    id = e.id,
                    amount_cents = e.amountCents,
                    kind = e.kind.dbValue,
                    category_id = e.categoryId,
                    description = e.description.trim(),
                    date = e.date.toString(),
                    recurring_id = if (rule != null && e.id == entry.id) rule.id else e.recurringId,
                    updated_at = t,
                    deleted = false,
                    split_id = splitId,
                    tag_ids = e.tagIds.joinToString(" "),
                )
            }
            removeReceipts.forEach { q.softDeleteReceipt(empty = NO_DATA, updatedAt = t, id = it) }
            // Consecutive times keep the photos in the order they were added.
            addReceipts.forEachIndexed { i, r -> q.upsertReceipt(r.id, entry.id, r.data, t + i, false) }
            if (rule != null) {
                putRule(rule)
                Recurrence.dueEntries(rule, maxOf(today, entry.date)).filter { it.date < today || it.date == entry.date }
                    .forEach { putOccurrence(it, SKIPPED_AT, deleted = true) }
                addDue(today)
            }
        }
    }

    /** Gives entries the category and the tags they have in [entries]. Nothing else about them changes. */
    suspend fun changeEntries(entries: List<Entry>) = withContext(io) {
        val t = now()
        db.transaction {
            entries.forEach { q.setEntryCategoryAndTags(categoryId = it.categoryId, tagIds = it.tagIds.joinToString(" "), updatedAt = t, id = it.id) }
        }
    }

    suspend fun deleteEntry(id: String) {
        deleteEntries(listOf(id))
    }

    /**
     * Soft delete: keeps a tombstone so a future sync can propagate it. A split purchase goes as a whole.
     * Returns all that was deleted, for [restoreEntries].
     */
    suspend fun deleteEntries(ids: List<String>): List<String> = withContext(io) {
        val t = now()
        db.transactionWithResult {
            ids.flatMap { id ->
                val row = q.entryById(id).executeAsOneOrNull()?.takeIf { !it.deleted } ?: return@flatMap emptyList()
                val purchase = row.split_id?.let { q.entriesOfSplit(it).executeAsList() }.orEmpty().map { it.id }
                if (row.split_id != null && row.split_id in purchase) {
                    q.softDeleteSplit(updatedAt = t, splitId = row.split_id)
                    purchase
                } else {
                    q.softDeleteEntry(updatedAt = t, id = id)
                    listOf(id)
                }
            }
        }
    }

    /** Undoes [deleteEntries]. One entry of a split purchase brings back all that was deleted with it. */
    suspend fun restoreEntries(ids: List<String>) = withContext(io) {
        val t = now()
        db.transaction {
            ids.forEach { id ->
                val row = q.entryById(id).executeAsOneOrNull()?.takeIf { it.deleted } ?: return@forEach
                q.undeleteEntry(updatedAt = t, id = id)
                if (row.split_id != null) q.undeleteSplit(updatedAt = t, splitId = row.split_id, deletedAt = row.updated_at)
            }
            bringBackCategories()
        }
    }

    // ---- Favourites ----

    val favourites: Flow<List<Favourite>> =
        q.allFavourites().asFlow().mapToList(io).map { rows -> rows.map { it.toDomain() } }

    /** Saves a favourite, new or not, in front of the others. */
    suspend fun putFavouriteFirst(f: Favourite) = withContext(io) {
        add { put(f, (q.allFavourites().executeAsList().minOfOrNull { it.sort_order } ?: 0) - 1) }
    }

    /** Saves a favourite where it was, also one that was deleted. */
    suspend fun saveFavourite(f: Favourite) = withContext(io) { add { put(f, f.sortOrder.toLong()) } }

    private fun put(f: Favourite, order: Long) =
        q.upsertFavourite(f.id, f.kind.dbValue, f.categoryId, f.amountCents, f.description.trim(), order, now(), false)

    suspend fun deleteFavourite(id: String) = withContext(io) { q.softDeleteFavourite(updatedAt = now(), id = id) }

    // ---- Tags ----

    val tags: Flow<List<Tag>> = q.allTags().asFlow().mapToList(io).map { rows -> rows.map { Tag(it.id, it.name) } }

    suspend fun saveTag(tag: Tag) = withContext(io) { q.upsertTag(tag.id, tag.name.trim(), now(), false) }

    /** The entries stay, without the tag. */
    suspend fun deleteTag(id: String) = withContext(io) {
        db.transaction {
            val t = now()
            q.softDeleteTag(updatedAt = t, id = id)
            q.removeTagFromEntries(id = id, updatedAt = t)
        }
    }

    /** The tags on entries dated [since] or later, the last used first. */
    suspend fun recentTagIds(since: LocalDate): List<String> = withContext(io) {
        q.recentTagIds(since.toString()).executeAsList().flatMap { it.toIds() }.distinct()
    }

    // ---- Savings goals ----

    /** The most urgent first. */
    val goals: Flow<List<Goal>> = q.goalsWithSavings().asFlow().mapToList(io).map { rows ->
        rows.map { Goal(it.id, it.name, it.target_cents, it.target_date?.let(LocalDate::parse), it.saved_cents) }
    }

    fun deposits(goalId: String): Flow<List<Deposit>> = q.depositsOfGoal(goalId).asFlow().mapToList(io).map { rows ->
        rows.map { Deposit(it.id, it.goal_id, it.amount_cents, LocalDate.parse(it.date)) }
    }

    /** What was put aside is kept apart; [Goal.savedCents] is not written. */
    suspend fun saveGoal(g: Goal) = withContext(io) { q.upsertGoal(g.id, g.name.trim(), g.targetCents, g.targetDate?.toString(), now(), false) }

    suspend fun deleteGoal(id: String) = withContext(io) { q.softDeleteGoal(updatedAt = now(), id = id) }

    suspend fun saveDeposit(d: Deposit) = withContext(io) { q.upsertDeposit(d.id, d.goalId, d.amountCents, d.date.toString(), now(), false) }

    suspend fun setDepositDeleted(id: String, deleted: Boolean) = withContext(io) { q.setDepositDeleted(deleted = deleted, updatedAt = now(), id = id) }

    // ---- Import from another app ----

    /** The ids of all entries, deleted ones too. */
    suspend fun entryIds(): Set<String> = withContext(io) { q.entryIds().executeAsList().toHashSet() }

    /** Adds what is not there yet and returns how many entries that were. Entries deleted since an earlier import stay deleted. */
    suspend fun importEntries(newCategories: List<Category>, entries: List<Entry>): Int = withContext(io) {
        add {
            val t = now()
            val known = q.entryIds().executeAsList().toHashSet()
            val added = entries.filter { it.id !in known }
            // Only the categories that these entries need. One that was deleted since an earlier import comes back.
            val used = added.mapTo(HashSet()) { it.categoryId }
            newCategories.forEach { c -> if (c.id in used) c.parentId?.let(used::add) }
            val present = q.categoryRows().executeAsList().filter { !it.deleted }.mapTo(HashSet()) { it.id }
            newCategories.filter { it.id in used && it.id !in present }.forEach { c ->
                putCategory(c, t)
            }
            added.forEach { e -> q.insertEntryIfAbsent(e.id, e.amountCents, e.kind.dbValue, e.categoryId, e.description.trim(), e.date.toString(), null, t, false) }
            added.size
        }
    }

    suspend fun descriptionSuggestions(categoryId: String, prefix: String): List<String> = withContext(io) {
        q.descriptionSuggestions(categoryId, prefix.trim()).executeAsList()
    }

    suspend fun setting(key: String): String? = withContext(io) { q.settingValue(key).executeAsOneOrNull() }

    suspend fun putSetting(key: String, value: String) = withContext(io) {
        q.upsertSetting(newId(), key, value, now())
    }

    /** Shops whose payments are not suggested as a recurring entry (any more). */
    val notRegular: Flow<Set<String>> = settingFlow(NOT_REGULAR_KEY).map { it.orEmpty().lines().toSet() - "" }

    suspend fun setNotRegular(shop: String, on: Boolean) = withContext(io) {
        db.transaction {
            val before = q.settingValue(NOT_REGULAR_KEY).executeAsOneOrNull().orEmpty().lines().filter { it.isNotEmpty() && it != shop }
            q.upsertSetting(newId(), NOT_REGULAR_KEY, (if (on) before + shop else before).joinToString("\n"), now())
        }
    }

    /** Whether the setup is still to come: nothing was ever entered here, and it was not closed before. */
    suspend fun isNew(): Boolean = withContext(io) { q.settingValue(SETUP_KEY).executeAsOneOrNull() == null } && isEmpty()

    /** Whether nothing was ever added here. */
    suspend fun isEmpty(): Boolean = withContext(io) { q.hasRows().executeAsOne() == 0L }

    private val starting = Mutex()
    private val lastStart = MutableStateFlow<LocalDate?>(null)

    /** The day that [startDay] was last done for. */
    val startedOn: StateFlow<LocalDate?> = lastStart.asStateFlow()

    /**
     * What a new day needs: the entries that are due, and less to keep. Once a day is enough, however often this is called.
     * On a full phone nothing can be added. What there is can still be looked at, and the next start tries again.
     */
    suspend fun startDay(day: LocalDate) = starting.withLock {
        if (lastStart.value == day) return@withLock
        try {
            seedIfNeeded()
        } catch (_: StorageFullException) {
        }
        try {
            dropOldReceipts()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The database needs room for a copy of the photos before it can clear them.
        }
        generateRecurring(day)
        if (hasRoom()) lastStart.value = day
    }

    /** Inserts the starter categories once per seed version. */
    suspend fun seedIfNeeded() = withContext(io) {
        val done = q.settingValue(SEED_KEY).executeAsOneOrNull()
        if (done == Seed.VERSION) return@withContext
        add {
            if (q.countCategories().executeAsOne() == 0L) {
                // Time 0: whatever a person changed elsewhere is newer than an untouched starter category.
                val t = 0L
                Seed.categories.forEach { putCategory(it, t) }
            }
            q.upsertSetting(newId(), SEED_KEY, Seed.VERSION, now())
        }
    }

    // ---- Budgets ----

    /** Sets the budget for all spending, or removes it. With [carry], what is left of it is added to the next month's. */
    suspend fun setOverallBudget(cents: Long?, carry: Boolean) = withContext(io) {
        add {
            rememberBudget(Budgets.OVERALL, q.settingValue(OVERALL_BUDGET_KEY).executeAsOneOrNull()?.toLongOrNull(), cents)
            val before = q.settingValue(BUDGET_CARRY_KEY).executeAsOneOrNull()?.let(MonthKey::parse)
            q.upsertSetting(newId(), OVERALL_BUDGET_KEY, cents?.toString().orEmpty(), now())
            q.upsertSetting(newId(), BUDGET_CARRY_KEY, Budgets.carryStart(before, carry && cents != null, today())?.text.orEmpty(), now())
        }
    }

    /** The same for one category. */
    suspend fun setBudget(category: Category, cents: Long?, carry: Boolean) =
        saveCategory(category.copy(monthlyBudgetCents = cents, carryFrom = Budgets.carryStart(category.carryFrom, carry && cents != null, today())))

    /** Keeps what a budget was before this month, so that a change does not rewrite the months before. */
    private fun rememberBudget(categoryId: String, old: Long?, new: Long?) {
        if (old == new) return
        val until = MonthKey.of(today()).plus(-1).text
        q.insertPastBudgetIfAbsent(Uuid5.from(PAST_BUDGET_NAMESPACE, "$categoryId|$until"), categoryId, until, old, now())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun budgets(month: MonthKey): Flow<MonthBudgets> {
        val past = q.allPastBudgets().asFlow().mapToList(io).map { rows ->
            rows.mapNotNull { r -> MonthKey.parse(r.until_month)?.let { PastBudget(r.category_id, it, r.amount_cents) } }
        }
        val current = MonthKey.of(today())
        val overallFrom = settingFlow(BUDGET_CARRY_KEY).map { it?.let(MonthKey::parse) }
        // Only the months that something may be left from.
        val spent = combine(categories, overallFrom) { all, from -> (all.map { it.carryFrom } + from).filterNotNull().minOrNull() }
            .distinctUntilChanged().flatMapLatest { from ->
                if (from == null || month <= from || month > current) flowOf(emptyMap())
                else q.spentPerMonth(from.firstDay.toString(), month.firstDay.toString()).asFlow().mapToList(io).map { rows ->
                    rows.groupBy { MonthKey.parse(it.month) ?: month }.mapValues { (_, r) -> r.associate { it.category_id to it.cents } }
                }
            }
        return combine(categories, settingFlow(OVERALL_BUDGET_KEY), overallFrom, past, spent) { all, overall, from, before, sums ->
            Budgets.of(month, all, overall?.toLongOrNull(), before, from, current, sums)
        }.flowOn(io)
    }

    private fun today(): LocalDate = dayOf(now())

    private fun dayOf(time: Long): LocalDate = Instant.fromEpochMilliseconds(time).toLocalDateTime(TimeZone.currentSystemDefault()).date

    val allEntries: Flow<List<Entry>> = q.allEntries().asEntries()

    /** Says when entries were changed, without reading them. */
    val entriesChanged: Flow<Unit> = q.countUpToTenEntries().asFlow().map {}

    val recurring: Flow<List<Recurring>> =
        q.allRecurring().asFlow().mapToList(io).map { rows -> rows.mapNotNull { it.toDomain() } }

    fun settingFlow(key: String): Flow<String?> = q.settingValue(key).asFlow().mapToOneOrNull(io)

    suspend fun recurringById(id: String): Recurring? = withContext(io) {
        q.recurringById(id).executeAsOneOrNull()?.toDomain()
    }

    /** Creates or updates a category (also used to archive and to set its budget). */
    suspend fun saveCategory(c: Category) = withContext(io) {
        add {
            rememberBudget(c.id, q.categoryById(c.id).executeAsOneOrNull()?.monthly_budget_cents, c.monthlyBudgetCents)
            putCategory(c, now())
        }
    }

    private fun putCategory(c: Category, updatedAt: Long) = q.upsertCategory(
        c.id, c.name, c.parentId, c.kind.dbValue, c.colour, c.icon, c.sortOrder.toLong(),
        c.archived, c.monthlyBudgetCents, updatedAt, false, c.carryFrom?.text,
    )

    /** Whether an entry, a recurring entry, a favourite or a sub-category is in this category. */
    suspend fun isCategoryUsed(id: String): Boolean = withContext(io) { q.isCategoryUsed(id).executeAsOne() }

    /** Only one that nothing uses. */
    suspend fun deleteCategory(id: String) = withContext(io) {
        db.transaction {
            if (q.isCategoryUsed(id).executeAsOne()) return@transaction
            q.softDeleteFavouritesIn(now(), id)
            q.deleteCategory(now(), id)
        }
    }

    private fun bringBackCategories() {
        q.bringBackUsedCategories(now())
        q.bringBackParents(now())
    }

    /** Persists a new order for sibling categories (index = sort order). */
    suspend fun reorderCategories(idsInOrder: List<String>) = withContext(io) {
        val t = now()
        db.transaction { idsInOrder.forEachIndexed { i, id -> q.setCategorySortOrder(i.toLong(), t, id) } }
    }

    /**
     * A new recurring entry also fills in the past from its start date. A change to one, or going on after a pause, counts
     * from [today] on (see [Recurrence.pastDates]): other days that would be new are put down as deleted, so they never appear.
     */
    suspend fun saveRecurring(r: Recurring, today: LocalDate) = withContext(io) {
        add {
            q.recurringById(r.id).executeAsOneOrNull()?.let { before ->
                addDue(today)
                moveFirst(LocalDate.parse(before.start_date), r, today)
                val added = Recurrence.pastDates(r.rule, r.startDate, r.endDate, LocalDate.parse(before.start_date), today).toSet()
                Recurrence.dueEntries(r.copy(paused = false), today.minus(1, DateTimeUnit.DAY)).filter { it.date !in added }
                    .forEach { putOccurrence(it, SKIPPED_AT, deleted = true) }
            }
            putRule(r)
            addDue(today)
        }
    }

    /** The entry that was made to repeat is there before its day comes. When [r] has none on that day any more, it goes along to the new first day. */
    private fun moveFirst(from: LocalDate, r: Recurring, today: LocalDate) {
        if (from <= today || from in Recurrence.occurrences(r.rule, r.startDate, r.endDate, from) || !q.hasEntryOn(r.id, from.toString()).executeAsOne()) return
        q.moveEntriesOf(to = r.startDate.toString(), updatedAt = now(), from = from.toString(), recurringId = r.id)
        Recurrence.dueEntries(r.copy(paused = false), r.startDate).forEach { putOccurrence(it, SKIPPED_AT, deleted = true) }
    }

    private fun putRule(r: Recurring) = q.upsertRecurring(
        r.id, r.amountCents, r.kind.dbValue, r.categoryId, r.description.trim(), r.rule.encode(),
        r.startDate.toString(), r.endDate?.toString(), r.paused, now(),
    )

    suspend fun deleteRecurring(id: String) = withContext(io) { q.softDeleteRecurring(updatedAt = now(), id = id) }

    /**
     * Creates any occurrences that are due up to [today]. Ids are UUID v5 of recurring id + date,
     * so running this again (or on another device) never duplicates, and deleted occurrences stay deleted.
     * On a full phone nothing is added. The next time catches up.
     */
    suspend fun generateRecurring(today: LocalDate) = withContext(io) {
        // Mostly there is nothing to add. Writing anyway would make every screen read everything again.
        if (rules().any { missing(it, today).isNotEmpty() } && hasRoom()) add { addDue(today) }
    }

    private fun rules(): List<Recurring> = q.allRecurring().executeAsList().mapNotNull { it.toDomain() }

    /** The entries of [r] that are due by [today] and were never added. */
    private fun missing(r: Recurring, today: LocalDate): List<Entry> {
        val due = Recurrence.dueEntries(r, today)
        val here = q.idsAmong(due.map { it.id }).executeAsList().toHashSet()
        return due.filter { it.id !in here }
    }

    private fun addDue(today: LocalDate) = rules().forEach { r ->
        missing(r, today).forEach {
            // The first one can be the entry that was made to repeat, also when both were moved to another day since.
            val isHere = it.date == r.startDate && q.hasEntryOn(r.id, it.date.toString()).executeAsOne()
            putOccurrence(it, if (isHere) SKIPPED_AT else GENERATED_AT, deleted = isHere)
        }
    }

    private fun putOccurrence(e: Entry, at: Long, deleted: Boolean) =
        q.insertEntryIfAbsent(e.id, e.amountCents, e.kind.dbValue, e.categoryId, e.description, e.date.toString(), e.recurringId, at, deleted)

    suspend fun allEntriesOnce(): List<Entry> = withContext(io) { q.allEntries().executeAsList().map { it.toDomain() } }

    /** Whether the recurring entry [id] has none after [date] yet. */
    suspend fun isLastOf(id: String, date: LocalDate): Boolean = withContext(io) {
        q.lastDateOfRecurring(id).executeAsOne().MAX.let { it == null || it <= date.toString() }
    }

    private fun skippedAfter(day: LocalDate): Set<String> = q.skippedAfter(day.toString()).executeAsList().toSet()

    private val overviews = MutableStateFlow(emptyMap<MonthKey, MonthOverview>())

    /** What [overview] said last about [month]. It can be older than the last change, and fills the page until the new one is there. */
    fun lastOverview(month: MonthKey): MonthOverview? = overviews.value[month]

    fun overview(month: MonthKey, today: LocalDate): Flow<MonthOverview> {
        val isCurrent = month == MonthKey.of(today)
        val extras = if (isCurrent) combine(recurring, favourites, goals, ::Triple) else flowOf(null)
        // The forecast looks at the months before as well.
        val from = if (isCurrent) month.plus(-Forecast.MONTHS_BACK) else month
        return combine(categories, entriesBetween(from.firstDay, month.lastDay), budgets(month), extras) { categories, entries, budgets, now ->
            val ofMonth = entries.filter { it.date >= month.firstDay }
            val summary = MonthAggregator.summarize(categories, ofMonth, budgets)
            if (now == null) return@combine MonthOverview(summary, categories, ofMonth.isNotEmpty())
            val (rules, favourites, goals) = now
            val forecast = Forecast.of(today, entries, firstEntryDate(), rules, budgets.overall?.cents, skippedAfter(today))
            MonthOverview(summary, categories, ofMonth.isNotEmpty(), forecast, favourites, goals.filter { !it.isReached })
        }.onEach { new ->
            overviews.update { all -> (all - month).entries.toList().takeLast(OVERVIEWS_KEPT - 1).associate { it.toPair() } + (month to new) }
        }.flowOn(io)
    }

    // ---- Reminders ----

    /** Budgets of [month] that are 80% used or more. */
    suspend fun budgetReminders(month: MonthKey): List<Reminder.Budget> = withContext(io) {
        Reminders.budgets(
            categories = q.allCategories().executeAsList().map { it.toDomain() },
            monthEntries = q.entriesBetween(month.firstDay.toString(), month.lastDay.toString()).executeAsList().map { it.toDomain() },
            budgets = budgets(month).first(),
            month = month,
        )
    }

    /** The budgets that [change] pushes over 80% or over the limit. */
    suspend fun budgetsCrossedBy(change: suspend () -> Unit): List<Reminder.Budget> {
        val month = MonthKey.of(Clock.System.todayIn(TimeZone.currentSystemDefault()))
        val before = budgetReminders(month)
        change()
        return Reminders.crossed(before, budgetReminders(month))
    }

    suspend fun upcomingReminders(today: LocalDate): List<Reminder.Upcoming> = withContext(io) {
        val skipped = skippedAfter(today)
        Reminders.upcoming(q.allRecurring().executeAsList().mapNotNull { it.toDomain() }, today).filter {
            Uuid5.forOccurrence(it.recurring.id, it.date.toString()) !in skipped || q.hasEntryOn(it.recurring.id, it.date.toString()).executeAsOne()
        }
    }

    suspend fun missingReminder(today: LocalDate): Reminder.Missing? = withContext(io) {
        val changed = q.lastChangeOfEntries().executeAsOne().MAX?.let(::dayOf)
        Reminders.missing(q.lastDateByHand(today.toString()).executeAsOne().MAX?.let(LocalDate::parse), changed, today)
    }

    /** The reminders among [reminders] that were not shown before. */
    suspend fun notYetReminded(reminders: List<Reminder>): List<Reminder> {
        val shown = setting(REMINDED_KEY).orEmpty().split(' ').toSet()
        return reminders.filter { it.key !in shown }
    }

    suspend fun markReminded(reminders: List<Reminder>) {
        val shown = setting(REMINDED_KEY).orEmpty().split(' ').filter { it.isNotEmpty() }
        putSetting(REMINDED_KEY, (shown + reminders.map { it.key }).distinct().takeLast(MAX_REMINDED).joinToString(" "))
    }

    suspend fun spentIn(month: MonthKey): Long = withContext(io) {
        q.entriesBetween(month.firstDay.toString(), month.lastDay.toString()).executeAsList()
            .filter { it.kind == Kind.EXPENSE.dbValue }.sumOf { it.amount_cents }
    }

    // ---- Receipt photos ----

    /** Ids of the entries that have at least one photo. */
    val entriesWithReceipts: Flow<Set<String>> =
        q.entryIdsWithReceipts().asFlow().mapToList(io).map { it.toSet() }

    suspend fun receiptIds(entryId: String): List<String> = withContext(io) { q.receiptIdsForEntry(entryId).executeAsList() }

    suspend fun receiptData(id: String): ByteArray? = withContext(io) { readReceipt(id) }

    /** For callers that are off the main thread already. */
    fun readReceipt(id: String): ByteArray? = q.receiptData(id).executeAsOneOrNull()

    /** The ids of all photos by entry. */
    suspend fun receiptsByEntry(): Map<String, List<String>> = withContext(io) {
        q.receiptsInOrder().executeAsList().groupBy({ it.entry_id }, { it.id })
    }

    /** Frees the space taken by photos of entries that were deleted a month ago or more. */
    suspend fun dropOldReceipts() = withContext(io) {
        val t = now()
        q.dropReceiptsOfDeletedEntries(empty = NO_DATA, updatedAt = t, cutoff = t - KEEP_DELETED_RECEIPTS_MS)
    }

    // ---- Backup ----

    fun backupAdvice(today: LocalDate): Flow<BackupAdvice?> = combine(
        q.countUpToTenEntries().asFlow().mapToOne(io),
        settingFlow(LAST_BACKUP_KEY),
        settingFlow(BACKUP_ADVICE_KEY),
        settingFlow(AUTO_TARGET_KEY),
        settingFlow(AUTO_FAILED_KEY),
    ) { entries, last, dismissed, target, failed ->
        BackupAdvice.of(entries.toInt(), last, dismissed, automatic = !target.isNullOrEmpty(), autoFailed = failed == "1", today)
    }

    /** Changes whenever a new backup would differ from the last one, or would be protected differently. */
    suspend fun backupState(): String = withContext(io) {
        val key = BackupKey.decode(q.settingValue(PASSWORD_KEY).executeAsOneOrNull())
        val mark = q.backupMark(BACKED_UP_SETTINGS).executeAsOne()
        "${mark.row_count} ${mark.times} ${key?.salt?.toHexString().orEmpty()}"
    }

    suspend fun exportLedger(): Ledger = withContext(io) {
        db.transactionWithResult {
            Ledger(
                schemaVersion = Ledger.SCHEMA_VERSION,
                writtenAt = now(),
                writtenBy = deviceId(),
                categories = q.categoryRows().executeAsList().map { it.toRecord() },
                entries = q.entryRows().executeAsList().map { it.toRecord() },
                recurring = q.recurringRows().executeAsList().map { it.toRecord() },
                settings = q.settingRows().executeAsList().filter { it.key in BACKED_UP_SETTINGS && !it.deleted }
                    .map { SettingRecord(it.key, it.value_, it.updated_at) },
                receipts = q.receiptRows().executeAsList().map { ReceiptRecord(it.id, it.entry_id, it.updated_at, it.deleted) },
                favourites = q.favouriteRows().executeAsList().map { it.toRecord() },
                tags = q.tagRows().executeAsList().map { TagRecord(it.id, it.name, it.updated_at, it.deleted) },
                goals = q.goalRows().executeAsList().map { GoalRecord(it.id, it.name, it.target_cents, it.target_date, it.updated_at, it.deleted) },
                deposits = q.depositRows().executeAsList().map { DepositRecord(it.id, it.goal_id, it.amount_cents, it.date, it.updated_at, it.deleted) },
                pastBudgets = q.pastBudgetRows().executeAsList()
                    .map { PastBudgetRecord(it.id, it.category_id, it.until_month, it.amount_cents, it.updated_at, it.deleted) },
            )
        }
    }

    /**
     * Restores a ledger in one transaction. [nextReceipt] returns the photos of the backup one at a time,
     * then null; a photo that is not wanted is skipped. It can be larger than what is free, so that is looked at on the way:
     * giving up still works then, when the phone is full it may not.
     */
    suspend fun importLedger(
        ledger: Ledger,
        mode: RestoreMode,
        nextReceipt: () -> Pair<String, ByteArray>? = { null },
    ): RestoreResult = withContext(io) {
        add {
            if (mode == RestoreMode.REPLACE) {
                q.clearCategories()
                q.clearEntries()
                q.clearRecurring()
                q.clearReceipts()
                q.clearFavourites()
                q.clearTags()
                q.clearGoals()
                q.clearDeposits()
                q.clearPastBudgets()
                BACKED_UP_SETTINGS.forEach { key -> q.upsertSetting(newId(), key, "", 0) }
            }
            val categoryTimes = changeTimes(q.categoryRows().executeAsList().map { it.toRecord() })
            val newCategoryTimes = changeTimes(ledger.categories)
            ledger.categories.filter { newCategoryTimes.getValue(it.id) isNewerThan categoryTimes[it.id] }.forEach { c ->
                q.upsertCategory(
                    c.id, c.name, c.parentId, c.kind, c.colour, c.icon, c.sortOrder, c.archived, c.monthlyBudgetCents,
                    c.updatedAt, c.deleted, c.carryFrom,
                )
            }
            val entryTimes = q.entryRows().executeAsList().associate { it.id to it.updated_at }
            val entries = ledger.entries.filter { it.updatedAt isNewerThan entryTimes[it.id] }
            entries.forEachIndexed { i, e ->
                if (i % 1000 == 0) needRoom()
                q.upsertEntry(
                    e.id, e.amountCents, e.kind, e.categoryId, e.description, e.date, e.recurringId, e.updatedAt, e.deleted, e.splitId,
                    e.tags.joinToString(" "),
                )
            }
            val recurringTimes = q.recurringRows().executeAsList().associate { it.id to it.updated_at }
            ledger.recurring.filter { it.updatedAt isNewerThan recurringTimes[it.id] }.forEach { r ->
                q.putRecurring(
                    r.id, r.amountCents, r.kind, r.categoryId, r.description, r.rule, r.startDate, r.endDate, r.paused,
                    r.updatedAt, r.deleted,
                )
            }
            val favouriteTimes = q.favouriteRows().executeAsList().associate { it.id to it.updated_at }
            ledger.favourites.filter { it.updatedAt isNewerThan favouriteTimes[it.id] }.forEach { f ->
                q.upsertFavourite(f.id, f.kind, f.categoryId, f.amountCents, f.description, f.sortOrder, f.updatedAt, f.deleted)
            }
            val tagTimes = q.tagRows().executeAsList().associate { it.id to it.updated_at }
            ledger.tags.filter { it.updatedAt isNewerThan tagTimes[it.id] }.forEach { q.upsertTag(it.id, it.name, it.updatedAt, it.deleted) }
            val goalTimes = q.goalRows().executeAsList().associate { it.id to it.updated_at }
            ledger.goals.filter { it.updatedAt isNewerThan goalTimes[it.id] }
                .forEach { q.upsertGoal(it.id, it.name, it.targetCents, it.targetDate, it.updatedAt, it.deleted) }
            val depositTimes = q.depositRows().executeAsList().associate { it.id to it.updated_at }
            ledger.deposits.filter { it.updatedAt isNewerThan depositTimes[it.id] }
                .forEach { q.upsertDeposit(it.id, it.goalId, it.amountCents, it.date, it.updatedAt, it.deleted) }
            val pastTimes = q.pastBudgetRows().executeAsList().associate { it.id to it.updated_at }
            ledger.pastBudgets.filter { it.updatedAt isNewerThan pastTimes[it.id] }
                .forEach { q.upsertPastBudget(it.id, it.categoryId, it.untilMonth, it.amountCents, it.updatedAt, it.deleted) }
            val settingTimes = q.settingRows().executeAsList().associate { it.key to it.updated_at }
            ledger.settings.filter { it.key in BACKED_UP_SETTINGS && it.updatedAt isNewerThan settingTimes[it.key] }
                .forEach { q.upsertSetting(newId(), it.key, it.value, it.updatedAt) }
            bringBackCategories()

            val receiptTimes = q.receiptRows().executeAsList().associate { it.id to it.updated_at }
            val (gone, wanted) = ledger.receipts.filter { it.updatedAt isNewerThan receiptTimes[it.id] }.partition { it.deleted }
            gone.forEach { q.upsertReceipt(it.id, it.entryId, NO_DATA, it.updatedAt, true) }
            val missing = wanted.associateBy { it.id }.toMutableMap()
            while (missing.isNotEmpty()) {
                needRoom()
                val (id, data) = nextReceipt() ?: break
                missing.remove(id)?.let { q.upsertReceipt(it.id, it.entryId, data, it.updatedAt, false) }
            }
            RestoreResult(
                entries = entries.count { !it.deleted },
                receipts = wanted.size - missing.size,
                missingReceipts = missing.size,
            )
        }
    }

    private infix fun Long.isNewerThan(local: Long?): Boolean = local == null || this > local

    /** A random id for this installation, so a backup says which device wrote it without naming it. */
    private fun deviceId(): String =
        q.settingValue(DEVICE_KEY).executeAsOneOrNull() ?: newId().also { q.upsertSetting(newId(), DEVICE_KEY, it, now()) }

    companion object {
        const val SEED_KEY = "seed.version"

        /** Set once the setup of a new app was finished or skipped. */
        const val SETUP_KEY = "setup.done"
        const val OVERALL_BUDGET_KEY = "budget.overall_cents"

        /** The month from which what is left of the overall budget is carried over, or empty when it is not. */
        const val BUDGET_CARRY_KEY = "budget.carry_from"
        const val LOCK_KEY = "lock.enabled"
        /** Shops that look like a regular payment but are none, one key per line. */
        private const val NOT_REGULAR_KEY = "insights.not_regular"
        const val UPDATE_AUTO_KEY = "update.auto"

        /** The version that was found and, on the next lines, what is new in it: shown once it is installed. */
        const val UPDATE_NEWS_KEY = "update.news"

        /** The version that was put off, and the day on which that was done. */
        const val UPDATE_LATER_KEY = "update.later"
        const val LAST_BACKUP_KEY = "backup.last"
        const val REMIND_BUDGETS_KEY = "remind.budgets"
        const val REMIND_RECURRING_KEY = "remind.recurring"
        const val REMIND_MISSING_KEY = "remind.missing"

        /** The key made from the owner's password (BackupKey), or empty. */
        const val PASSWORD_KEY = "backup.password_key"

        /** "1" when the password came with a restored backup. */
        const val PASSWORD_RESTORED_KEY = "backup.password_restored"

        /** Where automatic backups go, or empty. Only means something on this device. */
        const val AUTO_TARGET_KEY = "backup.auto_target"
        const val AUTO_STATE_KEY = "backup.auto_state"
        const val AUTO_FAILED_KEY = "backup.auto_failed"
        const val BACKUP_ADVICE_KEY = "backup.advice_dismissed"

        /** Keys of the reminders already shown, separated by spaces. */
        private const val REMINDED_KEY = "remind.shown"
        private const val MAX_REMINDED = 200

        /** The month on screen and two on each side, which is as far as pages are built while it is there. */
        private const val OVERVIEWS_KEPT = 5
        private val NO_DATA = ByteArray(0)

        // Times that are older than anything a person did, so that a correction wins when two phones are merged.
        private const val GENERATED_AT = 0L
        private const val SKIPPED_AT = 1L
        private const val DEVICE_KEY = "device.id"

        /** The other settings belong to one device: a backup must not switch the app lock on, for example. */
        private val BACKED_UP_SETTINGS = setOf(OVERALL_BUDGET_KEY, BUDGET_CARRY_KEY)
        private const val PAST_BUDGET_NAMESPACE = "6f1c4d92-8b3e-4a17-b5c6-0e7d1f2a9b48"
        private const val KEEP_DELETED_RECEIPTS_MS = 30L * 24 * 60 * 60 * 1000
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
    carryFrom = carry_from?.let(MonthKey::parse),
)

private fun EntryRow.toDomain() = Entry(
    id = id,
    amountCents = amount_cents,
    kind = Kind.fromDb(kind),
    categoryId = category_id,
    description = description,
    date = LocalDate.parse(date),
    recurringId = recurring_id,
    splitId = split_id,
    tagIds = tag_ids.toIds(),
)

private fun String.toIds(): List<String> = split(' ').filter { it.isNotEmpty() }

private fun FavouriteRow.toDomain() = Favourite(id, Kind.fromDb(kind), category_id, amount_cents, description, sort_order.toInt())

private fun CategoryRow.toRecord() = CategoryRecord(
    id, name, parent_id, kind, colour, icon, sort_order, archived, monthly_budget_cents, updated_at, deleted, carry_from,
)

private fun EntryRow.toRecord() = EntryRecord(
    id, amount_cents, kind, category_id, description, date, recurring_id, updated_at, deleted, split_id, tag_ids.toIds(),
)

private fun FavouriteRow.toRecord() = FavouriteRecord(
    id, kind, category_id, amount_cents, description, sort_order, updated_at, deleted,
)

private fun RecurringRow.toRecord() = RecurringRecord(
    id, amount_cents, kind, category_id, description, rule, start_date, end_date, paused, updated_at, deleted,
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
