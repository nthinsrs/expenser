package app.expenser.ui

import app.expenser.domain.Kind
import app.expenser.domain.MonthKey
import app.expenser.domain.RecurrenceRule
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What comes back after Android ended the app in the background. */
class UnfinishedTest {
    private val today = LocalDate(2026, 12, 23)

    private fun Navigator.form() = entryPlace?.kept?.get(ENTRY_FORM) as? EntryForm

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
        receipts.add(byteArrayOf(1, 2, 3))
    }

    private fun Navigator.endedAndOpened(photos: Boolean = true): Navigator {
        val left = unfinished()
        return Navigator().also { new -> new.resume(left.text) { id -> left.photos.firstOrNull { it.id == id }?.data.takeIf { photos } } }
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
        assertEquals(listOf(form.expression, form.kind, form.mainId, form.tagIds), listOf(back.expression, back.kind, back.mainId, back.tagIds))
        assertEquals(listOf("gone"), back.receipts.removed)
        assertContentEquals(byteArrayOf(1, 2, 3), back.receipts.added.single().data)
        assertTrue(after.canGoBack)
        // And once more, from what came back.
        assertEquals(form.filledIn(today), after.endedAndOpened().form()?.filledIn(today))
    }

    @Test fun aPhotoThatIsGoneIsLeftOut() {
        val before = Navigator().apply { push(Screen.Edit(), hashMapOf(ENTRY_FORM to typed(null))) }
        assertEquals(listOf("old"), before.endedAndOpened(photos = false).form()?.receipts?.ids)
    }

    @Test fun anotherScreenOverTheFormDoesNotHideIt() {
        val before = Navigator().apply { push(Screen.Edit(), hashMapOf(ENTRY_FORM to typed(null))); push(Screen.RecurringEdit("r")) }
        assertEquals("12+3", before.endedAndOpened().form()?.expression)
    }

    @Test fun thePhotoBeingTakenIsStillExpected() {
        val before = Navigator().apply { push(Screen.Edit(), hashMapOf(ENTRY_FORM to typed(null).apply { receipts.isTaking = true })) }
        assertTrue(before.endedAndOpened().isTakingPhoto)
        assertFalse(Navigator().isTakingPhoto)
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
