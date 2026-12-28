package gh.mutalib.sika.ui.home

import gh.mutalib.sika.ledger.isOwnMove
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.data.CategoryEntity
import gh.mutalib.sika.data.ItemEntity
import gh.mutalib.sika.ledger.Split
import gh.mutalib.sika.data.Reconciled
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.RowFacts
import gh.mutalib.sika.ledger.SenderAccounts
import gh.mutalib.sika.notify.PromptRules
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.ui.BoxLabel
import gh.mutalib.sika.ui.CloseKeyboardWith
import gh.mutalib.sika.ui.NoteField
import gh.mutalib.sika.ui.SaveButton
import gh.mutalib.sika.ui.SheetColumn

/**
 * Screen 2 of docs/screens.md — tap a row, give it a category.
 *
 * This is the screen that turns 44 rows reading "Add category" into a report worth opening,
 * so the whole design is built around **one tap being enough**: the chips are the first
 * thing under the amount.
 */
@Composable
fun TransactionSheet(
    row: TransactionEntity,
    /** The list to pick from: spending categories, or the money-in list for a payment in. */
    categories: List<CategoryEntity>,
    /** Where missing money found on this row can be filed: always SPENDING categories. */
    gapCategories: List<String>,
    onPick: (category: String, alsoRemember: Boolean) -> Unit,
    onNote: (String?) -> Unit,
    onAddCategory: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    /** Words he has used to explain a gap before, for the bulb. Empty is fine. */
    pastGapNotes: List<String> = emptyList(),
    /** Where a gap's answer goes: the category to count it under, and the "Other" note. */
    onGapAnswer: (category: String?, note: String?) -> Unit = { _, _ -> },
    /** PLAN I1: whether money in is labelled. Off, it shows the fixed "Money in" chip. */
    labelMoneyIn: Boolean = false,
    /** How many transactions share this row's name and direction. Past 5, "Always" starts ticked. */
    timesWithThisName: Int = 0,
    /** PLAN S1: this payment's extra items, if it is already split. Empty for an ordinary one. */
    items: List<ItemEntity> = emptyList(),
    /** PLAN S1: whether "Split into items" is offered — money out, never on demo rows. */
    canSplit: Boolean = false,
    /** PLAN S1: saves a split, instead of [onPick] + [onNote]. Never teaches a rule. */
    onSplit: (category: String, name: String?, extras: List<ItemEntity>) -> Unit = { _, _, _ -> },
    /** PLAN D1: "Lent to Ama + Kofi" when this payment carries a loan, else null. */
    debtText: String? = null,
    /** PLAN D1: whether "I lent this" / "They paid me back" is offered — never on demo rows. */
    canMarkDebt: Boolean = false,
    onDebt: () -> Unit = {},
    /** PLAN W2-4: "Count it" (true) / "Don't count it" (false) on a bank debit that moved nothing. */
    onCountAnyway: (Boolean) -> Unit = {},
    /** PLAN W2-5: "Not a move" on a "Moved between my wallets" row. */
    onUndoMove: () -> Unit = {},
    /** "Check this reading" on a guessed row. */
    onCheckReading: () -> Unit = {},
    /** PLAN A2: the accounts this sender has, when it has several, and the one he says this payment is on. */
    several: SenderAccounts? = null,
    onAccount: (Int) -> Unit = {},
) {
    CloseKeyboardWith(row.id)
    val incoming = row.direction == Direction.IN
    val notCounted = row.reconciled == Reconciled.UNMOVED && !row.countAnyway

    SheetColumn(modifier) {
        PaymentHead(row)
        if (row.reconciled == Reconciled.UNMOVED) {
            UnmovedNote(row) {
                onCountAnyway(!row.countAnyway)
                onDismiss()
            }
        }
        when {
            notCounted -> Unit
            row.isOwnMove -> OwnMoveNote(row) {
                onUndoMove()
                onDismiss()
            }
            else -> {
                // Above the categories, and offered on money in too: a payment in is exactly where
                // "they paid me back" is asked.
                if (debtText != null || canMarkDebt) DebtChip(debtText, incoming, onDebt)
                Spacer(Modifier.height(22.dp))
                if (incoming && !labelMoneyIn) {
                    MoneyInNote()
                } else {
                    // A tapped notification can swap the payment under an open sheet: start afresh.
                    key(row.id) {
                        LabelForm(row, categories, timesWithThisName, items, canSplit, onPick, onNote, onAddCategory, onSplit, onDismiss)
                    }
                }
            }
        }
        Details(row, several, onAccount, onCheckReading)
        // On every kind of row that is counted: the money went missing BEFORE this payment, so which
        // way the payment itself went says nothing about it.
        if (row.reconciled == Reconciled.GAP) GapSection(row, gapCategories, pastGapNotes, onGapAnswer)
        Spacer(Modifier.height(12.dp))
        OriginalMessage(row)
    }
}

