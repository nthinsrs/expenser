package app.expenser.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.expenser.data.ExpenserRepository
import app.expenser.domain.Deposit
import app.expenser.domain.Goal
import app.expenser.domain.Keypad
import app.expenser.domain.Kind
import app.expenser.domain.Money
import app.expenser.resources.Res
import app.expenser.resources.amount
import app.expenser.resources.budget_of
import app.expenser.resources.date
import app.expenser.resources.delete
import app.expenser.resources.deleted
import app.expenser.resources.goal_date
import app.expenser.resources.goal_delete_body
import app.expenser.resources.goal_delete_title
import app.expenser.resources.goal_edit
import app.expenser.resources.goal_empty
import app.expenser.resources.goal_history
import app.expenser.resources.goal_new
import app.expenser.resources.goal_no_date
import app.expenser.resources.goal_none
import app.expenser.resources.goal_of
import app.expenser.resources.goal_only
import app.expenser.resources.goal_overdue
import app.expenser.resources.goal_per_month
import app.expenser.resources.goal_put
import app.expenser.resources.goal_reached
import app.expenser.resources.goal_take
import app.expenser.resources.goal_target
import app.expenser.resources.goal_to_go
import app.expenser.resources.goal_was_put
import app.expenser.resources.goal_was_taken
import app.expenser.resources.goals
import app.expenser.resources.goals_hint
import app.expenser.resources.name
import app.expenser.resources.save
import app.expenser.resources.undo
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/** How far a goal is, in words. */
@Composable
private fun goalNote(goal: Goal): String {
    val day = today()
    val perMonth = goal.perMonthCents(day)
    val date = goal.targetDate
    return when {
        goal.isReached -> stringResource(Res.string.goal_reached)
        perMonth != null && date != null -> stringResource(Res.string.goal_per_month, moneyCompact(perMonth), formatDate(date))
        date != null -> stringResource(Res.string.goal_overdue, moneyCompact(goal.missingCents))
        else -> stringResource(Res.string.goal_to_go, moneyCompact(goal.missingCents))
    }
}

@Composable
private fun GoalRow(goal: Goal, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp), Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(goal.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.width(12.dp))
            Note(stringResource(Res.string.budget_of, moneyCompact(goal.savedCents), moneyCompact(goal.targetCents)))
        }
        ProgressLine(goal.fraction, if (goal.isReached) LocalStatusColors.current.positive else MaterialTheme.colorScheme.primary)
        Note(goalNote(goal))
    }
}

/** The goals that are not reached yet, for the page of the current month. */
@Composable
fun GoalsCard(goals: List<Goal>, onOpen: (String) -> Unit) {
    SectionCard {
        SectionTitle(stringResource(Res.string.goals))
        goals.forEachIndexed { i, goal ->
            if (i > 0) Divider()
            GoalRow(goal) { onOpen(goal.id) }
        }
    }
}

@Composable
fun GoalsScreen(repository: ExpenserRepository, onBack: () -> Unit, onAdd: () -> Unit, onOpen: (String) -> Unit) {
    val goals by repository.goals.collectAsState(initial = null)
    ListScreen(stringResource(Res.string.goals), onBack, addLabel = stringResource(Res.string.goal_new), onAdd = onAdd) {
        val list = goals ?: return@ListScreen
        item("list") {
            SectionCard {
                if (list.isEmpty()) EmptyText(stringResource(Res.string.goal_none))
                list.sortedBy { it.isReached }.forEachIndexed { i, goal ->
                    if (i > 0) Divider()
                    GoalRow(goal) { onOpen(goal.id) }
                }
            }
        }
    }
}

