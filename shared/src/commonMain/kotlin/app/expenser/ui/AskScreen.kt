package app.expenser.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.expenser.data.ExpenserRepository
import app.expenser.domain.AskText
import app.expenser.domain.AskWords
import app.expenser.domain.Kind
import app.expenser.domain.Money
import app.expenser.domain.MonthKey
import app.expenser.resources.Res
import app.expenser.resources.ask_by_shop
import app.expenser.resources.ask_e_transfers
import app.expenser.resources.ask_facts
import app.expenser.resources.ask_failed
import app.expenser.resources.ask_line
import app.expenser.resources.ask_no_description
import app.expenser.resources.ask_note
import app.expenser.resources.ask_period
import app.expenser.resources.ask_preview
import app.expenser.resources.ask_request
import app.expenser.resources.ask_rest
import app.expenser.resources.ask_shops
import app.expenser.resources.ask_shops_hint
import app.expenser.resources.ask_times
import app.expenser.resources.ask_title
import app.expenser.resources.ask_unfinished
import app.expenser.resources.copied
import app.expenser.resources.copy
import app.expenser.resources.months_12
import app.expenser.resources.period_3_months
import app.expenser.resources.report_empty
import app.expenser.resources.share
import app.expenser.resources.total
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/** The text for [months] and [withShops]; null when nothing was spent then. */
private class Asked(val months: Int, val withShops: Boolean, val text: String?)

/** Hands the spending as text to an AI app. What is on screen is what goes out, word for word. */
@Composable
fun AskScreen(repository: ExpenserRepository, onClose: () -> Unit, sharing: TextSharing = rememberTextSharing()) {
    val entries by repository.allEntries.collectAsState(initial = null)
    val categories by repository.categories.collectAsState(initial = null)
    var months by rememberOnScreen("months") { mutableStateOf(3) }
    var withShops by rememberOnScreen("shops") { mutableStateOf(false) }
    val today = LocalDay.current
    val words = askWords()
    val asked by computed(entries, categories, months, withShops, today, words) {
        val all = entries
        val named = categories
        if (all == null || named == null) null else Asked(months, withShops, AskText.of(all, named, today, months, withShops, words))
    }
    // The last text stays on screen until the new one is there, but it must not go out: it can hold what was just switched off.
    val text = asked?.takeIf { it.months == months && it.withShops == withShops }?.text
    val hasMore = remember(entries, today) {
        val start = MonthKey.of(today).plus(-2).firstDay
        entries?.any { it.kind == Kind.EXPENSE && it.date < start } == true
    }

    val saver = rememberSaver()
    val scope = rememberCoroutineScope()
    var lastShared by remember { mutableStateOf(0L) }
    fun say(message: StringResource) = scope.launch {
        saver.snackbar.currentSnackbarData?.dismiss()
        saver.snackbar.showSnackbar(getString(message))
    }

    FormScreen(
        title = stringResource(Res.string.ask_title),
        onClose = onClose,
        canSave = text != null,
        saver = saver,
        onSave = {
            val time = sinceBootMs()
            if (text != null && time - lastShared >= DOUBLE_TAP_MS) {
                lastShared = time
                if (!sharing.share(text)) say(Res.string.ask_failed)
            }
        },
        actions = {
            IconButton(onClick = { if (text != null && sharing.copy(text)) say(Res.string.copied) }, enabled = text != null) {
                Icon(Icons.Rounded.ContentCopy, stringResource(Res.string.copy))
            }
        },
        saveLabel = stringResource(Res.string.share),
        aboveSave = { Note(stringResource(Res.string.ask_note), Modifier.padding(bottom = 12.dp)) },
    ) {
        SectionCard {
            if (hasMore) {
                Choice(listOf(3 to Res.string.period_3_months, 12 to Res.string.months_12), months) { months = it }
                Spacer(Modifier.height(8.dp))
            }
            SwitchRow(stringResource(Res.string.ask_shops), withShops, stringResource(Res.string.ask_shops_hint)) { withShops = it }
        }
        asked?.let {
            SectionCard {
                SectionTitle(stringResource(Res.string.ask_preview))
                if (it.text == null) EmptyText(stringResource(Res.string.report_empty)) else Text(it.text, style = MaterialTheme.typography.bodyMedium.merge(Tabular))
            }
        }
    }
}

@Composable
private fun askWords(): AskWords {
    val texts = listOf(
        Res.string.ask_request, Res.string.ask_period, Res.string.ask_unfinished, Res.string.ask_facts, Res.string.total, Res.string.ask_by_shop,
        Res.string.ask_no_description, Res.string.ask_e_transfers, Res.string.ask_times, Res.string.ask_rest, Res.string.ask_line,
    ).map { stringResource(it) }
    val dates = dateWords()
    val nameOf = categoryNameResolver()
    val language = currentLanguage()
    return remember(texts, dates, nameOf, language) {
        AskWords(
            request = texts[0], period = texts[1], unfinished = texts[2], facts = texts[3], total = texts[4], shops = texts[5],
            noDescription = texts[6], eTransfers = texts[7], times = texts[8], rest = texts[9], line = texts[10],
            date = { dates.date(it) }, month = dates::month, monthInText = dates::inText,
            money = { Money.format(it, language) }, nameOf = nameOf,
        )
    }
}