/** Category, "always", what it was, the split, and Save: everything he can change on a payment. */
@Composable
private fun LabelForm(
    row: TransactionEntity,
    categories: List<CategoryEntity>,
    timesWithThisName: Int,
    items: List<ItemEntity>,
    canSplit: Boolean,
    onPick: (category: String, alsoRemember: Boolean) -> Unit,
    onNote: (String?) -> Unit,
    onAddCategory: (String) -> Unit,
    onSplit: (category: String, name: String?, extras: List<ItemEntity>) -> Unit,
    onDismiss: () -> Unit,
) {
    val incoming = row.direction == Direction.IN
    val draft = remember(items) { PaymentDraft(row, items) }
    // ⚠ The same rule as the notification, by calling the same function (review S6). Starts unticked,
    // because a rule relabels every payment to that name and only his own tap should make one; past
    // five payments with one name it starts ticked (Mutalib, 2026-12-07).
    val offersAlways = PromptRules.offersAlways(row.shape, row.counterparty)
    var ticked by remember(timesWithThisName) {
        mutableStateOf(PromptRules.alwaysStartsTicked(row.shape, row.counterparty, timesWithThisName))
    }
    val always = ticked && offersAlways

    // Said above the chips, so "Allowance" is never read as something he spent on.
    if (incoming) BoxLabel("WHERE DID IT COME FROM?", gap = 9.dp)
    CategoryChips(categories, draft.category, onPick = { draft.category = it }, onAdd = onAddCategory)
    Spacer(Modifier.height(6.dp))
    // Not while splitting: a rule says "this name is always ONE category".
    if (offersAlways && !draft.splitting) AlwaysBox(RowFacts.name(row.counterparty), ticked) { ticked = it }
    Spacer(Modifier.height(6.dp))

    if (draft.noteShown && (!incoming || draft.category == "Other")) {
        BoxLabel("WHAT WAS IT FOR?")
        NoteField(draft.note, "Tap to write - optional", counted = true) { draft.note = it }
    } else if (draft.category != null && !incoming) {
        TextLink("+ Add what you bought") { draft.openNote() }
    }

    if (canSplit && !incoming) {
        Spacer(Modifier.height(4.dp))
        if (draft.splitting) {
            SplitSection(
                total = row.amount,
                firstLabel = draft.category,
                firstName = draft.note.trim(),
                firstAmount = draft.firstAmount(row),
                extras = draft.extras,
                categories = categories,
                onRemove = { draft.extras.remove(it) },
                onAdd = { draft.extras.add(ItemDraft()) },
            )
        } else {
            TextLink("Split into items") { draft.extras.add(ItemDraft()) }
        }
    }
    Spacer(Modifier.height(10.dp))

    val canSave = draft.canSave(row, items, always)
    SaveButton(canSave, draft.saveWords(row, items, canSave)) {
        val category = draft.category
        if (category != null && draft.splitChanged(row, items)) {
            // One write for the whole split, checked against the payment there too.
            onSplit(category, draft.keptNote, draft.itemsFor(row.id))
            // Un-split back to one category: "always" is offered again, and honoured.
            if (always && !draft.splitting) onPick(category, true)
        } else {
            onNote(draft.keptNote)
            if (category != null) onPick(category, always)
        }
        onDismiss()
    }
}
