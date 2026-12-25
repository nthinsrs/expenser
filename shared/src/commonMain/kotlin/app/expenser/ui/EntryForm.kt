package app.expenser.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.expenser.data.ExpenserRepository
import app.expenser.data.NewReceipt
import app.expenser.domain.Calculator
import app.expenser.domain.Keypad
import app.expenser.domain.Kind
import app.expenser.domain.MonthKey
import app.expenser.domain.RecurrenceRule
import app.expenser.resources.Res
import app.expenser.resources.file_not_saved
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Everything that was typed and chosen in the form of an entry. */
@Stable
class EntryForm(
    entryId: String? = null,
    amountCents: Long? = null,
    kind: Kind = Kind.EXPENSE,
    categoryId: String? = null,
    description: String = "",
    date: LocalDate? = null,
    /** False while a stored entry still has to be read. */
    loaded: Boolean = true,
) {
    var loaded by mutableStateOf(loaded)
    var expression by mutableStateOf(amountCents?.let(Keypad::fromCents).orEmpty())

    /** An amount that was there already: the first digit starts a new one. */
    var isGiven by mutableStateOf(amountCents != null)
    var kind by mutableStateOf(kind)
    var categoryId by mutableStateOf(categoryId)
    var openParentId by mutableStateOf<String?>(null)
    var description by mutableStateOf(description)

    /** Null stands for today, also when that changes while the form is open. */
    var picked by mutableStateOf(date)
    var recurringId by mutableStateOf<String?>(null)

    /** Makes a recurring entry of this one when it is saved. */
    var repeat by mutableStateOf<RecurrenceRule?>(null)

    /** The id of that recurring entry, so that saving twice does not make two. */
    var repeatId = ExpenserRepository.newId()
        internal set

    /** For a split purchase, the id of its main entry, whichever part was opened. */
    var mainId by mutableStateOf(entryId ?: ExpenserRepository.newId())
    val parts = mutableStateListOf<SplitPart>()
    var tagIds by mutableStateOf(emptyList<String>())
    val receipts = ReceiptDraft()

    /** What was there before anything was changed. */
    internal var before by mutableStateOf<FilledIn?>(null)

    internal fun filledIn(today: LocalDate) = FilledIn(
        Calculator.evaluate(expression)?.toString() ?: expression, categoryId, description.trim(), picked ?: today,
        parts.toList(), tagIds.toSet(), receipts.ids, repeat,
    )

    internal fun store(entryId: String?) = StoredForm(
        entryId, expression, isGiven, kind, categoryId, openParentId, description, picked, recurringId, repeat, repeatId, mainId,
        parts.toList(), tagIds, receipts.store(), before,
    )
}

/** What a form holds, to know whether anything was changed. */
@Serializable
internal data class FilledIn(
    val amount: String,
    val categoryId: String?,
    val description: String,
    val date: LocalDate,
    val parts: List<SplitPart>,
    val tagIds: Set<String>,
    val receipts: List<String>,
    val repeat: RecurrenceRule?,
)

@Serializable
internal class StoredForm(
    val entryId: String?,
    private val expression: String,
    private val isGiven: Boolean,
    private val kind: Kind,
    private val categoryId: String?,
    private val openParentId: String?,
    private val description: String,
    private val picked: LocalDate?,
    private val recurringId: String?,
    private val repeat: RecurrenceRule?,
    private val repeatId: String,
    private val mainId: String,
    private val parts: List<SplitPart>,
    private val tagIds: List<String>,
    private val receipts: StoredReceipts,
    private val before: FilledIn?,
) {
    fun open(photo: (String) -> ByteArray?) = EntryForm(entryId, null, kind, categoryId, description, picked).also {
        it.expression = expression
        it.isGiven = isGiven
        it.openParentId = openParentId
        it.recurringId = recurringId
        it.repeat = repeat
        it.repeatId = repeatId
        it.mainId = mainId
        it.parts += parts
        it.tagIds = tagIds
        it.receipts.restore(receipts, photo)
        it.before = before
    }
}

/** [month] is null for the current one, which can be another one by the time the app is opened again. [at] is when this was stored. */
@Serializable
private class StoredScreens(val month: String? = null, val forms: List<StoredForm> = emptyList(), val wasSaving: Boolean = false, val at: Long = -1)

/**
 * What must not be lost when Android ends the app in the background: the month on screen and the entries being typed.
 * That can be more than one: the widget opens a new one over an entry that is being changed.
 * Its new [photos] are too large to go along in [text]. Those with the ids in [coming] are not ready yet.
 */
class Unfinished(val text: String, val photos: List<NewReceipt>, val coming: Set<String>)

fun Navigator.unfinished(): Unfinished {
    val forms = entryPlaces.mapNotNull { place ->
        // Nothing was typed yet while the entry is still being read.
        (place.kept[ENTRY_FORM] as? EntryForm)?.takeIf { it.loaded }?.let { (place.screen as Screen.Edit).entryId to it }
    }
    val text = Json.encodeToString(StoredScreens(chosenMonth?.text, forms.map { (id, form) -> form.store(id) }, OwnPicker.isSaving, sinceBootMs()))
    return Unfinished(text, forms.flatMap { (_, form) -> form.receipts.added }, forms.flatMapTo(HashSet()) { (_, form) -> form.receipts.unfinished })
}

/** Opens again what [Unfinished.text] holds. [photo] gives back the photos by their id. */
fun Navigator.resume(text: String, photo: (String) -> ByteArray?) = resume(text, sinceBootMs(), photo)

internal fun Navigator.resume(text: String, now: Long, photo: (String) -> ByteArray?) {
    val stored = runCatching { Json.decodeFromString<StoredScreens>(text) }.getOrNull() ?: return
    stored.month?.let(MonthKey::parse)?.let { month = it }
    stored.forms.forEach { push(Screen.Edit(it.entryId), hashMapOf(ENTRY_FORM to it.open(photo))) }
    // The clock starts again with the phone: a time that is still to come was long ago.
    cameBack((now - stored.at).takeIf { it >= 0 && stored.at >= 0 } ?: Long.MAX_VALUE)
    // The file was made by then, but it is empty.
    if (stored.wasSaving) notice = Res.string.file_not_saved
}

internal const val ENTRY_FORM = "form"
