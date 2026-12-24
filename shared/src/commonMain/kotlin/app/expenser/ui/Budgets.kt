package app.expenser.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.expenser.data.ExpenserRepository
import app.expenser.domain.Budgets
import app.expenser.domain.Category
import app.expenser.domain.Keypad
import app.expenser.domain.Kind
import app.expenser.domain.Money
import app.expenser.domain.MonthAggregator
import app.expenser.domain.MonthKey
import app.expenser.resources.Res
import app.expenser.resources.budgets
import app.expenser.resources.budgets_none
import app.expenser.resources.budgets_over_overall
import app.expenser.resources.budgets_total
import app.expenser.resources.by_category
import app.expenser.resources.carries_over
import app.expenser.resources.carry_budget
import app.expenser.resources.carry_budget_hint
import app.expenser.resources.monthly_budget
import app.expenser.resources.new_category
import app.expenser.resources.no_budget_hint
import app.expenser.resources.not_set
import app.expenser.resources.overall_budget
import app.expenser.resources.remove_budget
import app.expenser.resources.save
import app.expenser.resources.set_budget
import app.expenser.resources.usually_month
import app.expenser.resources.without_budget
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** All monthly budgets in one place: the one for all spending, and one for each category. */
@Composable
fun BudgetsScreen(repository: ExpenserRepository, onBack: () -> Unit, onNewCategory: () -> Unit) {
    val categories by repository.categories.collectAsState(initial = emptyList())
    val today = today()
    val month = MonthKey.of(today)
    val all by repository.allEntries.collectAsState(initial = null)
    val ofMonth by remember(month) { repository.entriesForMonth(month) }.collectAsState(initial = null)
    val budgets by remember(month) { repository.budgets(month) }.collectAsState(initial = null)
    val overallCarry by repository.settingFlow(ExpenserRepository.BUDGET_CARRY_KEY).collectAsState(initial = null)
    val summary = remember(ofMonth, budgets, categories) { ofMonth?.let { entries -> budgets?.let { MonthAggregator.summarize(categories, entries, it) } } }
    val usually by computed(all, categories, today) { Budgets.usual(categories, all.orEmpty(), today) }
    val usual = usually.orEmpty()
    var editing by remember { mutableStateOf<BudgetOf?>(null) }

    ListScreen(
        stringResource(Res.string.budgets), onBack, subtitle = monthTitle(month),
        addLabel = stringResource(Res.string.new_category), onAdd = onNewCategory,
    ) {
        if (summary == null || categories.isEmpty()) return@ListScreen
        val tops = categories.filter { it.kind == Kind.EXPENSE && it.parentId == null && !it.archived }.sortedBy { it.sortOrder }
        val rows = summary.expenseRows.associateBy { it.category.id }
        val (with, without) = tops.partition { it.monthlyBudgetCents != null }
        item("overall") {
            SectionCard {
                if (summary.overall == null) {
                    NavRow(
                        stringResource(Res.string.overall_budget),
                        subtitle = usual[Budgets.OVERALL]?.let { stringResource(Res.string.usually_month, moneyCompact(it)) } ?: stringResource(Res.string.not_set),
                        leading = { SettingIcon(Icons.Rounded.Savings) },
                        trailing = { Icon(Icons.Rounded.Add, null) },
                    ) { editing = BudgetOf.All }
                } else {
                    SpentRow(
                        leading = { SettingIcon(Icons.Rounded.Savings) },
                        title = stringResource(Res.string.overall_budget),
                        note = if (overallCarry.isNullOrEmpty()) null else stringResource(Res.string.carries_over),
                        cents = summary.spentCents,
                        budget = summary.overall,
                    ) { editing = BudgetOf.All }
                }
            }
        }
        item("with") {
            SectionCard {
                SectionTitle(stringResource(Res.string.by_category))
                if (with.isEmpty()) EmptyText(stringResource(Res.string.budgets_none))
                with.forEachIndexed { i, category ->
                    if (i > 0) Divider()
                    rows[category.id]?.let { row ->
                        CategoryRow(row, if (category.carryFrom == null) null else stringResource(Res.string.carries_over)) { editing = BudgetOf.One(category) }
                    }
                }
                if (with.size > 1) {
                    val total = with.sumOf { it.monthlyBudgetCents ?: 0 }
                    Divider()
                    Spacer(Modifier.height(8.dp))
                    TotalLine(stringResource(Res.string.budgets_total), moneyCompact(total), strong = true)
                    val overall = summary.overall
                    if (overall != null && total > overall.budgetCents - overall.carriedCents) Note(stringResource(Res.string.budgets_over_overall))
                }
            }
        }
        if (without.isNotEmpty()) {
            item("without") {
                SectionCard {
                    SectionTitle(stringResource(Res.string.without_budget))
                    without.forEachIndexed { i, category ->
                        if (i > 0) Divider()
                        NavRow(
                            category.displayName(),
                            subtitle = usual[category.id]?.let { stringResource(Res.string.usually_month, moneyCompact(it)) },
                            leading = { CategoryBadge(category) },
                            trailing = { Icon(Icons.Rounded.Add, stringResource(Res.string.set_budget)) },
                        ) { editing = BudgetOf.One(category) }
                    }
                }
            }
        }
    }
    editing?.let { BudgetDialog(repository, it, usual[it.id]) { editing = null } }
}

