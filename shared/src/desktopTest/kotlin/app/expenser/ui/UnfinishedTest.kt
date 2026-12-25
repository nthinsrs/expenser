package app.expenser.ui

import app.expenser.data.NewReceipt
import app.expenser.domain.Kind
import app.expenser.domain.MonthKey
import app.expenser.domain.RecurrenceRule
import app.expenser.resources.Res
import app.expenser.resources.file_not_saved
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate

/** What comes back after Android ended the app in the background. */
class UnfinishedTest {
    private val today = LocalDate(2026, 12, 23)

    private fun Navigator.forms() = entryPlaces.map { it.kept[ENTRY_FORM] as? EntryForm }
    private fun Navigator.form() = forms().lastOrNull()

    private fun typed(entryId: String?) = EntryForm(entryId, date = LocalDate(2026, 12, 20)).apply {
        before = filledIn(today)
        expression = "12+3"
        kind = Kind.INCOME
        categoryId = "pay"
        description = "Said \"hi\" – été"
        repeat = RecurrenceRule(RecurrenceRule.Frequency.WEEKLY, 2)
        parts += SplitPart("p", "gift", 200)
        tagIds = listOf("b", "a")
        receipts.load(listOf("old", "gone"))
        receipts.remove("gone")
        receipts.add(NewReceipt("new", byteArrayOf(1, 2, 3)))
    }

    /** With [ready] photos that were finished after the state was stored. */
    private fun Navigator.endedAndOpened(photos: Boolean = true, ready: List<String> = emptyList()): Navigator {
        val left = unfinished()
        val kept = if (photos) left.photos.associate { it.id to it.data } + ready.associateWith { byteArrayOf(4) } else emptyMap()
        return Navigator().also { new -> new.resume(left.text, kept::get) }
    }

    @Test fun theFormComesBackAsItWas() {
        val form = typed("e")
        val before = Navigator().apply { month = MonthKey(2026, 10); push(Screen.Edit("e"), hashMapOf(ENTRY_FORM to form)) }
        val after = before.endedAndOpened()
        assertEquals(MonthKey(2026, 10), after.month)
        assertEquals(Screen.Edit("e"), after.current)
        val back = checkNotNull(after.form())
        assertEquals(form.filledIn(today), back.filledIn(today))
        assertEquals(form.before, back.before)
        assertEquals(form.repeatId, back.repeatId)
        assertEquals(listOf(form.expression, form.kind, form.mainId, form.tagIds), listOf(back.expression, back.kind, back.mainId, back.tagIds))
        assertEquals(listOf("gone"), back.receipts.removed)
        assertContentEquals(byteArrayOf(1, 2, 3), back.receipts.added.single().data)
        assertTrue(after.canGoBack)
        // And once more, from what came back.
        assertEquals(form.filledIn(today), after.endedAndOpened().form()?.filledIn(today))
    }

    @Test fun anotherMonthIsLeftAfterAWhile() {
        val november = MonthKey.of(today()).plus(-1)
        val nav = Navigator().apply { month = november }
        nav.cameBack(MONTH_KEPT_MS)
        assertEquals(november, nav.month)
        nav.push(Screen.Edit())
        nav.cameBack(MONTH_KEPT_MS + 1)
        assertEquals(november, nav.month, "not under a form that is open")
        nav.back()
        nav.cameBack(MONTH_KEPT_MS + 1)
        assertEquals(MonthKey.of(today()), nav.month)

        // The same when Android ended the app meanwhile, or the phone was restarted.
        fun monthAfter(ms: Long, open: Navigator.() -> Unit = {}): MonthKey {
            val text = Navigator().apply { month = november; open() }.unfinished().text
            return Navigator().apply { resume(text, sinceBootMs() + ms) { null } }.month
        }
        assertEquals(november, monthAfter(MONTH_KEPT_MS / 2))
        assertEquals(MonthKey.of(today()), monthAfter(MONTH_KEPT_MS * 2))
        assertEquals(MonthKey.of(today()), monthAfter(-MONTH_KEPT_MS))
        assertEquals(november, monthAfter(MONTH_KEPT_MS * 2) { push(Screen.Edit(), hashMapOf(ENTRY_FORM to typed(null))) })
    }

    @Test fun aPhotoThatIsGoneIsLeftOut() {
        val before = Navigator().apply { push(Screen.Edit(), hashMapOf(ENTRY_FORM to typed(null))) }
        assertEquals(listOf("old"), before.endedAndOpened(photos = false).form()?.receipts?.ids)
    }

