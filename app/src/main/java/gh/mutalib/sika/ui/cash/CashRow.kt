package gh.mutalib.sika.ui.cash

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.data.CashEntryEntity
import gh.mutalib.sika.data.LocalLabelMoneyIn
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.ui.home.ACCRA
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.RowMoneyStyle
import gh.mutalib.sika.ui.theme.Surface
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import gh.mutalib.sika.ui.theme.categoryColor
import gh.mutalib.sika.ui.theme.categoryIcon
import gh.mutalib.sika.ui.theme.incomingIcon
import java.time.Instant
import java.time.format.DateTimeFormatter
import gh.mutalib.sika.ui.TypedMark

/**
 * One typed cash entry in a list (PLAN C1). The same shape as a MoMo row, so the lists read as
 * one ledger — **and always marked**: a pencil and the word "Typed", because no message from MTN
 * stands behind this amount and the screen must not let it pass for one that does.
 *
 * Used on Home's Recent, View all, the report's every-transaction list and the cash screen, so
 * the marking cannot be forgotten in one of them.
 */
@Composable
fun CashRow(
    entry: CashEntryEntity,
    showDate: Boolean = false,
    onClick: () -> Unit,
) {
    val incoming = entry.direction == Direction.IN
    val inLabel = if (incoming && LocalLabelMoneyIn.current) entry.label else null
    val colour = if (incoming) Accent else categoryColor(entry.label)
    val title = entry.note?.trim()?.takeIf { it.isNotEmpty() }
        ?: (if (incoming) inLabel ?: "Cash received" else entry.label ?: "Cash spent")
    // What sits under the title: the category when the title is the note, never both twice.
    val kind = when {
        entry.note.isNullOrBlank() -> null
        incoming -> inLabel
        else -> entry.label
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 9.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(Surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(31.dp).clip(RoundedCornerShape(10.dp)).background(colour.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(if (incoming) incomingIcon() else categoryIcon(entry.label)),
                contentDescription = null,
                tint = colour,
                modifier = Modifier.size(15.dp),
            )
        }
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = TextPrimary, maxLines = 1)
            Row(verticalAlignment = Alignment.CenterVertically) {
                TypedMark()
                Text(
                    listOfNotNull(
                        " · Cash",
                        kind?.let { " · $it" },
                        " · " + (if (showDate) DATE_TIME else TIME)
                            .format(Instant.ofEpochMilli(entry.occurredAt).atZone(ACCRA)),
                    ).joinToString(""),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                    maxLines = 1,
                )
            }
        }
        Text(
            (if (incoming) "+" else "−") + entry.amount.asCedis(),
            style = RowMoneyStyle,
            color = if (incoming) Accent else TextPrimary,
        )
    }
}

private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mma")
private val DATE_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM, h:mma")
