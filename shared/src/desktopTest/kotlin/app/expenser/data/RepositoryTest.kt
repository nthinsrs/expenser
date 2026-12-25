package app.expenser.data

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.expenser.db.ExpenserDatabase
import app.expenser.domain.Budget
import app.expenser.domain.Category
import app.expenser.domain.CsvFile
import app.expenser.domain.Deposit
import app.expenser.domain.Entry
import app.expenser.domain.EntryFilter
import app.expenser.domain.Favourite
import app.expenser.domain.Goal
import app.expenser.domain.ImportPlan
import app.expenser.domain.Kind
import app.expenser.domain.MonthKey
import app.expenser.domain.RecurrenceRule
import app.expenser.domain.Recurring
import app.expenser.domain.Reminder
import app.expenser.domain.Seed
import app.expenser.domain.Tag
import app.expenser.domain.Uuid5
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.number

class RepositoryTest {
    private fun repo(clock: () -> Long = { 100 }): ExpenserRepository {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties(), ExpenserDatabase.Schema)
        return ExpenserRepository(ExpenserDatabase(driver), Dispatchers.Unconfined, now = clock)
    }

    private val housing = Seed.idFor("housing")
    private val rent = Recurring(
        "11111111-2222-4333-8444-555555555555", 145000, Kind.EXPENSE, Seed.idFor("housing"), "Rent",
        RecurrenceRule(RecurrenceRule.Frequency.MONTHLY), LocalDate(2026, 10, 1),
    )

    /** Every screen reads again when an entry is written, so a start with nothing to add must not write one. */
    @Test fun aStartWithNothingDueWritesNothing() = runBlocking {
        val r = repo()
        r.saveRecurring(rent, LocalDate(2026, 12, 1))
        val day = LocalDate(2027, 2, 3)
        r.startDay(day)
        assertEquals(day, r.startedOn.value)
        val before = r.allEntriesOnce()
        var changes = 0
        val listening = launch(Dispatchers.Unconfined) { r.entriesChanged.collect { changes++ } }
        r.generateRecurring(day)
        r.startDay(day)
        assertEquals(1, changes, "only what one hears at first")
        r.startDay(LocalDate(2027, 3, 3))
        listening.cancel()
        assertEquals(before.size + 1, r.allEntriesOnce().size)
    }

    /** One that was deleted has an id of its own, too, and must not come back. */
    @Test fun aDeletedOccurrenceIsNotMissing() = runBlocking {
        val r = repo()
        r.saveRecurring(rent, LocalDate(2026, 12, 1))
        val day = LocalDate(2027, 2, 3)
        r.startDay(day)
        val last = r.allEntriesOnce().maxBy { it.date }
        r.deleteEntry(last.id)
        r.generateRecurring(day)
        assertNull(r.entry(last.id))
    }

    @Test fun theLastOverviewsAreKept() = runBlocking {
        val r = repo()
        r.seedIfNeeded()
        val today = LocalDate(2026, 12, 23)
        val month = MonthKey.of(today)
        assertNull(r.lastOverview(month))
        r.saveEntry(Entry("00000000-0000-4000-9000-000000000001", 500, Kind.EXPENSE, housing, "", today))
        r.saveEntry(Entry("00000000-0000-4000-9000-000000000002", 700, Kind.EXPENSE, housing, "", LocalDate(2026, 11, 30)))
        assertEquals(500, r.overview(month, today).first().summary.spentCents, "without the months that only the forecast needs")
        assertEquals(500, r.lastOverview(month)?.summary?.spentCents)
        val earlier = r.overview(month.plus(-1), today).first()
        assertEquals(700, earlier.summary.spentCents)
        assertNull(earlier.forecast)
        assertFalse(r.overview(month.plus(-2), today).first().hasEntries)
        r.overview(month.plus(1), today).first()
        r.overview(month.plus(2), today).first()
        assertEquals(500, r.lastOverview(month)?.summary?.spentCents, "also after a look at the months beside it")
        r.overview(month.plus(3), today).first()
        assertNull(r.lastOverview(month), "not all of them for good")
    }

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
        r.saveRecurring(rent.copy(paused = true), LocalDate(2026, 12, 5))
        r.generateRecurring(LocalDate(2027, 3, 5))
        assertEquals(2, r.allEntriesOnce().size)
    }

    @Test fun repeatingAnEntryGoesOnFromToday() = runBlocking {
        val monthly = RecurrenceRule(RecurrenceRule.Frequency.MONTHLY)
        val today = LocalDate(2026, 12, 20)
        /** Saves one entry on [date] that repeats, and gives back the days of all entries up to [until], with the ids of the first. */
        suspend fun days(date: LocalDate, until: LocalDate): List<LocalDate> {
            val r = repo()
            r.seedIfNeeded()
            val entry = Entry("99999999-2222-4333-8444-555555555555", 1500, Kind.EXPENSE, housing, "Music", date)
            r.saveEntry(entry)
            r.saveEntry(entry, repeat = monthly, today = today)
            val rule = r.recurring.first().single()
            assertEquals(rule.id, r.entry(entry.id)?.recurringId)
            assertEquals(listOf(1500L, date, "Music", housing), listOf(rule.amountCents, rule.startDate, rule.description, rule.categoryId))
            r.generateRecurring(until)
            // Changing the rule later does not bring anything back either.
            r.saveRecurring(rule.copy(amountCents = 1600), until)
            return r.allEntriesOnce().onEach { assertEquals(rule.id, it.recurringId) }.map { it.date }.sorted()
        }
        assertEquals(listOf(LocalDate(2026, 12, 20), LocalDate(2027, 1, 20)), days(today, LocalDate(2027, 2, 1)))
        // November and the 5th of December may have been added by hand.
        assertEquals(listOf(LocalDate(2026, 10, 5), LocalDate(2027, 1, 5)), days(LocalDate(2026, 10, 5), LocalDate(2027, 2, 1)))
        // Due today.
        assertEquals(listOf(LocalDate(2026, 11, 20), LocalDate(2026, 12, 20)), days(LocalDate(2026, 11, 20), today))
        assertEquals(listOf(LocalDate(2026, 12, 28), LocalDate(2027, 1, 28)), days(LocalDate(2026, 12, 28), LocalDate(2027, 2, 1)))
    }

    private val music = Entry("99999999-2222-4333-8444-555555555555", 1500, Kind.EXPENSE, housing, "Music", LocalDate(2026, 12, 28))

    /** An entry of December 28 that repeats, saved on [today]. */
    private suspend fun withMusic(today: LocalDate): ExpenserRepository = repo().also {
        it.seedIfNeeded()
        it.saveEntry(music, repeat = RecurrenceRule(RecurrenceRule.Frequency.MONTHLY), repeatId = "rule", today = today)
    }

    @Test fun aRepeatedEntryThatMovedIsNeitherPlannedNorAnnouncedTwice() = runBlocking {
        val today = LocalDate(2026, 12, 23)
        val r = withMusic(today)
        val dayBefore = LocalDate(2026, 12, 27)
        suspend fun ExpenserRepository.planned() = overview(MonthKey.of(today), today).first().forecast?.plannedCents
        assertEquals(1500, r.planned())
        assertEquals("Music", r.upcomingReminders(dayBefore).single().recurring.description)
        val moved = checkNotNull(r.entry(music.id))
        r.saveEntry(moved.copy(date = today))
        assertEquals(0, r.planned())
        assertEquals(emptyList(), r.upcomingReminders(dayBefore))
        r.saveEntry(moved.copy(date = LocalDate(2026, 12, 30)))
        assertEquals(1500, r.planned())
        r.deleteEntry(music.id)
        assertEquals(0, r.planned())
        assertEquals(1, r.upcomingReminders(LocalDate(2027, 1, 27)).size)
    }

    @Test fun theFirstEntryAndItsRuleCanBothMove() = runBlocking {
        val today = LocalDate(2026, 12, 23)
        for (ruleFirst in listOf(true, false)) for (day in listOf(LocalDate(2026, 12, 30), today)) {
            val r = withMusic(today)
            val changes: List<suspend () -> Unit> = listOf(
                { r.saveRecurring(checkNotNull(r.recurringById("rule")).copy(startDate = day), today) },
                { r.saveEntry(checkNotNull(r.entry(music.id)).copy(date = day)) },
            )

            (if (ruleFirst) changes else changes.reversed()).forEach { it() }
            r.generateRecurring(LocalDate(2027, 1, 2))
            assertEquals(listOf(music.id to day), r.allEntriesOnce().map { it.id to it.date })
        }
    }

    @Test fun theFirstEntryMovesAlongWithItsRule() = runBlocking {
        val today = LocalDate(2026, 12, 23)
        for (day in listOf(LocalDate(2026, 12, 26), LocalDate(2026, 12, 30), today, LocalDate(2026, 12, 21))) {
            val r = withMusic(today)
            r.saveRecurring(checkNotNull(r.recurringById("rule")).copy(startDate = day), today)
            assertEquals(day, r.entry(music.id)?.date)
            assertEquals(if (day > today) 1500L else 0L, r.overview(MonthKey.of(today), today).first().forecast?.plannedCents, "$day")
            val next = LocalDate(2027, 1, day.day)
            r.generateRecurring(next)
            assertEquals(listOf(day, next), r.allEntriesOnce().map { it.date }.sorted())
        }
        // All parts of a split purchase go along.
        val split = withMusic(today)
        val part = Entry("99999999-2222-4333-8444-666666666666", 500, Kind.EXPENSE, housing, "", music.date)
        split.saveEntry(checkNotNull(split.entry(music.id)).copy(amountCents = 1000), parts = listOf(part))
        split.saveRecurring(checkNotNull(split.recurringById("rule")).copy(startDate = LocalDate(2026, 12, 30)), today)
        assertEquals(mapOf(music.id to 30, part.id to 30), split.allEntriesOnce().associate { it.id to it.date.day })
        // Its old day still counts, so it stays.
        val earlier = withMusic(today)
        earlier.saveRecurring(checkNotNull(earlier.recurringById("rule")).copy(startDate = LocalDate(2026, 11, 28)), today)
        assertEquals(LocalDate(2026, 12, 28), earlier.entry(music.id)?.date)
        earlier.generateRecurring(LocalDate(2026, 12, 28))
        assertEquals(listOf(11, 12), earlier.allEntriesOnce().map { it.date.month.number }.sorted())
        val r = withMusic(today)
        val weekly = checkNotNull(r.recurringById("rule")).copy(startDate = LocalDate(2026, 12, 21), rule = RecurrenceRule(RecurrenceRule.Frequency.WEEKLY))
        r.saveRecurring(weekly, today)
        assertEquals(1500L, r.overview(MonthKey.of(today), today).first().forecast?.plannedCents)
        r.generateRecurring(LocalDate(2026, 12, 28))
        assertEquals(listOf(21, 28), r.allEntriesOnce().map { it.date.day }.sorted())
    }

    @Test fun savingARepeatedEntryAgainMakesNoSecondRule() = runBlocking {
        val today = LocalDate(2026, 12, 28)
        val r = withMusic(today)
        r.saveEntry(music.copy(amountCents = 1700), repeat = RecurrenceRule(RecurrenceRule.Frequency.MONTHLY), repeatId = "rule", today = today)
        assertEquals(1700, r.recurring.first().single().amountCents)
        r.generateRecurring(LocalDate(2027, 1, 28))
        assertEquals(2, r.allEntriesOnce().size)
    }

    @Test fun aFavouriteOfAnArchivedCategoryDoesNotKeepIt() = runBlocking {
        val r = repo()
        r.seedIfNeeded()
        val pets = Category("pets", "Pets", null, Kind.EXPENSE, 0, "pets")
        r.saveCategory(pets)
        r.putFavouriteFirst(Favourite("f", Kind.EXPENSE, "pets", 500, ""))
        assertTrue(r.isCategoryUsed("pets"))
        r.saveCategory(pets.copy(archived = true))
        assertFalse(r.isCategoryUsed("pets"))
        r.deleteCategory("pets")
        assertTrue(r.categories.first().none { it.id == "pets" })
        assertEquals(emptyList(), r.favourites.first())
    }

    @Test fun aRestoreThatDoesNotFitChangesNothing() = runBlocking {
        val photos = (1..3).map { NewReceipt("p$it", byteArrayOf(it.toByte())) }
        val ledger = repo().also { it.seedIfNeeded(); it.saveEntry(music, addReceipts = photos) }.exportLedger()
        var room = 100
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties(), ExpenserDatabase.Schema)
        val r = ExpenserRepository(ExpenserDatabase(driver), Dispatchers.Unconfined, hasRoom = { --room >= 0 })
        r.seedIfNeeded()
        r.saveEntry(music.copy(id = "mine"))
        val left = photos.toMutableList()
        room = 4
        assertFailsWith<StorageFullException> { r.importLedger(ledger, RestoreMode.REPLACE) { left.removeFirstOrNull()?.let { it.id to it.data } } }
        assertEquals(listOf("mine"), r.allEntriesOnce().map { it.id })
        assertEquals(emptyMap(), r.receiptsByEntry())
    }

    @Test fun onlyEntriesAddedByHandCountAgainstTheReminder() = runBlocking {
        val r = repo()
        r.seedIfNeeded()
        val today = LocalDate(2026, 12, 5)
        assertNull(r.missingReminder(today))
        r.saveRecurring(rent, today)
        assertNull(r.missingReminder(today))
        r.saveEntry(Entry(ExpenserRepository.newId(), 500, Kind.EXPENSE, housing, "", LocalDate(2026, 11, 28)))
        r.saveEntry(Entry(ExpenserRepository.newId(), 500, Kind.EXPENSE, housing, "", LocalDate(2026, 12, 24)))
        assertEquals(LocalDate(2026, 11, 28), r.missingReminder(today)?.since)
        // Also one that is the first of a recurring entry.
        r.saveEntry(music.copy(date = LocalDate(2026, 11, 30)), repeat = RecurrenceRule(RecurrenceRule.Frequency.MONTHLY), today = today)
        assertEquals(LocalDate(2026, 11, 30), r.missingReminder(today)?.since)
    }

    /** The days that have an entry of the rule. */
    private suspend fun ExpenserRepository.days() = allEntriesOnce().map { it.date.toString() }.sorted()

    @Test fun goingOnAfterAPauseAddsNothingToThePast() = runBlocking {
        val r = repo()
        r.saveRecurring(rent, LocalDate(2026, 10, 20))
        r.saveRecurring(rent.copy(paused = true), LocalDate(2026, 10, 25))
        r.generateRecurring(LocalDate(2026, 12, 20))
        r.saveRecurring(rent, LocalDate(2026, 12, 20))
        assertEquals(listOf("2026-10-01"), r.days())
        r.generateRecurring(LocalDate(2027, 1, 2))
        assertEquals(listOf("2026-10-01", "2027-01-01"), r.days())
    }

    @Test fun aChangedRuleLeavesThePastAlone() = runBlocking {
        val r = repo()
        r.saveRecurring(rent, LocalDate(2026, 12, 20))
        val before = listOf("2026-10-01", "2026-11-01", "2026-12-01")
        assertEquals(before, r.days(), "a new one fills in the past")
        // Another day of the month, later and earlier, and another rhythm.
        r.saveRecurring(rent.copy(startDate = LocalDate(2026, 10, 5)), LocalDate(2026, 12, 20))
        r.saveRecurring(rent.copy(startDate = LocalDate(2026, 9, 28)), LocalDate(2026, 12, 20))
        r.saveRecurring(rent.copy(startDate = LocalDate(2026, 9, 24), rule = RecurrenceRule(RecurrenceRule.Frequency.WEEKLY, 2)), LocalDate(2026, 12, 20))
        assertEquals(before, r.days())
        r.generateRecurring(LocalDate(2027, 1, 2))
        assertEquals(before + "2026-12-31", r.days(), "from today on, the new rhythm counts")
    }

    @Test fun nothingIsAddedOnAFullPhone() = runBlocking {
        var room = true
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties(), ExpenserDatabase.Schema)
        val r = ExpenserRepository(ExpenserDatabase(driver), Dispatchers.Unconfined, hasRoom = { room }) { 100 }
        r.saveRecurring(rent, LocalDate(2026, 10, 1))
        room = false
        val before = r.allEntriesOnce()
        r.generateRecurring(LocalDate(2026, 12, 20))
        assertEquals(before, r.allEntriesOnce(), "what is due waits, and reminders and restoring go on")
        assertFailsWith<StorageFullException> { r.saveEntry(before.first().copy(amountCents = 1)) }
        // Deleting still works, and makes room.
        r.deleteEntry(Uuid5.forOccurrence(rent.id, "2026-10-01"))
        room = true
        r.generateRecurring(LocalDate(2026, 11, 2))
        assertEquals(listOf("2026-11-01"), r.days())
    }

    @Test fun anEarlierStartFillsInTheTimeBefore() = runBlocking {
        val r = repo()
        r.saveRecurring(rent, LocalDate(2026, 12, 20))
        r.saveRecurring(rent.copy(startDate = LocalDate(2026, 8, 5)), LocalDate(2026, 12, 20))
        assertEquals(listOf("2026-08-05", "2026-09-05", "2026-10-01", "2026-11-01", "2026-12-01"), r.days())
    }

    @Test fun whatWasDueUnderTheOldRuleIsAddedBeforeTheChange() = runBlocking {
        val r = repo()
        r.saveRecurring(rent, LocalDate(2026, 10, 20))
        r.saveRecurring(rent.copy(startDate = LocalDate(2026, 10, 15), amountCents = 150000), LocalDate(2026, 12, 15))
        assertEquals(
            listOf("2026-10-01" to 145000L, "2026-11-01" to 145000L, "2026-12-01" to 145000L, "2026-12-15" to 150000L),
            r.allEntriesOnce().map { it.date.toString() to it.amountCents }.sortedBy { it.first },
        )
    }

    @Test fun aCorrectedOccurrenceWinsWhenTwoPhonesAreMerged() = runBlocking {
        var time = 1_000L
        val old = repo { time }
        old.saveRecurring(rent, LocalDate(2026, 10, 20))
        val copy = old.exportLedger()
        old.generateRecurring(LocalDate(2026, 12, 2))
        val november = Uuid5.forOccurrence(rent.id, "2026-11-01")
        val december = Uuid5.forOccurrence(rent.id, "2026-12-01")
        time = 2_000
        old.saveEntry(old.entry(november)!!.copy(amountCents = 99))
        old.deleteEntry(december)
        // The new phone adds the same days later, by itself.
        time = 3_000
        val new = repo { time }
        new.importLedger(copy, RestoreMode.MERGE)
        new.generateRecurring(LocalDate(2026, 12, 20))
        val fromNew = new.exportLedger()
        new.importLedger(old.exportLedger(), RestoreMode.MERGE)
        old.importLedger(fromNew, RestoreMode.MERGE)
        listOf(old, new).forEach {
            assertEquals(99L, it.entry(november)?.amountCents)
            assertNull(it.entry(december))
        }
    }

    @Test fun aNewCategoryHadNoBudgetBefore() = runBlocking {
        val r = repo { LocalDate(2026, 12, 23).atStartOfDayIn(TimeZone.currentSystemDefault()).toEpochMilliseconds() }
        r.seedIfNeeded()
        r.saveCategory(r.categories.first().first { it.id == housing }.copy(id = Uuid5.from(rent.id, "pets"), name = "Pets", monthlyBudgetCents = 10000))
        assertEquals(setOf(10000L), r.budgets(MonthKey(2026, 12)).first().byCategory.values.map { it.cents }.toSet())
        assertTrue(r.budgets(MonthKey(2026, 11)).first().byCategory.isEmpty())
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
        r.saveCategory(groceries.copy(monthlyBudgetCents = 10000))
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

    private fun id(n: Int) = "00000000-0000-4000-9000-" + n.toString().padStart(12, '0')

    private fun entry(n: Int, cents: Long, category: String = "groceries") =
        Entry(id(n), cents, Kind.EXPENSE, Seed.idFor(category), "Costco", LocalDate(2026, 12, 10))

    @Test fun aSplitPurchaseIsSavedOpenedAndDeletedAsAWhole() = runBlocking {
        var clock = 100L
        val r = repo { clock++ }
        val parts = listOf(entry(2, 3000, "health"), entry(3, 2000, "shopping"))
        r.saveEntry(entry(1, 5000), parts = parts)
        assertEquals(10000, r.allEntriesOnce().sumOf { it.amountCents })
        // Whichever part is opened, the main one comes first.
        (1..3).forEach { assertEquals(listOf(id(1), id(2), id(3)), r.purchase(id(it)).map { e -> e.id }) }

        r.saveEntry(entry(1, 7000), parts = parts.drop(1))
        assertEquals(listOf(7000L, 2000L), r.purchase(id(3)).map { it.amountCents })
        r.deleteEntry(id(3))
        assertEquals(emptyList(), r.allEntriesOnce())
        r.restoreEntries(listOf(id(3)))
        assertEquals(setOf(id(1), id(3)), r.allEntriesOnce().map { it.id }.toSet(), "the part removed earlier stays removed")

        val filter = EntryFilter()
        val shown = filter.apply(r.allEntriesOnce() + entry(9, 100).copy(date = LocalDate(2026, 12, 11)), emptyList()) { it.name }
        assertEquals(listOf(id(9), id(1), id(3)), shown.map { it.id }, "the parts stay together")

        r.saveEntry(entry(1, 9000))
        assertEquals(listOf(entry(1, 9000)), r.allEntriesOnce())
    }

    @Test fun severalEntriesAreChangedAndDeletedTogether() = runBlocking {
        var clock = 1L
        val r = repo { clock++ }
        r.saveEntry(entry(1, 5000), parts = listOf(entry(2, 3000, "health"), entry(3, 2000, "shopping")))
        r.saveEntry(entry(4, 400))
        r.saveEntry(entry(5, 500))
        val before = r.allEntriesOnce()
        val moved = before.filter { it.id in setOf(id(2), id(4)) }
        r.changeEntries(moved.map { it.copy(categoryId = Seed.idFor("other"), tagIds = listOf("a", "b"), amountCents = 1) })
        val after = r.allEntriesOnce()
        assertEquals(before.map { if (it in moved) it.copy(categoryId = Seed.idFor("other"), tagIds = listOf("a", "b")) else it }.toSet(), after.toSet())
        r.changeEntries(moved)
        assertEquals(before.toSet(), r.allEntriesOnce().toSet())

        // Two parts of one purchase take all of it along, once.
        val deleted = r.deleteEntries(listOf(id(3), id(4), id(2), id(9)))
        assertEquals(listOf(id(1), id(2), id(3), id(4)), deleted.sorted())
        assertEquals(listOf(id(5)), r.allEntriesOnce().map { it.id })
        r.changeEntries(moved)
        assertEquals(listOf(id(5)), r.allEntriesOnce().map { it.id }, "what is deleted stays deleted")
        r.restoreEntries(deleted)
        assertEquals(before.toSet(), r.allEntriesOnce().toSet())
    }

    @Test fun aPartWithoutItsMainEntryIsANormalEntry() = runBlocking {
        val r = repo()
        r.saveEntry(entry(1, 5000), parts = listOf(entry(2, 3000, "health")))
        val ledger = r.exportLedger()
        val other = repo()
        other.importLedger(ledger.copy(entries = ledger.entries.filter { it.id == id(2) }), RestoreMode.MERGE)
        assertEquals(listOf(id(2)), other.purchase(id(2)).map { it.id })
        other.deleteEntry(id(2))
        assertEquals(emptyList(), other.allEntriesOnce())
        other.restoreEntries(listOf(id(2)))
        assertEquals(1, other.allEntriesOnce().size)
    }

    @Test fun theLastFavouriteAddedComesFirst() = runBlocking {
        val r = repo()
        val coffee = Favourite(id(1), Kind.EXPENSE, Seed.idFor("coffee"), 350, "Coffee")
        val lunch = Favourite(id(2), Kind.EXPENSE, Seed.idFor("restaurants"), null, "")
        r.putFavouriteFirst(coffee); r.putFavouriteFirst(lunch)
        assertEquals(listOf(id(2), id(1)), r.favourites.first().map { it.id })
        r.putFavouriteFirst(coffee)
        assertEquals(listOf(id(1), id(2)), r.favourites.first().map { it.id })
        assertEquals(null, r.favourites.first().last().amountCents)
        val last = r.favourites.first().last()
        r.deleteFavourite(last.id)
        assertEquals(listOf(id(1)), r.favourites.first().map { it.id })
        r.saveFavourite(last)
        assertEquals(listOf(id(1), id(2)), r.favourites.first().map { it.id }, "back where it was")
        r.deleteFavourite(id(1))
        assertEquals(listOf(id(2)), r.favourites.first().map { it.id })
    }

    @Test fun tagsGoAwayWithoutTheirEntries() = runBlocking {
        val r = repo()
        val (a, b) = "11111111-1111-4111-8111-111111111111" to "22222222-2222-4222-8222-222222222222"
        r.saveTag(Tag(a, "Trip ")); r.saveTag(Tag(b, "Work"))
        val e = Entry(ExpenserRepository.newId(), 100, Kind.EXPENSE, housing, "", LocalDate(2026, 12, 2), tagIds = listOf(a, b))
        val part = e.copy(id = ExpenserRepository.newId(), tagIds = listOf(a))
        r.saveEntry(e, parts = listOf(part))
        assertEquals(listOf(a, b), r.recentTagIds(LocalDate(2026, 12, 1)))
        assertEquals(emptyList(), r.recentTagIds(LocalDate(2026, 12, 3)))
        r.deleteTag(a)
        assertEquals(listOf("Work"), r.tags.first().map { it.name })
        assertEquals(listOf(b), r.entry(e.id)?.tagIds)
        assertEquals(emptyList(), r.entry(part.id)?.tagIds)
    }

    @Test fun goalsAddUpWhatWasPutAside() = runBlocking {
        val r = repo()
        val day = LocalDate(2026, 12, 2)
        r.saveGoal(Goal("b", "Later", 1000)); r.saveGoal(Goal("a", "Soon", 1000, day))
        r.saveDeposit(Deposit("1", "a", 700, day)); r.saveDeposit(Deposit("2", "a", -200, day))
        assertEquals(listOf("Soon" to 500L, "Later" to 0L), r.goals.first().map { it.name to it.savedCents })
        r.setDepositDeleted("2", true)
        assertEquals(700, r.goals.first().first().savedCents)
        r.setDepositDeleted("2", false)
        assertEquals(2, r.deposits("a").first().size)
        assertEquals(500, r.goals.first().first().savedCents)
        r.deleteGoal("a")
        assertEquals(listOf("Later"), r.goals.first().map { it.name })
        assertTrue(r.allEntriesOnce().isEmpty(), "putting money aside is not spending")
    }

    @Test fun budgetsRememberWhatTheyWereAndCarryWhatIsLeft() = runBlocking {
        var now = LocalDate(2026, 10, 15).atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds()
        val r = repo { now }
        r.seedIfNeeded()
        fun spend(cents: Long, month: Int) = Entry(ExpenserRepository.newId(), cents, Kind.EXPENSE, housing, "", LocalDate(2026, month, 3))
        suspend fun setBudget(cents: Long?, carry: Boolean = true) = r.setBudget(r.categories.first().first { it.id == housing }, cents, carry)
        suspend fun budget(month: Int) = r.budgets(MonthKey(2026, month)).first().byCategory[housing]

        setBudget(10_000)
        r.saveEntry(spend(7_000, 10)); r.saveEntry(spend(1, 9))
        now = LocalDate(2026, 11, 15).atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds()
        assertEquals(Budget(10_000, 3_000), budget(11))
        assertNull(budget(9), "there was no budget in September")
        // Two changes in one month: October keeps what it had.
        setBudget(20_000); setBudget(30_000)
        assertEquals(Budget(10_000, 0), budget(10))
        assertEquals(Budget(30_000, 3_000), budget(11))
        assertEquals(Budget(30_000, 0), budget(12), "November is not over")
        assertEquals(33_000, r.budgetReminders(MonthKey(2026, 11)).also { assertTrue(it.isEmpty()) }.let { budget(11)!!.cents })
        assertNull(r.budgets(MonthKey(2026, 11)).first().overall)
        r.setOverallBudget(50_000, carry = false)
        assertEquals(Budget(50_000, 0), r.budgets(MonthKey(2026, 11)).first().overall, "its own choice")
        setBudget(30_000, carry = false)
        assertEquals(Budget(30_000, 0), budget(11))
        setBudget(null)
        assertNull(r.categories.first().first { it.id == housing }.carryFrom)
    }

    @Test fun importingTwiceAddsNothing() = runBlocking {
        val r = repo()
        r.seedIfNeeded()
        val rows = CsvFile.read("date,amount,category\n2026-12-01,-5,Pets\n2026-12-01,-5,Pets\n2026-12-02,-7,Food\n")!!.rows()
        suspend fun import() = ImportPlan.build(rows, emptyMap(), r.categories.first(), listOf(1), { it.name }).let { r.importEntries(it.newCategories, it.entries) }
        val plan = ImportPlan.build(rows, emptyMap(), r.categories.first(), listOf(1), { it.name })
        assertTrue(plan.entries.none { it.id in r.entryIds() })
        assertEquals(3, import())
        assertTrue(plan.entries.all { it.id in r.entryIds() })
        assertEquals(Seed.categories.size + 2, r.categories.first().size)
        assertEquals(1700, r.spentIn(MonthKey(2026, 12)))
        r.deleteEntry(r.allEntriesOnce().first().id)
        assertEquals(0, import(), "a deleted entry does not come back")
        // The same entries under another name: nothing to add, so no empty category either.
        val renamed = plan.newCategories.map { it.copy(id = ExpenserRepository.newId()) }
        assertEquals(0, r.importEntries(renamed, plan.entries))
        assertEquals(Seed.categories.size + 2, r.categories.first().size)
        assertEquals(2, r.allEntriesOnce().size)
    }
}
