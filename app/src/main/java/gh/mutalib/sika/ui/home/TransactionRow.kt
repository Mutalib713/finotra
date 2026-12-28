package gh.mutalib.sika.ui.home

import androidx.compose.ui.draw.alpha
import gh.mutalib.sika.ledger.MOVED_LABEL
import gh.mutalib.sika.ledger.AccountChoice
import gh.mutalib.sika.ledger.Accounts
import gh.mutalib.sika.ledger.isOwnMove
import gh.mutalib.sika.ledger.notCounted
import gh.mutalib.sika.ledger.unmovedNote
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.data.LocalItems
import gh.mutalib.sika.data.LocalLabelMoneyIn
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.RowFacts
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.RowMoneyStyle
import gh.mutalib.sika.ui.theme.Surface
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import gh.mutalib.sika.ui.theme.Warn
import gh.mutalib.sika.ui.theme.categoryColor
import gh.mutalib.sika.ui.theme.categoryIcon
import gh.mutalib.sika.ui.theme.incomingIcon
import java.time.Instant
import java.time.format.DateTimeFormatter

// One payment as every list in the app shows it.

@Composable
internal fun TransactionRow(
    row: TransactionEntity,
    /** The report lists weeks and years of rows, where a time with no date says nothing. */
    showDate: Boolean = false,
    /** PLAN W2-6: name the wallet on the row ("MTN MoMo · Food · 12:40PM") — on All accounts. */
    showWallet: Boolean = false,
    onClick: () -> Unit,
) {
    val incoming = row.direction == Direction.IN
    // PLAN I1: a label on money in shows only while the switch is on. Off, it is kept in the
    // ledger but the row reads "Money in", exactly as before the switch existed.
    val inLabel = if (incoming && LocalLabelMoneyIn.current) row.label else null
    // ⚠ Incoming borrows the accent rather than the "no category" grey, because grey here
    // means "unfinished" and money arriving is not unfinished. Labelled or not, money in keeps
    // the accent and its own mark: no new colour enters the app for the money-in list.
    val colour = if (incoming) Accent else categoryColor(row.label)
    // PLAN W2-4, his decision: a bank debit whose balance didn't move is listed, greyed, and
    // says why. PLAN W2-5: a move between his own wallets says that instead of a category.
    val notCounted = row.notCounted
    val moved = row.isOwnMove
    val title = RowFacts.who(row)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 9.dp)
            .alpha(if (notCounted) 0.5f else 1f)
            .clip(RoundedCornerShape(15.dp))
            .background(Surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(31.dp).clip(RoundedCornerShape(10.dp))
                .background(colour.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(
                    if (incoming) incomingIcon() else categoryIcon(row.label),
                ),
                contentDescription = null,
                tint = colour,
                modifier = Modifier.size(15.dp),
            )
        }
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                maxLines = 1,
            )
            // ⚠ **A note replaces the category name, it does not follow it.** Mutalib asked
            // how he was meant to see what he had written, and "Other - laptop repair" was
            // the obvious answer. It is the wrong one: "Other" means "not one of the named
            // ones", so it says nothing, and spending half the line on it pushes out the half
            // that says everything. The icon and the colour still mark the row as Other, so
            // nothing is lost by letting the words be the useful ones.
            // ⚠ **Incoming money is never asked to add a category**, or the list contradicts
            // the sheet: tapping a payment received now says "not spending, so it needs no
            // category", and a row still reading "Add category" underneath it would be the app
            // arguing with itself. Caught on the device 2026-09-02, one screen after the sheet
            // was fixed — the same rule, missed in the second place it applies.
            // PLAN S1: a split payment reads "Rice, Trotro" when he named the items, and
            // "Food + Transport" when he did not — the words that say most, as with a note.
            val extras = LocalItems.current[row.id].orEmpty()
            // PLAN D1: "Lent to Ama + Kofi" goes first: it is the thing about this payment that
            // changes what it counts as.
            val debtText = gh.mutalib.sika.ledger.Debts.rowText(gh.mutalib.sika.data.LocalDebts.current.linesFor(row.txId))
            val splitText = if (extras.isEmpty()) null else
                gh.mutalib.sika.ledger.Split.itemNames(row, extras)
                    ?: gh.mutalib.sika.ledger.Split.summaryLabel(row, extras)
            val time = (if (showDate) DATE_TIME else TIME)
                .format(Instant.ofEpochMilli(row.occurredAt).atZone(ACCRA))
            // PLAN W2-6: which wallet, first, when the list mixes them. Not twice, when the title is it.
            val account = RowFacts.account(row)
            val wallet = if (showWallet && account != title) "$account · " else ""
            // PLAN W2-8 / W2-6: an automatic reading the balance has not confirmed says so.
            val flag = RowFacts.flag(row)
            Text(
                wallet + when {
                    flag != null -> "$flag · $time"
                    notCounted -> unmovedNote(row) + " · " + time
                    moved -> MOVED_LABEL + " · " + time
                    else -> (debtText?.let { "$it · " } ?: "") +
                        (splitText ?: row.note?.takeIf { it.isNotBlank() }
                            ?: (if (incoming) inLabel ?: "Money in" else row.label)
                            ?: "Add category") + " · " + time
                },
                style = MaterialTheme.typography.bodySmall,
                color = when {
                    flag != null -> Warn
                    notCounted || moved || (row.label == null && !incoming) -> TextMuted
                    else -> colour
                },
            )
        }
        // A gap the subtitle cannot run into: a long note ("GCB said debited, but your balance
        // didn't change") otherwise butts straight against the amount (seen on the emulator, W2-6).
        Spacer(Modifier.width(10.dp))
        Text(
            (if (incoming) "+" else "−") + row.amount.asCedis(),
            style = RowMoneyStyle,
            color = if (incoming) Accent else TextPrimary,
        )
    }
}

private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mma")
private val DATE_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM, h:mma")
internal val MONTH_FULL: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM")
