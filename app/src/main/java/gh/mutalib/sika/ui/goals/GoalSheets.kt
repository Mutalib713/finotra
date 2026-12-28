package gh.mutalib.sika.ui.goals

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R
import gh.mutalib.sika.data.GoalEntity
import gh.mutalib.sika.ledger.CashEntries
import gh.mutalib.sika.ledger.Goals
import gh.mutalib.sika.parser.asPlainCedis
import gh.mutalib.sika.data.NAME_LIMIT
import gh.mutalib.sika.ui.AmountField
import gh.mutalib.sika.ui.BoxLabel
import gh.mutalib.sika.ui.CloseKeyboardWith
import gh.mutalib.sika.ui.DayPicker
import gh.mutalib.sika.ui.Field
import gh.mutalib.sika.ui.IconChip
import gh.mutalib.sika.ui.SaveButton
import gh.mutalib.sika.ui.SheetColumn
import gh.mutalib.sika.ui.TextBox
import gh.mutalib.sika.ui.home.ACCRA
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import java.time.LocalDate
import gh.mutalib.sika.ui.TypedNote

/**
 * Make a savings goal, or change one (PLAN G1): what for, how much, and by when (optional).
 *
 * ⚠ **Nothing is written until Save**, as on every sheet in the app.
 *
 * @param goal the goal being changed, or null for a new one.
 */
@Composable
fun GoalSheet(
    goal: GoalEntity?,
    onSave: (name: String, target: Long, targetDay: Long?) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val key = goal?.id ?: -1L
    var name by remember(key) { mutableStateOf(goal?.name.orEmpty()) }
    var target by remember(key) { mutableStateOf(goal?.target?.asPlainCedis().orEmpty()) }
    var day by remember(key) { mutableStateOf(goal?.targetDay?.let(LocalDate::ofEpochDay)) }
    var picking by remember(key) { mutableStateOf(false) }
    CloseKeyboardWith(key)

    val today = LocalDate.now(ACCRA)
    val problem = Goals.goalProblem(name, target)
    val parsed = CashEntries.amountOf(target)
    val changed = goal == null || name.trim() != goal.name || parsed != goal.target ||
        day?.toEpochDay() != goal.targetDay
    val ready = problem == null && parsed != null && changed

    SheetColumn(modifier) {
        Text(
            if (goal == null) "New savings goal" else "Change this goal",
            style = MaterialTheme.typography.headlineSmall,
            color = TextPrimary,
        )
        Spacer(Modifier.height(14.dp))

        BoxLabel("WHAT ARE YOU SAVING FOR?")
        Field(filled = name.isNotEmpty()) {
            TextBox(
                value = name,
                hint = "Laptop, fees, a phone",
                onChange = { name = it.take(NAME_LIMIT) },
                keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
            )
        }
        Spacer(Modifier.height(16.dp))

        BoxLabel("TARGET")
        AmountField(target) { target = it }
        Spacer(Modifier.height(16.dp))

        BoxLabel("BY WHEN? OPTIONAL", gap = 8.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconChip(R.drawable.ic_calendar, day?.let { Goals.dateText(it, today) } ?: "No date") { picking = true }
            if (day != null) IconChip(R.drawable.ic_close, "No date") { day = null }
        }
        if (day?.isBefore(today) == true) {
            Spacer(Modifier.height(6.dp))
            Text("This date has passed. Pick a new one, or keep it.", style = MaterialTheme.typography.bodySmall, color = TextMuted)
        }
        Spacer(Modifier.height(18.dp))

        SaveButton(
            ready = ready,
            label = when {
                ready -> if (goal == null) "Save goal" else "Save changes"
                problem != null -> problem
                else -> "Saved"
            },
        ) {
            onSave(name.trim(), parsed ?: return@SaveButton, day?.toEpochDay())
            onDismiss()
        }
        TypedNote(
            "A goal is your own note of what you set aside. It doesn't move any real " +
                "money, and it never counts as spending.",
        )
    }

    if (picking) {
        // A goal's date is in the future, so days before today can't be picked (an old date
        // already on a goal is kept until he changes it).
        DayPicker(start = day ?: today.plusMonths(1), onPick = { day = it }, onDismiss = { picking = false }) { it >= today }
    }
}
