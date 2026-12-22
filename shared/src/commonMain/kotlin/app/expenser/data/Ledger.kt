package app.expenser.data

import app.expenser.domain.Budgets
import app.expenser.domain.Kind
import app.expenser.domain.MonthKey
import app.expenser.domain.RecurrenceRule
import app.expenser.domain.Seed
import kotlinx.datetime.LocalDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlin.uuid.Uuid

/** Everything a backup holds except the photos themselves. Deleted rows are included as tombstones. */
@Serializable
data class Ledger(
    @SerialName("schema_version") val schemaVersion: Int,
    @SerialName("written_at") val writtenAt: Long,
    @SerialName("written_by") val writtenBy: String,
    val categories: List<CategoryRecord>,
    val entries: List<EntryRecord>,
    val recurring: List<RecurringRecord>,
    val settings: List<SettingRecord>,
    val receipts: List<ReceiptRecord> = emptyList(),
    val favourites: List<FavouriteRecord> = emptyList(),
    val tags: List<TagRecord> = emptyList(),
    val goals: List<GoalRecord> = emptyList(),
    val deposits: List<DepositRecord> = emptyList(),
    @SerialName("past_budgets") val pastBudgets: List<PastBudgetRecord> = emptyList(),
) {
    val entryCount: Int get() = entries.count { !it.deleted }
    val receiptCount: Int get() = receipts.count { !it.deleted }

    fun encode(): String = json.encodeToString(serializer(), this)

    companion object {
        const val SCHEMA_VERSION = 1

        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

        @Serializable
        private data class Version(@SerialName("schema_version") val schemaVersion: Int)

        /** Parses and checks every row, so that a damaged file is refused before anything is written. */
        fun decode(text: String): Ledger {
            val ledger = try {
                val version = json.decodeFromString(Version.serializer(), text).schemaVersion
                if (version > SCHEMA_VERSION) throw BackupException(BackupProblem.NEWER_VERSION)
                json.decodeFromString(serializer(), text)
            } catch (_: SerializationException) {
                throw BackupException(BackupProblem.UNREADABLE)
            }
            if (!ledger.isValid()) throw BackupException(BackupProblem.UNREADABLE)
            return ledger
        }
    }

    private fun isValid(): Boolean =
        categories.all {
            isId(it.id) && isKind(it.kind) && (it.parentId == null || isId(it.parentId)) && (it.carryFrom == null || MonthKey.parse(it.carryFrom) != null)
        } &&
            entries.all {
                isId(it.id) && isKind(it.kind) && isId(it.categoryId) && it.amountCents > 0 && isDate(it.date) &&
                    (it.splitId == null || isId(it.splitId)) && it.tags.all(::isId)
            } &&
            recurring.all {
                isId(it.id) && isKind(it.kind) && isId(it.categoryId) && it.amountCents > 0 && isDate(it.startDate) &&
                    (it.endDate == null || isDate(it.endDate)) && RecurrenceRule.parse(it.rule) != null
            } &&
            receipts.all { isId(it.id) && isId(it.entryId) } &&
            favourites.all { isId(it.id) && isKind(it.kind) && isId(it.categoryId) && (it.amountCents == null || it.amountCents > 0) } &&
            tags.all { isId(it.id) } &&
            goals.all { isId(it.id) && it.targetCents > 0 && (it.targetDate == null || isDate(it.targetDate)) } &&
            deposits.all { isId(it.id) && isId(it.goalId) && isDate(it.date) } &&
            pastBudgets.all { isId(it.id) && (it.categoryId == Budgets.OVERALL || isId(it.categoryId)) && MonthKey.parse(it.untilMonth) != null }

    private fun isId(text: String) = Uuid.parseOrNull(text) != null
    private fun isKind(text: String) = Kind.entries.any { it.dbValue == text }
    private fun isDate(text: String) = LocalDate.Formats.ISO.parseOrNull(text) != null
}

