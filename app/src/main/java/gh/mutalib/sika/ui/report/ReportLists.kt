package gh.mutalib.sika.ui.report

import gh.mutalib.sika.ledger.noMessage
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R
import gh.mutalib.sika.ledger.Period
import gh.mutalib.sika.ledger.PayeeTotal
import gh.mutalib.sika.ledger.Budget
import gh.mutalib.sika.ledger.BudgetProgress
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ui.home.TransactionRow
import gh.mutalib.sika.ui.theme.SurfaceRaised
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import gh.mutalib.sika.ledger.CategorySlice
import gh.mutalib.sika.ledger.UNCATEGORISED
import gh.mutalib.sika.ledger.UNLABELLED_IN
import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.ui.sheetBars
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.BalanceStyle
import gh.mutalib.sika.ui.theme.Border
import gh.mutalib.sika.ui.theme.StatMoneyStyle
import gh.mutalib.sika.ui.theme.Surface
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import gh.mutalib.sika.ui.theme.Warn
import gh.mutalib.sika.ui.theme.categoryColor
import gh.mutalib.sika.ui.theme.categoryIcon
import gh.mutalib.sika.ui.theme.incomingIcon

// The report's two lists: where the money went, and who was paid the most.

@Composable
internal fun PayeeRow(payee: PayeeTotal, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 9.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(Surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(payee.name, style = MaterialTheme.typography.titleMedium, color = TextPrimary, maxLines = 1)
            Text(
                "${payee.payments} ${if (payee.payments == 1) "payment" else "payments"}",
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
            )
        }
        Text(payee.moneyOut.asCedis(), style = StatMoneyStyle, color = TextPrimary)
        Spacer(Modifier.width(6.dp))
        Icon(
            painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = TextMuted,
            modifier = Modifier.size(16.dp),
        )
    }
}

/**
 * One payee over the period: their total, and every payment (R3). Each row opens its own
 * transaction sheet, so a figure here can be checked against the message behind it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PayeeSheet(
    payee: PayeeTotal,
    period: Period,
    rows: List<TransactionEntity>,
    onRow: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        properties = sheetBars(),
        onDismissRequest = onDismiss,
        containerColor = SurfaceRaised,
    ) {
        LazyColumn(
            Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp),
        ) {
            item {
                Text(payee.name, style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
                Text(period.label, style = MaterialTheme.typography.bodySmall, color = TextMuted)
                Spacer(Modifier.height(12.dp))
                Text(payee.moneyOut.asCedis(), style = BalanceStyle, color = TextPrimary)
                Text(
                    "out over ${payee.payments} ${if (payee.payments == 1) "payment" else "payments"}," +
                        " fees and tax included",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMuted,
                )
                if (payee.moneyIn > 0) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "${payee.moneyIn.asCedis()} came back in from them",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Accent,
                    )
                }
                Spacer(Modifier.height(8.dp))
            }
            items(rows, key = { it.id }) { row ->
                TransactionRow(row, onClick = { onRow(row.id) }, showDate = true)
            }
        }
    }
}

internal const val TOP_PAYEES = 5

/** One category: icon, name, share, amount, change, and a rail underneath. */
@Composable
internal fun SliceRow(
    slice: CategorySlice,
    incoming: Boolean = false,
    /** PLAN B1: this category's monthly limit, when it has one and this is the current month. */
    limit: Long? = null,
) {
    // PLAN I1: a money-in slice keeps money in's accent and mark; unlabelled money in is muted,
    // the way an uncategorised payment is.
    val colour = when {
        !incoming -> categoryColor(slice.label.takeIf { it != UNCATEGORISED })
        slice.label == UNLABELLED_IN -> TextMuted
        else -> Accent
    }
    Column(Modifier.fillMaxWidth().padding(top = 13.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(33.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(colour.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(if (incoming) incomingIcon() else categoryIcon(slice.label)),
                    contentDescription = null,
                    tint = colour,
                    modifier = Modifier.size(16.dp),
                )
            }
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text(slice.label, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                // ⚠ Same marking as Home, for the same reason — see HomeScreen's note. The
                // report is the screen someone quotes at themselves, so it is the last place
                // a remembered figure should be able to pass as a measured one.
                // ⚠ **"with no message from MTN", not "from your balance". Mutalib,
                // 2026-09-03: *"dont say 15 from balance say something like mtn ddint send
                // the 15"*.** "From your balance" describes where Sika got the number, which
                // is Sika's problem, not his — and it reads as though the money left the
                // balance, which every other figure on this screen also did. The fact worth
                // marking is the one that makes this figure weaker than its neighbours: no
                // message stands behind it. Same words as the gap card, deliberately.
                Text(
                    "${Math.round(slice.share * 100)}% of " + (if (incoming) "money in" else "total") +
                        (if (slice.hasRemembered) {
                            " · ${slice.fromBalance.asCedis()} with ${noMessage(slice.rememberedFrom)}"
                        } else {
                            ""
                        }) +
                        // PLAN C1: typed cash is marked inside the category it counts in.
                        (if (slice.hasCash) " · ${slice.fromCash.asCedis()} typed cash" else ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (slice.hasRemembered) Warn else TextMuted,
                )
                // PLAN B1. The same figure the alert is measured on — this slice — so the
                // notification and this line can never disagree.
                if (limit != null && !incoming) {
                    val progress = BudgetProgress(slice.label, limit, slice.amount, slice.fromBalance)
                    Text(
                        Budget.line(progress),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (progress.level != null) Warn else TextMuted,
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(slice.amount.asCedis(), style = StatMoneyStyle, color = TextPrimary)
                // Most rows carry no pill, and that is the design: a percentage only appears
                // where last period's base was big enough to make it mean something.
                slice.changePercent?.let { pct ->
                    Spacer(Modifier.height(3.dp))
                    Text(
                        (if (pct >= 0) "+" else "") + "$pct% vs last",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(Border.copy(alpha = 0.6f))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(7.dp))
        Box(
            Modifier
                .padding(start = 44.dp)
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Border),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(slice.share.coerceIn(0f, 1f))
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(colour),
            )
        }
    }
}
