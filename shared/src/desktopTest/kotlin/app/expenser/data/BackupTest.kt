package app.expenser.data

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.expenser.db.ExpenserDatabase
import app.expenser.domain.Category
import app.expenser.domain.Deposit
import app.expenser.domain.Entry
import app.expenser.domain.Favourite
import app.expenser.domain.Goal
import app.expenser.domain.ImportFile
import app.expenser.domain.ImportProblem
import app.expenser.domain.ImportReady
import app.expenser.domain.Kind
import app.expenser.domain.MonthKey
import app.expenser.domain.RecurrenceRule
import app.expenser.domain.Recurring
import app.expenser.domain.Seed
import app.expenser.domain.Tag
import app.expenser.ui.readImport
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Properties
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.StructureKind

class BackupTest {
    private var clock = 1_000L
    private val groceries = Seed.idFor("groceries")
    private val photo = "RIFF".toByteArray() + byteArrayOf(9, 0, 0, 0) + "WEBPxyz".toByteArray()

    private fun repo(): ExpenserRepository {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties(), ExpenserDatabase.Schema)
        return ExpenserRepository(ExpenserDatabase(driver), Dispatchers.Unconfined) { clock }.also { runBlocking { it.seedIfNeeded() } }
    }

    private fun id(n: Int) = "00000000-0000-4000-9000-" + n.toString().padStart(12, '0')

    private fun entry(n: Int, cents: Long = 1000, description: String = "e$n") =
        Entry(id(n), cents, Kind.EXPENSE, groceries, description, LocalDate(2026, 12, 1))

    private suspend fun ExpenserRepository.backup(): ReadableFile {
        val bytes = ByteArrayOutputStream().also { BackupFile.write(this, it) }.toByteArray()
        return ReadableFile { ByteArrayInputStream(bytes) }
    }

    private fun zipOf(vararg files: Pair<String, ByteArray>): ReadableFile {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            files.forEach { (name, data) -> zip.putNextEntry(ZipEntry(name)); zip.write(data); zip.closeEntry() }
        }
        return ReadableFile { ByteArrayInputStream(out.toByteArray()) }
    }

    private suspend fun problemOf(file: ReadableFile): BackupProblem =
        assertFailsWith<BackupException> { BackupFile.inspect(file) }.problem

    /** When this fails, raise [Ledger.SCHEMA_VERSION] with the new field, or an older app restores the file without it and says nothing. */
    @OptIn(ExperimentalSerializationApi::class)
    @Test fun aNewFieldNeedsANewVersion() {
        fun fields(d: SerialDescriptor): String = (0 until d.elementsCount).joinToString(" ") { i ->
            val type = d.getElementDescriptor(i)
            val record = if (type.kind == StructureKind.LIST) type.getElementDescriptor(0) else type
            d.getElementName(i) + if (record.kind == StructureKind.CLASS) "(" + fields(record) + ")" else ""
        }
        assertEquals(1, Ledger.SCHEMA_VERSION)
        assertEquals(
            "schema_version written_at written_by " +
                "categories(id name parent_id kind colour icon sort_order archived monthly_budget_cents updated_at deleted carry_from) " +
                "entries(id amount_cents kind category_id description date recurring_id updated_at deleted split_id tags) " +
                "recurring(id amount_cents kind category_id description rule start_date end_date paused updated_at deleted) " +
                "settings(key value updated_at) receipts(id entry_id updated_at deleted) " +
                "favourites(id kind category_id amount_cents description sort_order updated_at deleted) tags(id name updated_at deleted) " +
                "goals(id name target_cents target_date updated_at deleted) deposits(id goal_id amount_cents date updated_at deleted) " +
                "past_budgets(id category_id until_month amount_cents updated_at deleted)",
            fields(Ledger.serializer().descriptor),
        )
    }

    @Test fun everythingComesBackOnAnEmptyInstall() = runBlocking {
        val old = repo()
        val rent = Recurring(
            id(90), 145000, Kind.EXPENSE, Seed.idFor("housing"), "Rent",
            RecurrenceRule(RecurrenceRule.Frequency.MONTHLY, 2), LocalDate(2026, 10, 1), LocalDate(2027, 10, 1), paused = true,
        )
        old.saveEntry(entry(1, 1234, "Épicerie, \"Métro\""), addReceipts = listOf(NewReceipt(id(50), photo)))
        old.saveEntry(entry(2)); old.deleteEntry(id(2))
        old.saveEntry(entry(3), parts = listOf(entry(4), entry(5)))
        old.saveTag(Tag(id(60), "Trip")); old.saveEntry(entry(6).copy(tagIds = listOf(id(60))))
        old.saveGoal(Goal(id(61), "Bike", 80000, LocalDate(2027, 6, 1))); old.saveDeposit(Deposit(id(62), id(61), 5000, LocalDate(2026, 12, 1)))
        old.putFavouriteFirst(Favourite(id(70), Kind.EXPENSE, groceries, null, "Milk"))
        old.saveRecurring(rent, LocalDate(2026, 12, 1))
        old.setBudget(old.categories.first().first { it.id == groceries }, 60000, carry = true)
        old.setOverallBudget(250000, carry = true)
        old.putSetting(ExpenserRepository.LOCK_KEY, "1")
        val file = old.backup()

        val ledger = BackupFile.inspect(file)
        assertEquals(5, ledger.entryCount)
        assertEquals(1, ledger.receiptCount)

        clock = 2_000_000L
        val new = repo()
        val result = BackupFile.restore(new, file, RestoreMode.MERGE)
        assertEquals(RestoreResult(entries = 5, receipts = 1, missingReceipts = 0), result)
        assertEquals(3, new.purchase(id(5)).size)
        assertEquals(old.favourites.first(), new.favourites.first())
        assertEquals(old.tags.first(), new.tags.first())
        assertEquals(old.goals.first(), new.goals.first())
        assertEquals(5000L, new.goals.first().single().savedCents)
        assertEquals(listOf(id(60)), new.entry(id(6))?.tagIds)
        assertFalse(new.setting(ExpenserRepository.BUDGET_CARRY_KEY).isNullOrEmpty())
        assertEquals(old.budgets(MonthKey(2026, 12)).first(), new.budgets(MonthKey(2026, 12)).first())
        assertEquals(old.exportLedger().pastBudgets, new.exportLedger().pastBudgets)
        assertEquals(2, new.exportLedger().pastBudgets.size)
        assertEquals(old.allEntriesOnce(), new.allEntriesOnce())
        assertEquals(rent, new.recurringById(rent.id))
        assertContentEquals(photo, new.receiptData(id(50)))
        assertEquals(listOf(id(50)), new.receiptIds(id(1)))
        assertEquals("250000", new.setting(ExpenserRepository.OVERALL_BUDGET_KEY))
        assertNull(new.setting(ExpenserRepository.LOCK_KEY), "the app lock belongs to the device")
        // The starter categories of the new install are younger, but nobody changed them.
        assertEquals(60000L, new.categories.first().first { it.id == groceries }.monthlyBudgetCents)
        assertNotNull(new.categories.first().first { it.id == groceries }.carryFrom)
        assertEquals(old.categories.first(), new.categories.first())
    }

    @Test fun mergeKeepsTheLastChange() = runBlocking {
        val a = repo()
        clock = 10; a.saveEntry(entry(1, 100)); a.saveEntry(entry(2, 200)); a.saveEntry(entry(3, 300))
        val file = a.backup()
        clock = 20; a.saveEntry(entry(1, 111)); a.deleteEntry(id(2)); a.saveEntry(entry(4, 400))
        BackupFile.restore(a, file, RestoreMode.MERGE)
        assertEquals(mapOf(id(1) to 111L, id(3) to 300L, id(4) to 400L), a.allEntriesOnce().associate { it.id to it.amountCents })
    }

    @Test fun aCategoryIsOnlyDeletedWhileNothingUsesIt() = runBlocking {
        val repo = repo()
        val pets = Category(id(1), "Pets", null, Kind.EXPENSE, 0, "pets")
        val food = Category(id(2), "Food", pets.id, Kind.EXPENSE, 0, "pets")
        suspend fun names() = repo.categories.first().filter { it.id == pets.id || it.id == food.id }.map { it.name }.sorted()
        repo.saveCategory(pets)
        repo.saveCategory(food)
        repo.saveEntry(entry(3).copy(categoryId = food.id))
        val backup = repo.backup()
        repo.deleteCategory(pets.id)
        repo.deleteCategory(food.id)
        assertEquals(listOf("Food", "Pets"), names())
        repo.deleteEntry(id(3))
        repo.deleteCategory(food.id)
        repo.deleteCategory(pets.id)
        assertEquals(emptyList(), names())
        // An entry that comes back needs its category, and that one the category it belongs to.
        repo.restoreEntries(listOf(id(3)))
        assertEquals(listOf("Food", "Pets"), names())
        val other = repo()
        other.saveCategory(pets)
        other.saveCategory(food)
        other.deleteCategory(food.id)
        other.deleteCategory(pets.id)
        BackupFile.restore(other, backup, RestoreMode.MERGE)
        assertEquals(setOf(pets.id, food.id), other.categories.first().map { it.id }.filterTo(HashSet()) { it == pets.id || it == food.id })
    }

    @Test fun aRemovedBudgetStaysRemoved() = runBlocking {
        var time = 1_000L
        val repo = ExpenserRepository(ExpenserDatabase(JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties(), ExpenserDatabase.Schema)), Dispatchers.Unconfined) { time }
        repo.seedIfNeeded()
        suspend fun groceries() = repo.categories.first().first { it.id == Seed.idFor("groceries") }
        time = 2_000
        repo.setBudget(groceries(), 30000, carry = false)
        val october = repo.exportLedger()
        time = 3_000
        repo.setBudget(groceries(), null, carry = false)
        repo.importLedger(october, RestoreMode.MERGE)
        assertNull(groceries().monthlyBudgetCents)
    }

    @Test fun replaceGoesBackToTheBackup() = runBlocking {
        val a = repo()
        clock = 10; a.saveEntry(entry(1, 100), addReceipts = listOf(NewReceipt(id(50), photo))); a.saveEntry(entry(2, 200))
        val file = a.backup()
        clock = 20
        a.saveEntry(entry(1, 111), removeReceipts = listOf(id(50))); a.deleteEntry(id(2)); a.saveEntry(entry(4, 400))
        a.putSetting(ExpenserRepository.OVERALL_BUDGET_KEY, "5000")
        BackupFile.restore(a, file, RestoreMode.REPLACE)
        assertEquals(mapOf(id(1) to 100L, id(2) to 200L), a.allEntriesOnce().associate { it.id to it.amountCents })
        assertContentEquals(photo, a.receiptData(id(50)))
        assertEquals("", a.setting(ExpenserRepository.OVERALL_BUDGET_KEY))
        assertEquals(Seed.categories.size, a.categories.first().size)
    }

    @Test fun badFilesAreRefusedAndChangeNothing() = runBlocking {
        val a = repo()
        a.saveEntry(entry(1), addReceipts = listOf(NewReceipt(id(50), photo)))
        val good = a.exportLedger()

        assertEquals(BackupProblem.UNREADABLE, problemOf { ByteArrayInputStream("not a zip".toByteArray()) })
        assertEquals(BackupProblem.UNREADABLE, problemOf { ByteArrayInputStream(ByteArray(0)) })
        assertEquals(BackupProblem.UNREADABLE, problemOf(zipOf("other.txt" to ByteArray(3))))
        assertEquals(BackupProblem.UNREADABLE, problemOf(zipOf("ledger.json" to "{".toByteArray())))
        assertEquals(BackupProblem.UNREADABLE, problemOf(zipOf("ledger.json" to "{}".toByteArray())))
        val newer = """{"schema_version": 2, "something": "else"}"""
        assertEquals(BackupProblem.NEWER_VERSION, problemOf(zipOf("ledger.json" to newer.toByteArray())))
        listOf(
            good.copy(entries = good.entries.map { it.copy(amountCents = 0) }),
            good.copy(entries = good.entries.map { it.copy(kind = "gift") }),
            good.copy(entries = good.entries.map { it.copy(date = "2026-13-01") }),
            good.copy(entries = good.entries.map { it.copy(id = "../../x") }),
            good.copy(entries = good.entries.map { it.copy(splitId = "x") }),
            good.copy(receipts = good.receipts.map { it.copy(id = "x") }),
            good.copy(entries = good.entries.map { it.copy(tags = listOf("a b")) }),
            good.copy(goals = listOf(GoalRecord(id(1), "g", 0, null, 1, false))),
            good.copy(pastBudgets = listOf(PastBudgetRecord(id(1), "overall", "2026", 1, 1, false))),
            // Adding these up, or counting on from that day, would fail on every start.
            good.copy(entries = good.entries.map { it.copy(amountCents = Long.MAX_VALUE) }),
            good.copy(entries = good.entries.map { it.copy(date = "+999999999-12-31") }),
            good.copy(deposits = listOf(DepositRecord(id(1), id(2), Long.MIN_VALUE, "2026-12-01", 1, false))),
            good.copy(tags = listOf(TagRecord(id(1), "t", Long.MAX_VALUE, false))),
            good.copy(settings = good.settings + SettingRecord("budget.carry_from", "-100000000-01", 1)),
        ).forEach { assertEquals(BackupProblem.UNREADABLE, problemOf(zipOf("ledger.json" to it.encode().toByteArray()))) }

        // The ledger is fine but a photo is not: the whole restore is rolled back, even a replace.
        val badPhoto = zipOf("ledger.json" to good.encode().toByteArray(), "receipts/${id(50)}.webp" to "GIF89a".toByteArray())
        assertFailsWith<BackupException> { BackupFile.restore(a, badPhoto, RestoreMode.REPLACE) }
        assertEquals(1, a.allEntriesOnce().size)
        assertContentEquals(photo, a.receiptData(id(50)))
    }

    @Test fun aMissingPhotoIsCountedNotFatal() = runBlocking {
        val a = repo()
        a.saveEntry(entry(1), addReceipts = listOf(NewReceipt(id(50), photo)))
        val result = BackupFile.restore(repo(), zipOf("ledger.json" to a.exportLedger().encode().toByteArray()), RestoreMode.MERGE)
        assertEquals(RestoreResult(entries = 1, receipts = 0, missingReceipts = 1), result)
    }

    @Test fun photosFollowTheirEntry() = runBlocking {
        val a = repo()
        clock = 10
        a.saveEntry(entry(1), addReceipts = listOf(NewReceipt(id(50), photo), NewReceipt(id(49), photo)))
        assertEquals(listOf(id(50), id(49)), a.receiptIds(id(1)))
        assertEquals(setOf(id(1)), a.entriesWithReceipts.first())
        a.saveEntry(entry(1), removeReceipts = listOf(id(49)))
        assertEquals(listOf(id(50)), a.receiptIds(id(1)))

        // Deleting and undoing keeps the photo; a month later it is gone for good.
        a.deleteEntry(id(1)); a.dropOldReceipts(); a.restoreEntries(listOf(id(1)))
        assertContentEquals(photo, a.receiptData(id(50)))
        a.deleteEntry(id(1))
        clock += 31L * 24 * 60 * 60 * 1000
        a.dropOldReceipts()
        assertNull(a.receiptData(id(50)))
    }

    @Test fun aVersion1DatabaseIsMigratedWithItsData() = runBlocking {
        val file = File.createTempFile("expenser", ".db").apply { delete(); deleteOnExit() }
        val url = "jdbc:sqlite:${file.absolutePath}"
        // The tables exactly as 0.2.0 created them: today's schema without what came later.
        JdbcSqliteDriver(url, Properties(), ExpenserDatabase.Schema).use { driver ->
            val old = ExpenserRepository(ExpenserDatabase(driver), Dispatchers.Unconfined)
            old.seedIfNeeded(); old.saveEntry(entry(1, 4200))
            dropVersion4(driver)
            driver.execute(null, "DROP TABLE receipt", 0)
            driver.execute(null, "DROP TABLE favourite", 0)
            driver.execute(null, "ALTER TABLE entry DROP COLUMN split_id", 0)
            driver.execute(null, "PRAGMA user_version = 1", 0)
        }
        JdbcSqliteDriver(url, Properties(), ExpenserDatabase.Schema).use { driver ->
            val new = ExpenserRepository(ExpenserDatabase(driver), Dispatchers.Unconfined)
            assertEquals(4200L, new.entry(id(1))?.amountCents)
            new.saveEntry(entry(1, 4300), addReceipts = listOf(NewReceipt(id(50), photo)))
            assertContentEquals(photo, new.receiptData(id(50)))
            new.saveEntry(entry(1, 4300), parts = listOf(entry(2)))
            assertEquals(2, new.purchase(id(2)).size)
        }
        assertTrue(file.delete())
    }

    private fun dropVersion6(driver: JdbcSqliteDriver) {
        listOf("receipt_list", "entry_split").forEach { driver.execute(null, "DROP INDEX $it", 0) }
        driver.execute(null, "CREATE INDEX receipt_entry ON receipt(entry_id)", 0)
    }

    private fun dropVersion5(driver: JdbcSqliteDriver) {
        dropVersion6(driver)
        driver.execute(null, "ALTER TABLE category DROP COLUMN carry_from", 0)
    }

    private fun dropVersion4(driver: JdbcSqliteDriver) {
        dropVersion5(driver)
        listOf("tag", "goal", "goal_deposit", "past_budget").forEach { driver.execute(null, "DROP TABLE $it", 0) }
        driver.execute(null, "ALTER TABLE entry DROP COLUMN tag_ids", 0)
    }

    @Test fun aVersion3DatabaseIsMigratedWithItsData() = runBlocking {
        val file = File.createTempFile("expenser", ".db").apply { delete(); deleteOnExit() }
        val url = "jdbc:sqlite:${file.absolutePath}"
        JdbcSqliteDriver(url, Properties(), ExpenserDatabase.Schema).use { driver ->
            val old = ExpenserRepository(ExpenserDatabase(driver), Dispatchers.Unconfined)
            old.seedIfNeeded(); old.saveEntry(entry(1, 4200), parts = listOf(entry(2)))
            dropVersion4(driver)
            driver.execute(null, "PRAGMA user_version = 3", 0)
        }
        JdbcSqliteDriver(url, Properties(), ExpenserDatabase.Schema).use { driver ->
            val new = ExpenserRepository(ExpenserDatabase(driver), Dispatchers.Unconfined)
            assertEquals(listOf(4200L, 1000L), new.purchase(id(1)).map { it.amountCents })
            assertEquals(emptyList(), new.entry(id(1))?.tagIds)
            new.saveTag(Tag(id(60), "Trip")); new.saveEntry(entry(3).copy(tagIds = listOf(id(60))))
            new.saveGoal(Goal(id(61), "Bike", 80000)); new.setOverallBudget(1000, carry = false)
            assertEquals(ExpenserDatabase.Schema.version, 6L)
            assertEquals(1, new.exportLedger().goals.size)
        }
        assertTrue(file.delete())
    }

    /** Also one with so many photos that it is larger than any statement may be. */
    @Test fun aBackupIsNoStatement() = runBlocking {
        val backup = ByteArrayOutputStream().also { BackupFile.write(repo().apply { seedIfNeeded() }, it) }.toByteArray()
        suspend fun read(bytes: ByteArray) = ReadableFile { ByteArrayInputStream(bytes) }.readImport()
        assertEquals(ImportProblem.BACKUP, read(backup))
        assertEquals(ImportProblem.BACKUP, read(backup.copyOf(ImportFile.MAX_BYTES + 100)))
        assertEquals(ImportProblem.UNREADABLE, read(ByteArray(ImportFile.MAX_BYTES + 1) { 'a'.code.toByte() }))
        val csv = "Date,Description,Amount\n2026-12-01,Coffee,4.50\n".encodeToByteArray()
        assertTrue(read(csv) is ImportReady)
        assertEquals(ImportProblem.UNREADABLE, read(csv + ByteArray(ImportFile.MAX_BYTES) { '\n'.code.toByte() }))
    }

    /** Listing them would otherwise read, and decrypt, every photo. */
    @Test fun receiptsAreListedWithoutTheirPhotos() = runBlocking {
        val file = File.createTempFile("expenser", ".db").apply { delete(); deleteOnExit() }
        val url = "jdbc:sqlite:${file.absolutePath}"
        JdbcSqliteDriver(url, Properties(), ExpenserDatabase.Schema).use { driver ->
            val old = ExpenserRepository(ExpenserDatabase(driver), Dispatchers.Unconfined)
            old.seedIfNeeded(); old.saveEntry(entry(1), addReceipts = listOf(NewReceipt(id(50), photo)), parts = listOf(entry(2)))
            dropVersion6(driver)
            driver.execute(null, "PRAGMA user_version = 5", 0)
        }
        JdbcSqliteDriver(url, Properties(), ExpenserDatabase.Schema).use { driver ->
            fun planOf(query: String) = driver.executeQuery(null, "EXPLAIN QUERY PLAN $query", { rows ->
                QueryResult.Value(buildList { while (rows.next().value) add(rows.getString(3)) }.joinToString())
            }, 0).value
            listOf(
                "SELECT id, entry_id, updated_at, deleted FROM receipt",
                "SELECT id, entry_id FROM receipt WHERE deleted = 0 ORDER BY updated_at, id",
                "SELECT id FROM receipt WHERE entry_id = 'a' AND deleted = 0 ORDER BY updated_at, id",
            ).forEach { assertTrue("COVERING INDEX receipt_list" in planOf(it), planOf(it)) }
            assertTrue("INDEX entry_split" in planOf("SELECT * FROM entry WHERE split_id = 'a' AND deleted = 0"))
            val new = ExpenserRepository(ExpenserDatabase(driver), Dispatchers.Unconfined)
            assertEquals(listOf(id(50)), new.receiptIds(id(1)))
            assertEquals(2, new.purchase(id(2)).size)
        }
        assertTrue(file.delete())
    }

    @Test fun version4HadOneChoiceToCarryOverForAllBudgets() = runBlocking {
        listOf("2026-11", "").forEach { from ->
            val file = File.createTempFile("expenser", ".db").apply { delete(); deleteOnExit() }
            val url = "jdbc:sqlite:${file.absolutePath}"
            JdbcSqliteDriver(url, Properties(), ExpenserDatabase.Schema).use { driver ->
                val old = ExpenserRepository(ExpenserDatabase(driver), Dispatchers.Unconfined)
                old.seedIfNeeded(); old.setBudget(old.categories.first().first { it.id == groceries }, 60000, carry = false)
                old.putSetting(ExpenserRepository.BUDGET_CARRY_KEY, from)
                dropVersion5(driver)
                driver.execute(null, "PRAGMA user_version = 4", 0)
            }
            JdbcSqliteDriver(url, Properties(), ExpenserDatabase.Schema).use { driver ->
                val new = ExpenserRepository(ExpenserDatabase(driver), Dispatchers.Unconfined).categories.first()
                assertEquals(MonthKey.parse(from), new.first { it.id == groceries }.carryFrom)
                assertEquals(60000, new.first { it.id == groceries }.monthlyBudgetCents)
                assertTrue(new.filter { it.id != groceries }.all { it.carryFrom == null })
            }
            assertTrue(file.delete())
        }
    }
}
