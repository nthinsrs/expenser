package app.expenser.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.WavingHand
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import app.expenser.data.ExpenserRepository
import app.expenser.domain.Budgets
import app.expenser.domain.ImportFile
import app.expenser.resources.Res
import app.expenser.resources.by_category
import app.expenser.resources.done
import app.expenser.resources.next
import app.expenser.resources.overall_budget
import app.expenser.resources.overall_budget_hint
import app.expenser.resources.setup_backup_note
import app.expenser.resources.setup_budget
import app.expenser.resources.setup_budget_body
import app.expenser.resources.setup_budget_categories
import app.expenser.resources.setup_safety
import app.expenser.resources.setup_safety_body
import app.expenser.resources.setup_start
import app.expenser.resources.setup_start_body
import app.expenser.resources.usually_month
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** What a new app asks, one screen each. All of it is in Settings too. */
enum class SetupStep(internal val icon: ImageVector, internal val title: StringResource, internal val body: StringResource) {
    START(Icons.Rounded.WavingHand, Res.string.setup_start, Res.string.setup_start_body),
    BUDGET(Icons.Rounded.Savings, Res.string.setup_budget, Res.string.setup_budget_body),
    SAFETY(Icons.Rounded.Lock, Res.string.setup_safety, Res.string.setup_safety_body),
}

@Composable
fun SetupScreen(
    repository: ExpenserRepository,
    step: SetupStep,
    onStep: (SetupStep) -> Unit,
    onBack: () -> Unit,
    onDone: () -> Unit,
    onImport: (ImportFile) -> Unit,
    onBudgets: () -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    val tools = rememberDataTools(repository, snackbar)
    val steps = SetupStep.entries
    val next = steps.getOrNull(step.ordinal + 1)

    StepScreen(
        step = step.ordinal, count = steps.size, icon = step.icon,
        title = stringResource(step.title), body = stringResource(step.body),
        nextLabel = stringResource(if (next == null) Res.string.done else Res.string.next),
        onNext = { if (next == null) onDone() else onStep(next) },
        onBack = onBack.takeIf { step != steps.first() },
        onSkip = onDone.takeIf { next != null },
        canLeave = !tools.busy,
        snackbar = snackbar,
    ) {
        when (step) {
            SetupStep.START -> {
                RestoreRow(tools)
                Divider()
                ImportFileRow(tools, onImport)
                BusyLine(tools.busy)
            }
            SetupStep.BUDGET -> {
                OverallBudgetRow(repository)
                Divider()
                NavRow(
                    stringResource(Res.string.by_category),
                    subtitle = stringResource(Res.string.setup_budget_categories),
                    leading = { SettingIcon(Icons.Rounded.Category) },
                    onClick = onBudgets,
                )
                Divider()
                BudgetAlertsRow(repository, snackbar)
            }
            SetupStep.SAFETY -> {
                AppLockRow(repository)
                Divider()
                AutoBackupRow(repository, tools)
                Spacer(Modifier.height(8.dp))
                Note(stringResource(Res.string.setup_backup_note))
                BusyLine(tools.busy)
            }
        }
    }
}

@Composable
private fun OverallBudgetRow(repository: ExpenserRepository) {
    val categories by repository.categories.collectAsState(initial = emptyList())
    val entries by repository.allEntries.collectAsState(initial = emptyList())
    val budget by repository.settingFlow(ExpenserRepository.OVERALL_BUDGET_KEY).collectAsState(initial = null)
    // Known when a statement or a backup was brought in a moment ago.
    val usual = remember(entries, categories) { Budgets.usual(categories, entries, today())[Budgets.OVERALL] }
    var editing by remember { mutableStateOf(false) }
    val cents = budget?.toLongOrNull()
    NavRow(
        stringResource(Res.string.overall_budget),
        subtitle = when {
            cents != null -> moneyCompact(cents)
            usual != null -> stringResource(Res.string.usually_month, moneyCompact(usual))
            else -> stringResource(Res.string.overall_budget_hint)
        },
        leading = { SettingIcon(Icons.Rounded.Savings) },
    ) { editing = true }
    if (editing) BudgetDialog(repository, BudgetOf.All, usual) { editing = false }
}