@Composable
fun GoalScreen(repository: ExpenserRepository, goalId: String, onBack: () -> Unit, onEdit: () -> Unit) {
    val goals by repository.goals.collectAsState(initial = emptyList())
    val deposits by remember(goalId) { repository.deposits(goalId) }.collectAsState(initial = null)
    val store = rememberStoring()
    val snackbar = remember { SnackbarHostState() }
    // True to put money aside, false to take it out.
    var moving by remember { mutableStateOf<Boolean?>(null) }
    val goal = goals.firstOrNull { it.id == goalId }

    ListScreen(
        goal?.name.orEmpty(), onBack, snackbar = snackbar,
        actions = { IconButton(onClick = onEdit) { Icon(Icons.Rounded.Edit, stringResource(Res.string.goal_edit)) } },
    ) {
        if (goal == null) return@ListScreen
        item("header") {
            SectionCard {
                AnimatedAmount(goal.savedCents, MaterialTheme.typography.headlineMedium.merge(Tabular))
                Note(stringResource(Res.string.goal_of, moneyCompact(goal.targetCents)))
                Spacer(Modifier.height(12.dp))
                ProgressLine(goal.fraction, if (goal.isReached) LocalStatusColors.current.positive else MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(8.dp))
                Note(goalNote(goal))
                Spacer(Modifier.height(16.dp))
                PrimaryButton(stringResource(Res.string.goal_put), { moving = true })
                Spacer(Modifier.height(8.dp))
                SecondaryButton(stringResource(Res.string.goal_take), { moving = false }, enabled = goal.savedCents > 0)
            }
        }
        item("history") {
            SectionCard {
                SectionTitle(stringResource(Res.string.goal_history))
                if (deposits?.isEmpty() == true) EmptyText(stringResource(Res.string.goal_empty))
                deposits.orEmpty().forEachIndexed { i, d ->
                    if (i > 0) Divider()
                    val put = d.amountCents > 0
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(if (put) Res.string.goal_was_put else Res.string.goal_was_taken), style = MaterialTheme.typography.titleMedium)
                            Note(formatDate(d.date))
                        }
                        AmountText(d.amountCents, Kind.EXPENSE)
                        IconButton(onClick = {
                            store {
                                repository.setDepositDeleted(d.id, true)
                                snackbar.currentSnackbarData?.dismiss()
                                val answer = snackbar.showSnackbar(getString(Res.string.deleted), getString(Res.string.undo), duration = SnackbarDuration.Long)
                                if (answer == SnackbarResult.ActionPerformed) repository.setDepositDeleted(d.id, false)
                            }
                        }) { Icon(Icons.Rounded.DeleteOutline, stringResource(Res.string.delete), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
        }
    }

    val put = moving
    if (put != null && goal != null) {
        var amount by remember { mutableStateOf("") }
        var date by remember { mutableStateOf(today()) }
        val cents = Money.parseCents(amount) ?: 0
        val tooMuch = !put && cents > goal.savedCents
        FormDialog(
            stringResource(if (put) Res.string.goal_put else Res.string.goal_take), stringResource(Res.string.save),
            onDismiss = { moving = null },
            canConfirm = cents > 0 && !tooMuch,
            onConfirm = {
                moving = null
                store { repository.saveDeposit(Deposit(ExpenserRepository.newId(), goalId, if (put) cents else -cents, date)) }
            },
        ) {
            AmountField(
                amount, { amount = it }, stringResource(Res.string.amount),
                supporting = if (tooMuch) stringResource(Res.string.goal_only, money(goal.savedCents)) else null, isError = tooMuch,
            )
            Spacer(Modifier.height(8.dp))
            DateField(stringResource(Res.string.date), date, Modifier.fillMaxWidth()) { date = it }
        }
    }
}

@Composable
fun GoalEditScreen(repository: ExpenserRepository, goalId: String?, onDone: () -> Unit, onUnsaved: () -> Unit = onDone, onDeleted: () -> Unit) {
    val store = rememberStoring()
    var loaded by rememberOnScreen("loaded") { mutableStateOf(goalId == null) }
    var name by rememberOnScreen("name") { mutableStateOf("") }
    var target by rememberOnScreen("target") { mutableStateOf("") }
    var date by rememberOnScreen("date") { mutableStateOf<LocalDate?>(null) }
    var deleting by remember { mutableStateOf(false) }
    LaunchedEffect(goalId) {
        if (goalId == null || loaded) return@LaunchedEffect
        repository.goals.first().firstOrNull { it.id == goalId }?.let {
            name = it.name
            target = Keypad.fromCents(it.targetCents)
            date = it.targetDate
        }
        loaded = true
    }
    val cents = Money.parseCents(target) ?: 0
    val saver = rememberSaver()

    FormScreen(
        title = stringResource(if (goalId == null) Res.string.goal_new else Res.string.goal_edit),
        onClose = onDone,
        canSave = loaded && name.isNotBlank() && cents > 0,
        saver = saver,
        onSave = { saver.save { repository.saveGoal(Goal(goalId ?: ExpenserRepository.newId(), name, cents, date)); onDone() } },
        onUnsaved = onUnsaved.takeIf { rememberIsChanged(loaded, name, target, date) && !saver.busy },
        actions = {
            if (goalId != null) IconButton(onClick = { deleting = true }) { Icon(Icons.Rounded.DeleteOutline, stringResource(Res.string.delete)) }
        },
    ) {
        NameField(name, { name = it }, stringResource(Res.string.name))
        AmountField(target, { target = it }, stringResource(Res.string.goal_target))
        DateField(stringResource(Res.string.goal_date), date, Modifier.fillMaxWidth(), none = stringResource(Res.string.goal_no_date)) { date = it }
        if (date != null) TextButton(onClick = { date = null }) { Text(stringResource(Res.string.goal_no_date)) }
        Note(stringResource(Res.string.goals_hint))
    }
    if (deleting && goalId != null) {
        ConfirmDialog(
            stringResource(Res.string.goal_delete_title), stringResource(Res.string.goal_delete_body), stringResource(Res.string.delete),
            onDismiss = { deleting = false }, danger = true,
        ) { store({ deleting = false }) { repository.deleteGoal(goalId); onDeleted() } }
    }
}