    @Test fun anotherScreenOverTheFormDoesNotHideIt() {
        val before = Navigator().apply { push(Screen.Edit(), hashMapOf(ENTRY_FORM to typed(null))); push(Screen.RecurringEdit("r")) }
        assertEquals("12+3", before.endedAndOpened().form()?.expression)
    }

    @Test fun aSecondFormOverTheFirstLosesNothing() {
        val before = Navigator().apply { push(Screen.Edit("e"), hashMapOf(ENTRY_FORM to typed("e"))); newEntry() }
        before.place.kept[ENTRY_FORM] = EntryForm(null).apply { expression = "7"; receipts.coming += "chosen" }
        assertEquals(listOf("new"), before.unfinished().photos.map { it.id })
        assertEquals(setOf("chosen"), before.unfinished().coming)
        val after = before.endedAndOpened()
        assertEquals(listOf("12+3", "7"), after.forms().map { it?.expression })
        assertEquals(listOf<Screen>(Screen.Edit("e"), Screen.Edit()), after.entryPlaces.map { it.screen })
        assertEquals(listOf("old", "new"), after.forms().first()?.receipts?.ids)
    }

    @Test fun aNewCategoryGoesToTheFormThatAskedForIt() {
        val nav = Navigator().apply { push(Screen.Edit("e")); push(Screen.RecurringEdit("r")); push(Screen.CategoryEdit(null, Kind.EXPENSE, null)) }
        val closed = nav.place
        nav.back()
        // Opened again from the same form.
        nav.reopen(closed)
        nav.made("new")
        assertEquals(Screen.RecurringEdit("r") to "new", nav.current to nav.place.newCategoryId)
        // And from the one below.
        nav.back()
        nav.reopen(closed)
        nav.made("other")
        assertEquals(Screen.Edit("e") to null, nav.current to nav.place.newCategoryId)
    }

    @Test fun aDeletedGoalLeavesNoPageOfIts() {
        val nav = Navigator().apply { push(Screen.Goals); push(Screen.GoalDetail("g")); push(Screen.GoalEdit("g")) }
        val closed = nav.place
        nav.goalDeleted("g")
        assertEquals(Screen.Goals, nav.current)
        nav.reopen(closed)
        nav.goalDeleted("g")
        assertEquals(Screen.Goals, nav.current)
        // The form was closed before that was done.
        nav.push(Screen.GoalDetail("g"))
        nav.goalDeleted("g")
        assertEquals(Screen.Goals, nav.current)
    }

    @Test fun photosThatAreNotReadyAreStillExpected() {
        // One from the gallery, one that the camera took and one that it has not taken yet.
        val form = typed(null).apply { receipts.taking += listOf("taken", "open"); receipts.coming += listOf("chosen", "taken") }
        val before = Navigator().apply { push(Screen.Edit(), hashMapOf(ENTRY_FORM to form)) }
        assertEquals(setOf("taken", "open", "chosen"), before.unfinished().coming)
        val after = checkNotNull(before.endedAndOpened(ready = listOf("taken", "chosen")).form()).receipts
        assertEquals(setOf("old", "new", "taken", "chosen"), after.ids.toSet())
        assertEquals(setOf("open"), after.taking)
        assertTrue(after.coming.isEmpty())
        // The camera still has its files, the gallery too.
        assertEquals(setOf("taken", "open"), checkNotNull(before.endedAndOpened().form()).receipts.taking)
    }

    @Test fun aNewMonthOpensOnItself() {
        val before = Navigator().apply { startDay(LocalDate(2020, 11, 30)); push(Screen.Edit("e"), hashMapOf(ENTRY_FORM to typed("e"))) }
        assertEquals(MonthKey(2020, 11), before.month)
        assertEquals(Navigator().month, before.endedAndOpened().month)
    }

    @Test fun aFileThatWasBeingSavedIsMentioned() = runBlocking {
        assertNull(Navigator().endedAndOpened().notice)
        OwnPicker.whileSaving { assertEquals(Res.string.file_not_saved, Navigator().endedAndOpened().notice) }
        assertNull(Navigator().endedAndOpened().notice)
    }

    @Test fun nothingComesBackWhenNothingWasOpen() {
        val after = Navigator().endedAndOpened()
        assertNull(after.form())
        assertFalse(after.canGoBack)
        Navigator().apply { resume("{ broken") { null } }.let { assertFalse(it.canGoBack) }
        // An entry that was not read yet: it is opened from the list again.
        assertNull(Navigator().apply { push(Screen.Edit("e"), hashMapOf(ENTRY_FORM to EntryForm("e", loaded = false))) }.endedAndOpened().form())
    }
}
