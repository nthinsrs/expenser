package app.expenser.data

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.coroutines.mapToOne
import app.cash.sqldelight.coroutines.mapToOneOrNull
import app.expenser.domain.Recurrence
import app.expenser.domain.RecurrenceRule
import app.expenser.domain.Recurring
import app.expenser.db.ExpenserDatabase
import app.expenser.domain.Category
import app.expenser.domain.Entry
import app.expenser.domain.Favourite
import app.expenser.domain.Forecast
import app.expenser.domain.Kind
import app.expenser.domain.MonthKey
import app.expenser.domain.Reminder
import app.expenser.domain.Reminders
import app.expenser.domain.Seed
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import kotlin.time.Clock
import kotlin.uuid.Uuid
import app.expenser.db.Category as CategoryRow
import app.expenser.db.Entry as EntryRow
import app.expenser.db.Favourite as FavouriteRow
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

    fun entriesBetween(from: LocalDate, to: LocalDate): Flow<List<Entry>> =
        q.entriesBetween(from.toString(), to.toString()).asFlow().mapToList(io).map { rows -> rows.map { it.toDomain() } }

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
     */
    suspend fun saveEntry(
        entry: Entry,
        addReceipts: List<NewReceipt> = emptyList(),
        removeReceipts: List<String> = emptyList(),
        parts: List<Entry> = emptyList(),
    ) = withContext(io) {
        db.transaction {
            val t = now()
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
                    recurring_id = e.recurringId,
                    updated_at = t,
                    deleted = false,
                    split_id = splitId,
                )
            }
            removeReceipts.forEach { q.softDeleteReceipt(empty = NO_DATA, updatedAt = t, id = it) }
            // Consecutive times keep the photos in the order they were added.
            addReceipts.forEachIndexed { i, r -> q.upsertReceipt(r.id, entry.id, r.data, t + i, false) }
        }
    }

    /** Soft delete: keeps a tombstone so a future sync can propagate it. A split purchase goes as a whole. */
    suspend fun deleteEntry(id: String) {
        val all = purchase(id)
        withContext(io) {
            val t = now()
            if (all.size > 1) q.softDeleteSplit(updatedAt = t, splitId = all.first().id) else q.softDeleteEntry(updatedAt = t, id = id)
        }
    }

    /** Undoes [deleteEntry]. */
    suspend fun restoreEntry(id: String) = withContext(io) {
        db.transaction {
            val row = q.entryById(id).executeAsOneOrNull() ?: return@transaction
            val t = now()
            q.undeleteEntry(updatedAt = t, id = id)
            if (row.split_id != null) q.undeleteSplit(updatedAt = t, splitId = row.split_id, deletedAt = row.updated_at)
        }
    }

    // ---- Favourites ----

    val favourites: Flow<List<Favourite>> =
        q.allFavourites().asFlow().mapToList(io).map { rows -> rows.map { it.toDomain() } }

    /** Saves a favourite, new or not, in front of the others. */
    suspend fun putFavouriteFirst(f: Favourite) = withContext(io) {
        val first = q.allFavourites().executeAsList().minOfOrNull { it.sort_order } ?: 0
        q.upsertFavourite(f.id, f.kind.dbValue, f.categoryId, f.amountCents, f.description.trim(), first - 1, now(), false)
    }

    suspend fun deleteFavourite(id: String) = withContext(io) { q.softDeleteFavourite(updatedAt = now(), id = id) }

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
                // Time 0: whatever a person changed elsewhere is newer than an untouched starter category.
                val t = 0L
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

    /** What the month of [today] will probably come to. */
    fun forecast(today: LocalDate): Flow<Forecast> {
        val month = MonthKey.of(today)
        return combine(
            entriesBetween(month.plus(-Forecast.MONTHS_BACK).firstDay, month.lastDay), recurring, settingFlow(OVERALL_BUDGET_KEY),
        ) { entries, rules, budget -> Forecast.of(today, entries, firstEntryDate(), rules, budget?.toLongOrNull()) }.flowOn(io)
    }

    // ---- Reminders ----

    /** Budgets of [month] that are 80% used or more. */
    suspend fun budgetReminders(month: MonthKey): List<Reminder.Budget> = withContext(io) {
        Reminders.budgets(
            categories = q.allCategories().executeAsList().map { it.toDomain() },
            monthEntries = q.entriesBetween(month.firstDay.toString(), month.lastDay.toString()).executeAsList().map { it.toDomain() },
            overallCents = q.settingValue(OVERALL_BUDGET_KEY).executeAsOneOrNull()?.toLongOrNull(),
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
        Reminders.upcoming(q.allRecurring().executeAsList().mapNotNull { it.toDomain() }, today)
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
        q.countEntries().asFlow().mapToOne(io),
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
        val changed = q.lastChange(BACKED_UP_SETTINGS).executeAsOneOrNull()?.MAX ?: 0
        "$changed ${key?.salt?.toHexString().orEmpty()}"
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
            )
        }
    }

    /**
     * Restores a ledger in one transaction. [nextReceipt] returns the photos of the backup one at a time,
     * then null; a photo that is not wanted is skipped.
     */
    suspend fun importLedger(
        ledger: Ledger,
        mode: RestoreMode,
        nextReceipt: () -> Pair<String, ByteArray>? = { null },
    ): RestoreResult = withContext(io) {
        db.transactionWithResult {
            if (mode == RestoreMode.REPLACE) {
                q.clearCategories()
                q.clearEntries()
                q.clearRecurring()
                q.clearReceipts()
                q.clearFavourites()
                BACKED_UP_SETTINGS.forEach { key -> q.upsertSetting(newId(), key, "", 0) }
            }
            val categoryTimes = q.categoryRows().executeAsList().associate { it.id to it.toRecord().changedAt }
            ledger.categories.filter { it.changedAt isNewerThan categoryTimes[it.id] }.forEach { c ->
                q.upsertCategory(
                    c.id, c.name, c.parentId, c.kind, c.colour, c.icon, c.sortOrder, c.archived, c.monthlyBudgetCents,
                    c.updatedAt, c.deleted,
                )
            }
            val entryTimes = q.entryRows().executeAsList().associate { it.id to it.updated_at }
            val entries = ledger.entries.filter { it.updatedAt isNewerThan entryTimes[it.id] }
            entries.forEach { e ->
                q.upsertEntry(
                    e.id, e.amountCents, e.kind, e.categoryId, e.description, e.date, e.recurringId, e.updatedAt, e.deleted, e.splitId,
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
            val settingTimes = q.settingRows().executeAsList().associate { it.key to it.updated_at }
            ledger.settings.filter { it.key in BACKED_UP_SETTINGS && it.updatedAt isNewerThan settingTimes[it.key] }
                .forEach { q.upsertSetting(newId(), it.key, it.value, it.updatedAt) }

            val receiptTimes = q.receiptRows().executeAsList().associate { it.id to it.updated_at }
            val (gone, wanted) = ledger.receipts.filter { it.updatedAt isNewerThan receiptTimes[it.id] }.partition { it.deleted }
            gone.forEach { q.upsertReceipt(it.id, it.entryId, NO_DATA, it.updatedAt, true) }
            val missing = wanted.associateBy { it.id }.toMutableMap()
            while (missing.isNotEmpty()) {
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
        const val OVERALL_BUDGET_KEY = "budget.overall_cents"
        const val LOCK_KEY = "lock.enabled"
        const val UPDATE_AUTO_KEY = "update.auto"
        const val LAST_BACKUP_KEY = "backup.last"
        const val REMIND_BUDGETS_KEY = "remind.budgets"
        const val REMIND_RECURRING_KEY = "remind.recurring"

        /** The key made from the owner's password (BackupKey), or empty. */
        const val PASSWORD_KEY = "backup.password_key"

        /** Where automatic backups go, or empty. Only means something on this device. */
        const val AUTO_TARGET_KEY = "backup.auto_target"
        const val AUTO_STATE_KEY = "backup.auto_state"
        const val AUTO_FAILED_KEY = "backup.auto_failed"
        const val BACKUP_ADVICE_KEY = "backup.advice_dismissed"

        /** Keys of the reminders already shown, separated by spaces. */
        private const val REMINDED_KEY = "remind.shown"
        private const val MAX_REMINDED = 200
        private val NO_DATA = ByteArray(0)
        private const val DEVICE_KEY = "device.id"

        /** The other settings belong to one device: a backup must not switch the app lock on, for example. */
        private val BACKED_UP_SETTINGS = setOf(OVERALL_BUDGET_KEY)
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
)

private fun FavouriteRow.toDomain() = Favourite(id, Kind.fromDb(kind), category_id, amount_cents, description, sort_order.toInt())

private fun CategoryRow.toRecord() = CategoryRecord(
    id, name, parent_id, kind, colour, icon, sort_order, archived, monthly_budget_cents, updated_at, deleted,
)

private fun EntryRow.toRecord() = EntryRecord(
    id, amount_cents, kind, category_id, description, date, recurring_id, updated_at, deleted, split_id,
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
