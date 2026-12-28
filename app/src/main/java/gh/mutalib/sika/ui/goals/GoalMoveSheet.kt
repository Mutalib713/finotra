package gh.mutalib.sika.ui.goals

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R
import gh.mutalib.sika.ledger.CashEntries
import gh.mutalib.sika.ledger.GoalProgress
import gh.mutalib.sika.ledger.Goals
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.ui.AmountField
import gh.mutalib.sika.ui.BoxLabel
import gh.mutalib.sika.ui.Chip
import gh.mutalib.sika.ui.CloseKeyboardWith
import gh.mutalib.sika.ui.DayPicker
import gh.mutalib.sika.ui.IconChip
import gh.mutalib.sika.ui.NoteField
import gh.mutalib.sika.ui.SaveButton
import gh.mutalib.sika.ui.SheetColumn
import gh.mutalib.sika.ui.home.ACCRA
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import java.time.LocalDate
import java.time.LocalTime
import gh.mutalib.sika.ui.TypedNote
import gh.mutalib.sika.ui.dayChip

// The sheet for putting money into a goal or taking it out.

/**
 * Put money into a goal, or take some out (PLAN G1). Every one is kept in the goal's history.
 *
 * ⚠ **Taking out more than is in the goal is refused, with the reason on the button**, never
 * trimmed to what is there. The database refuses it too.
 */
@Composable
fun GoalMoveSheet(
    progress: GoalProgress,
    startTakeOut: Boolean,
    onSave: (direction: Direction, amount: Long, occurredAt: Long, note: String?) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val key = progress.goal.id
    var takeOut by remember(key) { mutableStateOf(startTakeOut) }
    var amount by remember(key) { mutableStateOf("") }
    var note by remember(key) { mutableStateOf("") }
    // null = "Today", whichever day that is when he presses Save. Remembering the date itself
    // would keep yesterday's date in a sheet left open past midnight while still saying "Today".
    var picked by remember(key) { mutableStateOf<LocalDate?>(null) }
    var picking by remember(key) { mutableStateOf(false) }
    val opened = remember(key) { System.currentTimeMillis() }
    CloseKeyboardWith(key)

    val today = LocalDate.now(ACCRA)
    val date = picked ?: today
    val problem = Goals.moveProblem(amount, takeOut, progress.saved, occurredAtOnSave(picked), maxOf(System.currentTimeMillis(), opened))
    val parsed = CashEntries.amountOf(amount)
    val ready = problem == null && parsed != null

    SheetColumn(modifier) {
        Text(progress.goal.name, style = MaterialTheme.typography.headlineSmall, color = TextPrimary, maxLines = 1)
        Text(
            "In this goal now: ${progress.saved.asCedis()} of ${progress.goal.target.asCedis()}",
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
        )
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Put in", selected = !takeOut) { takeOut = false }
            Chip("Take out", selected = takeOut) { takeOut = true }
        }
        Spacer(Modifier.height(16.dp))

        BoxLabel("HOW MUCH?")
        AmountField(amount) { amount = it }
        Spacer(Modifier.height(16.dp))

        BoxLabel("A NOTE")
        NoteField(note, if (takeOut) "What it was for - optional" else "From allowance - optional") { note = it }
        Spacer(Modifier.height(16.dp))

        BoxLabel("WHEN?", gap = 8.dp)
        IconChip(R.drawable.ic_calendar, dayChip(date, today)) { picking = true }
        Spacer(Modifier.height(18.dp))

        SaveButton(
            ready = ready,
            label = when {
                ready -> (if (takeOut) "Take out " else "Put in ") + parsed.asCedis()
                else -> problem ?: "Type an amount"
            },
        ) {
            onSave(if (takeOut) Direction.OUT else Direction.IN, parsed ?: return@SaveButton, occurredAtOnSave(picked), note.trim().ifEmpty { null })
            onDismiss()
        }
        TypedNote(
            "This only changes the goal. Your balances, your cash left and your spending " +
                "stay exactly as they are.",
        )
    }

    if (picking) {
        DayPicker(start = date, onPick = { picked = it.takeIf { day -> day != today } }, onDismiss = { picking = false }) { it <= today }
    }
}

/** Read the clock when Save is pressed, not when the sheet last redrew. Today means now; an
 *  earlier day is stored at noon, so it sorts inside that day. */
internal fun occurredAtOnSave(picked: LocalDate?): Long {
    val today = LocalDate.now(ACCRA)
    val day = picked ?: today
    return if (day >= today) System.currentTimeMillis()
    else day.atTime(LocalTime.NOON).atZone(ACCRA).toInstant().toEpochMilli()
}
