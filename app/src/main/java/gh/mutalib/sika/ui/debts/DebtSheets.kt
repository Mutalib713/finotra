package gh.mutalib.sika.ui.debts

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
import gh.mutalib.sika.data.DebtKind
import gh.mutalib.sika.ledger.CashEntries
import gh.mutalib.sika.ledger.DebtBook
import gh.mutalib.sika.ledger.Debts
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
import gh.mutalib.sika.ui.goals.occurredAtOnSave
import gh.mutalib.sika.ui.home.ACCRA
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import java.time.LocalDate
import gh.mutalib.sika.ui.TypedNote
import gh.mutalib.sika.ui.dayChip

// The sheet for typing a debt by hand.

/**
 * A debt typed by hand (PLAN D1): cash lent, money borrowed, a debt from before Sika, or being
 * paid back in cash. Like the goal sheets: nothing is written until Save, and a grey Save says
 * why in words.
 *
 * @param startKind the kind the sheet opens on, or null for "I lent".
 * @param startPerson the person, when opened from their page.
 */
@Composable
fun DebtSheet(
    book: DebtBook,
    startKind: DebtKind?,
    startPerson: String?,
    onSave: (person: String, kind: DebtKind, amount: Long, occurredAt: Long, note: String?) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var kind by remember { mutableStateOf(startKind ?: DebtKind.LENT) }
    var person by remember { mutableStateOf(startPerson.orEmpty()) }
    var amount by remember { mutableStateOf(amountToSettle(book, startKind, startPerson)) }
    var note by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf<LocalDate?>(null) }
    var picking by remember { mutableStateOf(false) }
    CloseKeyboardWith(0L)

    val today = LocalDate.now(ACCRA)
    val date = picked ?: today
    val problem = Debts.typedProblem(person, amount, kind, book.lines)
    val parsed = CashEntries.amountOf(amount)
    val ready = problem == null && parsed != null

    SheetColumn(modifier) {
        Text("A debt", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
        Text(
            "Cash, or from before Finotra. For a payment Finotra read, open the payment instead.",
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
        )
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("I lent", selected = kind == DebtKind.LENT) { kind = DebtKind.LENT }
            Chip("I borrowed", selected = kind == DebtKind.BORROWED) { kind = DebtKind.BORROWED }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("They paid back", selected = kind == DebtKind.REPAID_TO_ME) { kind = DebtKind.REPAID_TO_ME }
            Chip("I paid back", selected = kind == DebtKind.REPAID_BY_ME) { kind = DebtKind.REPAID_BY_ME }
        }
        Spacer(Modifier.height(16.dp))

        BoxLabel("WHO?")
        NameField(person, "Ama, Kofi Mensah") { person = it }
        Suggestions(Debts.suggestions(book.people, kind, null).filter { Debts.key(it) != Debts.key(person) }) { person = it }
        Spacer(Modifier.height(16.dp))

        BoxLabel("HOW MUCH?")
        AmountField(amount) { amount = it }
        Spacer(Modifier.height(16.dp))

        BoxLabel("A NOTE")
        NoteField(note, "What it was for - optional") { note = it }
        Spacer(Modifier.height(16.dp))

        BoxLabel("WHEN?", gap = 8.dp)
        IconChip(R.drawable.ic_calendar, dayChip(date, today)) { picking = true }
        Spacer(Modifier.height(18.dp))

        SaveButton(ready = ready, label = if (ready) "Save " + parsed.asCedis() else problem ?: "Type how much") {
            onSave(person, kind, parsed ?: return@SaveButton, occurredAtOnSave(picked), note.trim().ifEmpty { null })
            onDismiss()
        }
        TypedNote(
            "A typed debt is a record. Your balances, your cash left and your spending stay " +
                "exactly as they are.",
        )
    }

    if (picking) {
        DayPicker(start = date, onPick = { picked = it.takeIf { day -> day != today } }, onDismiss = { picking = false }) { it <= today }
    }
}

/** Settling offers the whole open amount; he can type less for a part payment. */
private fun amountToSettle(book: DebtBook, kind: DebtKind?, person: String?): String {
    val open = person?.let { name -> book.people.firstOrNull { it.key == Debts.key(name) } } ?: return ""
    val owed = when (kind) {
        DebtKind.REPAID_TO_ME -> open.owedToMe
        DebtKind.REPAID_BY_ME -> open.iOwe
        else -> 0L
    }
    return if (owed > 0L) typed(owed) else ""
}