/** Which budget a dialog is about. */
sealed interface BudgetOf {
    val id: String

    data object All : BudgetOf {
        override val id get() = Budgets.OVERALL
    }

    data class One(val category: Category) : BudgetOf {
        override val id get() = category.id
    }
}

/** Sets, changes or removes one budget. [usualCents] is what such a month usually costs. */
@Composable
fun BudgetDialog(repository: ExpenserRepository, of: BudgetOf, usualCents: Long?, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var before by remember { mutableStateOf<Long?>(null) }
    var text by remember { mutableStateOf("") }
    var carry by remember { mutableStateOf(false) }
    LaunchedEffect(of) {
        val (cents, carries) = when (of) {
            BudgetOf.All -> repository.setting(ExpenserRepository.OVERALL_BUDGET_KEY)?.toLongOrNull() to
                !repository.setting(ExpenserRepository.BUDGET_CARRY_KEY).isNullOrEmpty()
            is BudgetOf.One -> of.category.monthlyBudgetCents to (of.category.carryFrom != null)
        }
        before = cents
        text = cents?.let(Keypad::fromCents).orEmpty()
        carry = carries
    }

    // Saved first: closing ends this scope.
    fun save(cents: Long?) = scope.launch {
        when (of) {
            BudgetOf.All -> repository.setOverallBudget(cents, carry)
            is BudgetOf.One -> repository.setBudget(of.category, cents, carry)
        }
        onClose()
    }

    val cents = Money.parseCents(text)
    FormDialog(
        if (of is BudgetOf.One) of.category.displayName() else stringResource(Res.string.overall_budget),
        stringResource(Res.string.save),
        onDismiss = onClose,
        // Zero is no budget.
        canConfirm = cents != null && (cents > 0 || before != null),
        onConfirm = { save(cents?.takeIf { it > 0 }) },
    ) {
        BudgetFields(text, { text = it }, carry, { carry = it }, usualCents)
        if (before != null) TextButton(onClick = { save(null) }) { Text(stringResource(Res.string.remove_budget)) }
    }
}

/** The amount and what happens to the rest of it, the same in the dialog and in the form of a category. */
@Composable
fun BudgetFields(
    text: String,
    onText: (String) -> Unit,
    carry: Boolean,
    onCarry: (Boolean) -> Unit,
    usualCents: Long? = null,
    optional: Boolean = false,
) {
    val hint = when {
        usualCents != null -> stringResource(Res.string.usually_month, moneyCompact(usualCents))
        optional -> stringResource(Res.string.no_budget_hint)
        else -> null
    }
    AmountField(text, onText, stringResource(Res.string.monthly_budget), supporting = hint)
    if (!optional || text.isNotBlank()) {
        SwitchRow(stringResource(Res.string.carry_budget), carry, subtitle = stringResource(Res.string.carry_budget_hint), onChange = onCarry)
    }
}
