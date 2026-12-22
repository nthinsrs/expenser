package app.expenser.domain

import kotlinx.datetime.LocalDate

/** Something to save for. [savedCents] is what was put aside so far. */
data class Goal(
    val id: String,
    val name: String,
    val targetCents: Long,
    val targetDate: LocalDate? = null,
    val savedCents: Long = 0,
) {
    val missingCents: Long get() = (targetCents - savedCents).coerceAtLeast(0)
    val isReached: Boolean get() = missingCents == 0L
    val fraction: Float get() = (savedCents.toFloat() / targetCents).coerceIn(0f, 1f)

    /** What to put aside every month to get there in time, up to the dollar. Null without a date, when it has passed, or when done. */
    fun perMonthCents(today: LocalDate): Long? {
        val date = targetDate ?: return null
        if (isReached || date < today) return null
        val months = MonthKey.of(today).monthsUntil(MonthKey.of(date)).coerceAtLeast(1)
        return (missingCents + months * 100 - 1) / (months * 100) * 100
    }
}

/** Money put aside for a goal; negative when it was taken out again. */
data class Deposit(val id: String, val goalId: String, val amountCents: Long, val date: LocalDate)
