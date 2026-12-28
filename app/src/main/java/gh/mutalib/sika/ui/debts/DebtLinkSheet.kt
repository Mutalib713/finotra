package gh.mutalib.sika.ui.debts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R
import gh.mutalib.sika.data.DebtEntity
import gh.mutalib.sika.data.DebtKind
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.CashEntries
import gh.mutalib.sika.ledger.DebtBook
import gh.mutalib.sika.ledger.Debts
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.ui.AmountField
import gh.mutalib.sika.ui.Chip
import gh.mutalib.sika.ui.CloseKeyboardWith
import gh.mutalib.sika.ui.SaveButton
import gh.mutalib.sika.ui.SheetColumn
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.Border
import gh.mutalib.sika.ui.theme.CellMoneyStyle
import gh.mutalib.sika.ui.theme.Danger
import gh.mutalib.sika.ui.theme.LabelStyle
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary

// The sheet that marks part of a payment as lent, borrowed or paid back.

/** One person's part while the link form is open. Strings, so half-typed amounts survive. */
private class PartDraft(person: String = "", amount: String = "") {
    var person by mutableStateOf(person)
    var amount by mutableStateOf(amount)
}

/**
 * Marks one MoMo payment as lent, borrowed or paid back (PLAN D1): "I lent this" from a payment
 * out, "They paid me back" from a payment in.
 *
 * ⚠ **Several people on one payment** — a shared bill: he paid GHS 120.00 for three, two friends
 * owe GHS 40.00 each. Each person gets their own line; what is left is his own spending, and
 * the form shows it as it changes.
 *
 * ⚠ It opens on the whole amount for one person, his default, and he types less for a part.
 *
 * @param lines the lines already on this payment (all one kind), or empty.
 * @param split whether the payment is split into items (PLAN S1): then it can't carry a loan.
 */
