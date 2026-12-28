package gh.mutalib.sika.ui.debts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import gh.mutalib.sika.R
import gh.mutalib.sika.ledger.DebtBook
import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.LabelStyle
import gh.mutalib.sika.ui.theme.Surface
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary

// Home's card of who owes whom.

/**
 * Home's people card (PLAN D1), under the goals card: what is owed each way, or an invitation.
 * Tap to open the people screen.
 */
@Composable
fun PeopleCard(book: DebtBook, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val people = book.people
    val open = people.filter { !it.settled }
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(17.dp))
            .background(Surface)
            .clickable(onClick = onOpen)
            .padding(horizontal = 13.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(31.dp).clip(RoundedCornerShape(10.dp)).background(Accent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_people), contentDescription = null, tint = Accent, modifier = Modifier.size(15.dp))
        }
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text("PEOPLE", style = LabelStyle, color = TextMuted)
            Spacer(Modifier.height(2.dp))
            if (open.isEmpty()) {
                Text(
                    if (people.isEmpty()) "Lent someone money?" else "Everyone is settled",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                )
                Text("Keep track of who owes you", style = MaterialTheme.typography.bodySmall, color = TextMuted)
            } else {
                // A line each. Side by side, the second amount ran off the card and was cut off.
                listOfNotNull(
                    book.owedToMe.takeIf { it > 0L }?.let { "Owed to you ${it.asCedis()}" },
                    book.iOwe.takeIf { it > 0L }?.let { "You owe ${it.asCedis()}" },
                ).forEach { Text(it, style = MaterialTheme.typography.titleMedium, color = TextPrimary) }
                Text(
                    open.take(HOME_NAMES).joinToString(", ") { it.name } +
                        if (open.size > HOME_NAMES) " and ${open.size - HOME_NAMES} more" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = "Open people", tint = TextMuted, modifier = Modifier.size(18.dp))
    }
}

private const val HOME_NAMES = 3

internal fun count(n: Int, one: String, many: String) = if (n == 1) "1 $one" else "$n $many"