@Serializable
data class CategoryRecord(
    val id: String,
    val name: String,
    @SerialName("parent_id") val parentId: String? = null,
    val kind: String,
    val colour: Long,
    val icon: String,
    @SerialName("sort_order") val sortOrder: Long,
    val archived: Boolean,
    @SerialName("monthly_budget_cents") val monthlyBudgetCents: Long? = null,
    @SerialName("updated_at") val updatedAt: Long,
    val deleted: Boolean,
    @SerialName("carry_from") val carryFrom: String? = null,
) {
    /**
     * When the row was last changed by a person. A starter category nobody touched counts as the oldest
     * possible, so a fresh install never overrules the renamed or budgeted ones in a backup.
     */
    val changedAt: Long
        get() {
            val seed = Seed.categories.firstOrNull { it.id == id } ?: return updatedAt
            val untouched = !deleted && !archived && monthlyBudgetCents == null && name == seed.name && colour == seed.colour &&
                icon == seed.icon && parentId == seed.parentId && sortOrder == seed.sortOrder.toLong()
            return if (untouched) 0 else updatedAt
        }
}

@Serializable
data class EntryRecord(
    val id: String,
    @SerialName("amount_cents") val amountCents: Long,
    val kind: String,
    @SerialName("category_id") val categoryId: String,
    val description: String,
    val date: String,
    @SerialName("recurring_id") val recurringId: String? = null,
    @SerialName("updated_at") val updatedAt: Long,
    val deleted: Boolean,
    @SerialName("split_id") val splitId: String? = null,
    val tags: List<String> = emptyList(),
)

@Serializable
data class RecurringRecord(
    val id: String,
    @SerialName("amount_cents") val amountCents: Long,
    val kind: String,
    @SerialName("category_id") val categoryId: String,
    val description: String,
    val rule: String,
    @SerialName("start_date") val startDate: String,
    @SerialName("end_date") val endDate: String? = null,
    val paused: Boolean,
    @SerialName("updated_at") val updatedAt: Long,
    val deleted: Boolean,
)

@Serializable
data class SettingRecord(
    val key: String,
    val value: String,
    @SerialName("updated_at") val updatedAt: Long,
)

@Serializable
data class ReceiptRecord(
    val id: String,
    @SerialName("entry_id") val entryId: String,
    @SerialName("updated_at") val updatedAt: Long,
    val deleted: Boolean,
)

@Serializable
data class FavouriteRecord(
    val id: String,
    val kind: String,
    @SerialName("category_id") val categoryId: String,
    @SerialName("amount_cents") val amountCents: Long? = null,
    val description: String,
    @SerialName("sort_order") val sortOrder: Long,
    @SerialName("updated_at") val updatedAt: Long,
    val deleted: Boolean,
)

@Serializable
data class TagRecord(val id: String, val name: String, @SerialName("updated_at") val updatedAt: Long, val deleted: Boolean)

@Serializable
data class GoalRecord(
    val id: String,
    val name: String,
    @SerialName("target_cents") val targetCents: Long,
    @SerialName("target_date") val targetDate: String? = null,
    @SerialName("updated_at") val updatedAt: Long,
    val deleted: Boolean,
)

@Serializable
data class DepositRecord(
    val id: String,
    @SerialName("goal_id") val goalId: String,
    @SerialName("amount_cents") val amountCents: Long,
    val date: String,
    @SerialName("updated_at") val updatedAt: Long,
    val deleted: Boolean,
)

@Serializable
data class PastBudgetRecord(
    val id: String,
    @SerialName("category_id") val categoryId: String,
    @SerialName("until_month") val untilMonth: String,
    @SerialName("amount_cents") val amountCents: Long? = null,
    @SerialName("updated_at") val updatedAt: Long,
    val deleted: Boolean,
)

enum class BackupProblem { UNREADABLE, NEWER_VERSION, WRONG_PASSWORD }

class BackupException(val problem: BackupProblem) : Exception(problem.name)

enum class RestoreMode {
    /** Keeps what is here and adds the backup to it. Where both have a row, the last change wins. */
    MERGE,

    /** Goes back to exactly what the backup holds. */
    REPLACE,
}

/** [missingReceipts] counts photos the backup lists but does not contain. */
data class RestoreResult(val entries: Int, val receipts: Int, val missingReceipts: Int)