@Composable
fun DebtLinkSheet(
    row: TransactionEntity,
    lines: List<DebtEntity>,
    book: DebtBook,
    split: Boolean,
    onSave: (kind: DebtKind, parts: List<Debts.Part>) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val out = row.direction == Direction.OUT
    var kind by remember(row.id) {
        mutableStateOf(lines.firstOrNull()?.kind ?: if (out) DebtKind.LENT else DebtKind.REPAID_TO_ME)
    }
    val parts = remember(row.id) {
        mutableStateListOf<PartDraft>().apply {
            if (lines.isEmpty()) add(PartDraft(amount = typed(row.amount)))
            else lines.forEach { add(PartDraft(it.person, typed(it.amount))) }
        }
    }
    CloseKeyboardWith(row.id)

    val others = book.lines.filter { it.txId != row.txId }
    val drafted = parts.map { Debts.Part(it.person, CashEntries.amountOf(it.amount)) }
    val problem = Debts.linkProblem(row, kind, drafted, others, split)
    val unread = parts.any { it.amount.isNotBlank() && CashEntries.amountOf(it.amount) == null }
    val ready = problem == null && !unread
    val marked = drafted.sumOf { it.amount ?: 0L }
    val people = Debts.people(others)

    SheetColumn(modifier) {
        Text(
            (if (out) "−" else "+") + row.amount.asCedis(),
            style = CellMoneyStyle,
            color = if (out) TextPrimary else Accent,
        )
        Text(gh.mutalib.sika.ledger.RowFacts.who(row), style = MaterialTheme.typography.bodyMedium, color = TextMuted, maxLines = 1)
        Spacer(Modifier.height(14.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (out) {
                Chip("I lent this", selected = kind == DebtKind.LENT) { kind = DebtKind.LENT }
                Chip("I paid back a debt", selected = kind == DebtKind.REPAID_BY_ME) { kind = DebtKind.REPAID_BY_ME }
            } else {
                Chip("They paid me back", selected = kind == DebtKind.REPAID_TO_ME) { kind = DebtKind.REPAID_TO_ME }
                Chip("I borrowed this", selected = kind == DebtKind.BORROWED) { kind = DebtKind.BORROWED }
            }
        }
        Spacer(Modifier.height(16.dp))

        Text(
            when (kind) {
                DebtKind.LENT -> "WHO OWES YOU, AND HOW MUCH?"
                DebtKind.REPAID_TO_ME -> "WHO PAID YOU BACK?"
                DebtKind.BORROWED -> "WHO LENT YOU THIS?"
                DebtKind.REPAID_BY_ME -> "WHOM DID YOU PAY BACK?"
            },
            style = LabelStyle,
            color = TextMuted,
        )
        parts.forEachIndexed { i, part ->
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1.3f)) { NameField(part.person, "Name") { part.person = it } }
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) { AmountField(part.amount) { part.amount = it } }
                if (parts.size > 1) {
                    Icon(
                        painterResource(R.drawable.ic_close),
                        contentDescription = "Remove this person",
                        tint = TextMuted,
                        modifier = Modifier.padding(start = 6.dp).size(30.dp).clip(RoundedCornerShape(15.dp))
                            .clickable { parts.removeAt(i) }.padding(7.dp),
                    )
                }
            }
        }
        // Names to tap: people already in the book (who owe him, for a repayment), then MTN's
        // name for this payment. A tap fills the first empty name; for a repayment, the amount
        // becomes what they owe if that is less.
        val empty = parts.firstOrNull { it.person.isBlank() }
        if (empty != null) {
            val taken = parts.map { Debts.key(it.person) }.toSet()
            Suggestions(Debts.suggestions(people, kind, row.counterparty).filter { Debts.key(it) !in taken }) { name ->
                empty.person = name
                val p = people.firstOrNull { it.key == Debts.key(name) }
                val owed = when (kind) {
                    DebtKind.REPAID_TO_ME -> p?.owedToMe
                    DebtKind.REPAID_BY_ME -> p?.iOwe
                    else -> null
                }
                val now = CashEntries.amountOf(empty.amount)
                if (owed != null && owed > 0L && (now == null || now > owed)) empty.amount = typed(owed)
            }
        }
        Text(
            "+ Add another person",
            style = MaterialTheme.typography.bodyMedium,
            color = Accent,
            modifier = Modifier.clickable {
                val left = row.amount - marked
                parts.add(PartDraft(amount = if (left > 0L) typed(left) else ""))
            }.padding(vertical = 10.dp),
        )

        // What is left is his: his own spending (out) or money in (in), said as it changes.
        val left = row.amount - marked
        if (left >= 0L) {
            Text(
                if (out) "Your own part: ${left.asCedis()}" + (if (row.fee + (row.tax ?: 0L) > 0L) " + the fee" else "") + ", counted as spending"
                else "Stays money in: ${left.asCedis()}",
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
            )
        }
        Spacer(Modifier.height(14.dp))

        SaveButton(
            ready = ready,
            label = when {
                unread -> "That isn't an amount Finotra can read"
                ready -> "Save"
                else -> problem ?: "Save"
            },
        ) {
            onSave(kind, drafted)
            onDismiss()
        }
        if (lines.isNotEmpty()) {
            // Un-marking: refused (with the reason) when someone already paid back part of it.
            val clearProblem = Debts.linkProblem(row, kind, emptyList(), others, split)
            Text(
                if (clearProblem == null) "Not a loan after all" else clearProblem,
                style = MaterialTheme.typography.bodyMedium,
                color = if (clearProblem == null) Danger else TextMuted,
                modifier = Modifier.padding(top = 10.dp).let {
                    if (clearProblem == null) it.clickable { onSave(lines.first().kind, emptyList()); onDismiss() } else it
                }.padding(vertical = 6.dp),
            )
        }

        Spacer(Modifier.height(14.dp))
        HorizontalDivider(color = Border)
        Spacer(Modifier.height(12.dp))
        Text(
            if (out) "Only the part you mark leaves your spending, limits and insights. The fee stays " +
                "yours. Your balance doesn't change: the money really left."
            else "Only the part you mark leaves your money in. Your balance doesn't change.",
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
        )
    }
}
