package gh.mutalib.sika.ui.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.ledger.RowFacts
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import java.time.Instant

// What Home says when there is nothing to show yet.

/**
 * Nothing this month, but there is history.
 *
 * ⚠ **The opposite job to [NothingEverRead], and the two used to share one composable.** Here
 * the app is working and the month is simply quiet, so the useful thing is proof: name the
 * last transaction. "Transactions appear here as texts arrive" is true and says nothing.
 */
@Composable
internal fun EmptyMonth(state: HomeState) {
    Column(
        Modifier.fillMaxWidth().padding(top = 70.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "Nothing yet in " + MONTH_NAME.format(state.month),
            style = MaterialTheme.typography.headlineSmall,
            color = TextPrimary,
        )
        Spacer(Modifier.height(8.dp))
        val last = state.lastEver
        Text(
            if (last == null) {
                "Anything new lands here the moment the text arrives."
            } else {
                "Your last transaction was " + last.amount.asCedis() +
                    (if (last.direction == Direction.IN) " from " else " to ") + RowFacts.who(last) + " on " +
                    DAY_MONTH.format(Instant.ofEpochMilli(last.occurredAt).atZone(ACCRA)) +
                    ". Anything new lands here the moment the text arrives."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = TextMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 22.dp),
        )
    }
}

/**
 * No MoMo messages at all, ever.
 *
 * ⚠ **Says what Sika CANNOT do, which is the whole reason this is a separate screen.** It can
 * only read what is still in the phone's SMS inbox — there is no account, no server, no second
 * source. If the texts were deleted before Sika was installed, no button in this app brings
 * them back, and telling someone to wait would be a lie.
 *
 * The `*170#` route is offered because it is the one thing that genuinely helps, and it is
 * stated with its limit attached: MTN emails a PDF, and Sika cannot read a PDF. Mutalib asked
 * for this on 2026-09-01.
 */
@Composable
internal fun NothingEverRead() {
    Column(
        Modifier.fillMaxWidth().padding(top = 60.dp, start = 14.dp, end = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "No money messages on this phone",
            style = MaterialTheme.typography.headlineSmall,
            color = TextPrimary,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "Finotra looked through the inbox and found nothing from the senders it reads, like " +
                "MTN MoMo, Telecel Cash, GCB and CalBank. Older texts may have been deleted: " +
                "Finotra can only read what is still in the inbox.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextMuted,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(18.dp))
        Text(
            "MTN can email you a statement going back three years: dial *170#, then My " +
                "Wallet, then Statements. That one is for your own eyes — Finotra cannot read a " +
                "PDF and will not import it.",
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            "Pull down to read the inbox again.",
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
        )
    }
}
