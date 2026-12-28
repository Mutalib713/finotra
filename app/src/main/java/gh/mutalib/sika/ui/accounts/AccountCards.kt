package gh.mutalib.sika.ui.accounts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R
import gh.mutalib.sika.ledger.AccountCard
import gh.mutalib.sika.ledger.AccountChoice
import gh.mutalib.sika.ledger.Accounts
import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.StatMoneyStyle
import gh.mutalib.sika.ui.theme.Surface
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary

// Home's row of account cards, and the button that finds more accounts.

/** A dashed outline, as in his mockup: an offer, not a filled call to action. */
@Composable
internal fun DiscoverButton(onClick: () -> Unit) {
    val dash = Accent
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .drawBehind {
                drawRoundRect(
                    color = dash.copy(alpha = 0.7f),
                    style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))),
                    cornerRadius = CornerRadius(16.dp.toPx()),
                )
            }
            .clickable(onClick = onClick)
            .padding(vertical = 15.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_plus), contentDescription = null, tint = Accent, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(8.dp))
        Text("Discover or add an account", style = MaterialTheme.typography.titleMedium, color = Accent)
    }
}

/**
 * Home's "Your accounts" row: one small card per account, the chosen one outlined. Tapping a
 * card opens that account — a second way in, beside the heading.
 */
@Composable
fun AccountCardsRow(
    cards: List<AccountCard>,
    chosen: AccountChoice,
    onPick: (AccountChoice) -> Unit,
) {
    // The chosen card is brought into view, so picking GCB from the sheet never leaves its
    // outlined card off the edge of the row.
    val list = rememberLazyListState()
    val at = cards.indexOfFirst { it.choice == chosen }
    LaunchedEffect(at) { if (at > 0) list.animateScrollToItem(at) }
    LazyRow(
        Modifier.fillMaxWidth(),
        state = list,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        items(cards, key = { it.choice.key }) { card ->
            val on = card.choice == chosen
            Column(
                Modifier
                    .widthIn(min = 118.dp, max = 220.dp)
                    .clip(RoundedCornerShape(17.dp))
                    .background(Surface)
                    .border(if (on) 1.5.dp else 0.dp, if (on) Accent else Surface, RoundedCornerShape(17.dp))
                    .clickable(onClickLabel = "Show ${Accounts.label(card.choice)}") { onPick(card.choice) }
                    .padding(horizontal = 13.dp, vertical = 11.dp),
            ) {
                Text(
                    card.name + (card.ending?.let { " ·$it" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    card.balance?.asCedis() ?: "Not available",
                    style = if (card.balance != null) StatMoneyStyle else MaterialTheme.typography.bodyMedium,
                    color = if (card.balance != null) TextPrimary else TextMuted,
                    maxLines = 1,
                )
            }
        }
    }
}
