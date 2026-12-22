package app.expenser.data

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.expenser.db.ExpenserDatabase
import app.expenser.domain.Entry
import app.expenser.domain.Kind
import app.expenser.domain.MonthKey
import app.expenser.domain.RecurrenceRule
import app.expenser.domain.Recurring
import app.expenser.domain.Reminder
import app.expenser.domain.Seed
import app.expenser.domain.Uuid5
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RepositoryTest {
    private fun repo(): ExpenserRepository {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties(), ExpenserDatabase.Schema)
        return ExpenserRepository(ExpenserDatabase(driver), Dispatchers.Unconfined)
    }

    private val housing = Seed.idFor("housing")
    private val rent = Recurring(
        "11111111-2222-4333-8444-555555555555", 145000, Kind.EXPENSE, Seed.idFor("housing"), "Rent",
        RecurrenceRule(RecurrenceRule.Frequency.MONTHLY), LocalDate(2026, 10, 1),
    )

    @Test fun seedingIsIdempotent() = runBlocking {
        val r = repo()
        r.seedIfNeeded(); r.seedIfNeeded()
        assertEquals(Seed.categories.size, r.categories.first().size)
    }

    @Test fun recurringGenerationIsIdempotentAndRespectsDeletes() = runBlocking {
        val r = repo()
        r.seedIfNeeded()
        r.saveRecurring(rent, LocalDate(2026, 12, 5))
        r.generateRecurring(LocalDate(2026, 12, 5))
        var all = r.allEntriesOnce()
        assertEquals(3, all.size)
        assertTrue(all.all { it.recurringId == rent.id && it.categoryId == housing })

        // Deleting one occurrence keeps it deleted after regeneration.
        val nov = Uuid5.forOccurrence(rent.id, "2026-11-01")
        r.deleteEntry(nov)
        r.generateRecurring(LocalDate(2026, 12, 5))
        all = r.allEntriesOnce()
        assertEquals(2, all.size)
        assertNull(r.entry(nov))

        // Paused rules stop generating.
        r.saveRecurring(rent.copy(paused = true), LocalDate(2027, 3, 5))
        assertEquals(2, r.allEntriesOnce().size)
    }

    @Test fun reorderAndBudgetsPersist() = runBlocking {
        val r = repo()
        r.seedIfNeeded()
        val cats = r.categories.first()
        val groceries = cats.first { it.id == Seed.idFor("groceries") }
        r.saveCategory(groceries.copy(monthlyBudgetCents = 40000, name = "Food"))
        r.reorderCategories(listOf(Seed.idFor("other"), Seed.idFor("groceries")))
        val after = r.categories.first()
        assertEquals(40000L, after.first { it.id == groceries.id }.monthlyBudgetCents)
        assertEquals("Food", after.first { it.id == groceries.id }.name)
        assertEquals(0, after.first { it.id == Seed.idFor("other") }.sortOrder)
    }

    @Test fun settingsUpsert() = runBlocking {
        val r = repo()
        r.putSetting(ExpenserRepository.OVERALL_BUDGET_KEY, "250000")
        r.putSetting(ExpenserRepository.OVERALL_BUDGET_KEY, "300000")
        assertEquals("300000", r.setting(ExpenserRepository.OVERALL_BUDGET_KEY))
        assertEquals("300000", r.settingFlow(ExpenserRepository.OVERALL_BUDGET_KEY).first())
    }

    @Test fun suggestionsComeFromPastDescriptions() = runBlocking {
        val r = repo()
        r.seedIfNeeded()
        val g = Seed.idFor("groceries")
        listOf("Market", "Market", "Costco").forEachIndexed { i, d ->
            r.saveEntry(Entry("e$i", 100, Kind.EXPENSE, g, d, LocalDate(2026, 12, 1 + i)))
        }
        assertEquals(listOf("Market", "Costco"), r.descriptionSuggestions(g, ""))
        assertEquals(listOf("Costco"), r.descriptionSuggestions(g, "co"))
    }

    @Test fun aReminderIsShownOncePerMonthAndLevel() = runBlocking {
        val r = repo()
        r.seedIfNeeded()
        val december = MonthKey(2026, 12)
        val groceries = r.categories.first().first { it.id == Seed.idFor("groceries") }
        r.setBudget(groceries, 10000)
        assertEquals(emptyList(), r.budgetReminders(december))

        r.saveEntry(Entry("e1", 8500, Kind.EXPENSE, groceries.id, "", LocalDate(2026, 12, 3)))
        val near = r.notYetReminded(r.budgetReminders(december))
        assertEquals(listOf(false), near.map { (it as Reminder.Budget).exceeded })
        r.markReminded(near)
        assertEquals(emptyList(), r.notYetReminded(r.budgetReminders(december)))

        // Going over is news again, once.
        r.saveEntry(Entry("e2", 2000, Kind.EXPENSE, groceries.id, "", LocalDate(2026, 12, 4)))
        val over = r.notYetReminded(r.budgetReminders(december))
        assertEquals(listOf(true), over.map { (it as Reminder.Budget).exceeded })
        r.markReminded(over)
        assertEquals(emptyList(), r.notYetReminded(r.budgetReminders(december)))
        assertEquals(emptyList(), r.budgetReminders(MonthKey(2027, 1)))
    }
}
