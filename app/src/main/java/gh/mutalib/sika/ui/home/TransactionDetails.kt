package gh.mutalib.sika.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.data.Reconciled
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.SenderAccounts
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.Border
import gh.mutalib.sika.ui.theme.LabelStyle
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import gh.mutalib.sika.ui.theme.Warn
import java.time.Instant
import java.time.format.DateTimeFormatter

// The facts at the bottom of the payment sheet, and the original message.

/**
 * The original message, one tap away.
 *
 * Kept reachable on purpose. A money app that hides where its numbers came from is asking to be
 * trusted for nothing; this is the receipt behind the receipt. PLAN W2-6: on every kind of row,
 * the greyed bank debit and the own move included.
 */
@Composable
internal fun OriginalMessage(row: TransactionEntity) {
    var showRaw by remember(row.id) { mutableStateOf(false) }
    Spacer(Modifier.height(12.dp))
    Text(
        if (showRaw) "Hide original message" else "Show original message",
        style = MaterialTheme.typography.bodyMedium,
        color = Accent,
        modifier = Modifier.clickable { showRaw = !showRaw }.padding(vertical = 6.dp),
    )
    if (showRaw) {
        Spacer(Modifier.height(4.dp))
        Text(
            row.rawBody,
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
        )
    }
}

/**
 * The receipt: what the sender's own text said. PLAN W2-4: with more than one wallet, it also
 * says which one, and a bank's id is not called MTN's.
 */
@Composable
internal fun Details(
    row: TransactionEntity,
    /** PLAN A2: the sender's accounts, when it has several. */
    several: SenderAccounts? = null,
    onAccount: (Int) -> Unit = {},
    onCheckReading: () -> Unit = {},
) {
    Spacer(Modifier.height(14.dp))
    HorizontalDivider(color = Border)
    Spacer(Modifier.height(14.dp))
    // Where Sika worked a text out by itself, a missing piece may be there and unrecognised, so it
    // can't say "not in the text" (seen on the emulator: a balance written "Avail 43.65").
    val missing = if (row.wallet == gh.mutalib.sika.parser.Wallet.OTHER) "Not found" else "Not in the text"
    // PLAN W2-6: the account as the switcher names it — "GCB Bank ending 1234".
    if (several != null) WhichAccount(row, several, onAccount)
    else Detail("Account", gh.mutalib.sika.ledger.Accounts.label(gh.mutalib.sika.ledger.AccountChoice.of(row)))
    Detail(
        if (row.direction == Direction.IN) "From" else "To",
        row.counterparty.ifBlank { missing },
    )
    Detail("Date and time", WHEN.format(Instant.ofEpochMilli(row.occurredAt).atZone(ACCRA)))
    Detail("Fee", row.fee.asCedis())
    row.tax?.let { Detail("Tax", it.asCedis()) }
    Detail("Balance after", row.balanceAfter?.asCedis() ?: missing)
    Detail("Reference", row.reference ?: "—")
    // PLAN W2-6: the sender's own id, partly hidden; one tap shows it whole (to quote it to the
    // network). GCB and CalBank write none, and Sika's fingerprint is not an id to show.
    var wholeId by remember(row.id) { mutableStateOf(false) }
    val id = gh.mutalib.sika.ledger.RowFacts.id(row)
    Detail(
        if (row.wallet == gh.mutalib.sika.parser.Wallet.MTN) "MoMo transaction ID" else "Transaction ID",
        when {
            id == null -> missing
            wholeId -> id
            else -> gh.mutalib.sika.ledger.RowFacts.maskedId(row) ?: id
        },
        onClick = if (id != null && id.length > 4) ({ wholeId = !wholeId }) else null,
    )
    // PLAN W2-6: how far the figures were checked. A balance proves the amount and the
    // direction only, never the name (PLAN W2, point 4).
    val guessed = row.readCheck == gh.mutalib.sika.data.ReadCheck.GUESSED
    Detail(
        "Checked",
        gh.mutalib.sika.ledger.RowFacts.checked(row),
        colour = if (guessed || row.reconciled == Reconciled.GAP) Warn else TextPrimary,
    )
    if (guessed) {
        TextLink("Fix this reading", onCheckReading)
    }
}

@Composable
internal fun Detail(
    label: String,
    value: String,
    colour: androidx.compose.ui.graphics.Color = TextPrimary,
    onClick: (() -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label.uppercase(), style = LabelStyle, color = TextMuted)
        Spacer(Modifier.width(16.dp))
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            color = colour,
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}

internal val WHEN = DateTimeFormatter.ofPattern("EEE d MMM, h:mma")
