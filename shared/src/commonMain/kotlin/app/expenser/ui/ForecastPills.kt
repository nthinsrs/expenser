package app.expenser.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.expenser.domain.Forecast
import app.expenser.resources.Res
import app.expenser.resources.budget_over
import app.expenser.resources.close
import app.expenser.resources.forecast_title
import app.expenser.resources.forecast_usual_note
import app.expenser.resources.income
import app.expenser.resources.left_after_planned
import app.expenser.resources.left_per_day
import app.expenser.resources.likely_total
import app.expenser.resources.overall_budget
import app.expenser.resources.per_day_for
import app.expenser.resources.spent_so_far
import app.expenser.resources.still_planned
import app.expenser.resources.usual_spending
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** What can still be spent per day and what the month will probably come to, as far as either is known. */
@Composable
fun ForecastPills(forecast: Forecast) {
    val perDay = forecast.perDayCents ?: 0L.takeIf { forecast.isAllPlanned }
    val total = forecast.totalCents
    if (perDay == null && total == null) return
    var explain by remember { mutableStateOf(false) }
    val over = forecast.overText()
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (perDay != null) {
            StatPill(
                stringResource(Res.string.left_per_day), moneyCompact(perDay), Modifier.weight(1f),
                color = if (perDay == 0L) LocalStatusColors.current.warning else MaterialTheme.colorScheme.onSurface,
                onClick = { explain = true },
            )
        }
        if (total != null) {
            StatPill(
                stringResource(Res.string.likely_total), moneyCompact(total),
                Modifier.weight(1f).then(if (over != null) Modifier.semantics { stateDescription = over } else Modifier),
                color = if (over != null) LocalStatusColors.current.warning else MaterialTheme.colorScheme.onSurface,
                onClick = { explain = true },
            )
        }
    }
    if (explain) ForecastDialog(forecast) { explain = false }
}

/** "$300 over" when the month will probably come to more than there is. */
@Composable
private fun Forecast.overText(): String? {
    val over = (totalCents ?: return null) - (availableCents ?: return null)
    return if (over > 0) stringResource(Res.string.budget_over, moneyCompact(over)) else null
}

@Composable
private fun ForecastDialog(f: Forecast, onDismiss: () -> Unit) {
    FormDialog(stringResource(Res.string.forecast_title), confirm = null, onDismiss, dismiss = stringResource(Res.string.close)) {
        TotalLine(stringResource(Res.string.spent_so_far), money(f.spentCents))
        TotalLine(stringResource(Res.string.still_planned), money(f.plannedCents))
        val total = f.totalCents
        if (total != null) {
            TotalLine(stringResource(Res.string.usual_spending), "≈ " + moneyCompact((total - f.spentCents - f.plannedCents).coerceAtLeast(0) / 100 * 100))
            TotalLine(stringResource(Res.string.likely_total), "≈ " + moneyCompact(total), strong = true)
            f.overText()?.let { Note(it) }
            Note(stringResource(Res.string.forecast_usual_note))
        }
        val perDay = f.perDayCents
        if (f.availableCents != null) {
            Spacer(Modifier.height(16.dp))
            TotalLine(stringResource(if (f.fromBudget) Res.string.overall_budget else Res.string.income), money(f.availableCents))
            TotalLine(stringResource(Res.string.left_after_planned), money(f.availableCents - f.spentCents - f.plannedCents))
            if (perDay != null) TotalLine(pluralStringResource(Res.plurals.per_day_for, f.daysLeft, f.daysLeft.toString()), moneyCompact(perDay), strong = true)
        }
    }
}
