package gh.mutalib.sika.ui.goals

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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R
import gh.mutalib.sika.ledger.GoalProgress
import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.ui.Bar
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.Border
import gh.mutalib.sika.ui.theme.LabelStyle
import gh.mutalib.sika.ui.theme.Surface
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import gh.mutalib.sika.ui.TypedMark

// Home's card of savings goals.

/**
 * Home's card for savings goals (PLAN G1), under the cash card: the goals in progress with their
 * bars, or an invitation to start one. Tap to open the goals screen.
 */
@Composable
fun GoalsCard(active: List<GoalProgress>, onOpen: () -> Unit, modifier: Modifier = Modifier) {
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
            Icon(painterResource(R.drawable.ic_goal), contentDescription = null, tint = Accent, modifier = Modifier.size(15.dp))
        }
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text("SAVINGS GOALS", style = LabelStyle, color = TextMuted)
            Spacer(Modifier.height(2.dp))
            if (active.isEmpty()) {
                Text("Saving up for something?", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Text("Type a goal and what you set aside", style = MaterialTheme.typography.bodySmall, color = TextMuted)
            } else {
                active.take(HOME_GOALS).forEach { p ->
                    Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            p.goal.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                        )
                        Text(
                            "${p.saved.asCedis()} of ${p.goal.target.asCedis()}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Bar(p.fraction, Accent, Border)
                }
                if (active.size > HOME_GOALS) {
                    Text("and ${active.size - HOME_GOALS} more", style = MaterialTheme.typography.bodySmall, color = TextMuted, modifier = Modifier.padding(top = 4.dp))
                }
                Row(Modifier.padding(top = 4.dp)) { TypedMark() }
            }
        }
        Spacer(Modifier.width(8.dp))
        Icon(
            painterResource(R.drawable.ic_chevron_right),
            contentDescription = "Open savings goals",
            tint = TextMuted,
            modifier = Modifier.size(18.dp),
        )
    }
}

/** Three fit under the cash card without Home turning into the goals screen. */
private const val HOME_GOALS = 3
