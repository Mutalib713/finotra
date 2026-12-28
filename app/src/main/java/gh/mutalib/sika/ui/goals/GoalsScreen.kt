package gh.mutalib.sika.ui.goals

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R
import gh.mutalib.sika.data.GoalEntity
import gh.mutalib.sika.ledger.GoalProgress
import gh.mutalib.sika.ledger.Goals
import gh.mutalib.sika.ledger.today
import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.ui.Aura
import gh.mutalib.sika.ui.BackRow
import gh.mutalib.sika.ui.Badge
import gh.mutalib.sika.ui.Bar
import gh.mutalib.sika.ui.WideButton
import gh.mutalib.sika.ui.home.ACCRA
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.Border
import gh.mutalib.sika.ui.theme.StatMoneyStyle
import gh.mutalib.sika.ui.theme.Surface
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary

/**
 * Savings goals (PLAN G1, his words: "naa savings goals u have to type them").
 *
 * Two levels, like the cash screen and its sheet: the list of goals, and one goal opened with its
 * history. Which one shows is [openGoalId]. Every amount here is typed by him and marked so.
 */
@Composable
fun GoalsScreen(
    state: GoalsState,
    openGoalId: Long?,
    animated: Boolean,
    onBack: () -> Unit,
    onOpen: (Long) -> Unit,
    onNew: () -> Unit,
    onEdit: (GoalEntity) -> Unit,
    onMove: (goalId: Long, takeOut: Boolean) -> Unit,
    onDeleteMove: (Long) -> Unit,
    onReached: (Long, Boolean) -> Unit,
    onArchived: (Long, Boolean) -> Unit,
    onDelete: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val open = openGoalId?.let { id -> state.goals.firstOrNull { it.goal.id == id } }
    Box(modifier.fillMaxSize()) {
        Aura(animated = animated)
        if (open != null) {
            GoalDetail(open, onBack, onEdit, onMove, onDeleteMove, onReached, onArchived, onDelete)
        } else {
            GoalList(state, onBack, onOpen, onNew)
        }
    }
}

@Composable
private fun GoalList(state: GoalsState, onBack: () -> Unit, onOpen: (Long) -> Unit, onNew: () -> Unit) {
    var showArchived by remember { mutableStateOf(false) }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 50.dp, bottom = 150.dp),
    ) {
        item {
            BackRow("Savings goals", "Back to Home", onBack)
            Spacer(Modifier.height(10.dp))
            Text(
                "Type what you're saving for and what you set aside. A goal is your own note: it " +
                    "doesn't move any real money, and it never counts as spending.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextMuted,
            )
            Spacer(Modifier.height(14.dp))
            WideButton(R.drawable.ic_plus, "New goal", onNew, Modifier.fillMaxWidth())
        }

        if (state.active.isEmpty()) {
            item {
                Spacer(Modifier.height(24.dp))
                Text(
                    if (state.archived.isEmpty()) "No goals yet. A laptop, next semester's fees, a phone: " +
                        "give it a name and a target, and add to it whenever you set money aside."
                    else "No goals in progress. Archived ones are below.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMuted,
                )
            }
        }

        items(state.active, key = { "goal-${it.goal.id}" }) { p ->
            Spacer(Modifier.height(11.dp))
            GoalCard(p) { onOpen(p.goal.id) }
        }

        if (state.archived.isNotEmpty()) {
            item {
                Spacer(Modifier.height(22.dp))
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { showArchived = !showArchived }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Archived (${state.archived.size})", style = MaterialTheme.typography.titleMedium, color = TextPrimary, modifier = Modifier.weight(1f))
                    Icon(
                        painterResource(if (showArchived) R.drawable.ic_chevron_down else R.drawable.ic_chevron_right),
                        contentDescription = if (showArchived) "Hide archived goals" else "Show archived goals",
                        tint = TextMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            if (showArchived) {
                items(state.archived, key = { "goal-${it.goal.id}" }) { p ->
                    Spacer(Modifier.height(9.dp))
                    GoalCard(p) { onOpen(p.goal.id) }
                }
            }
        }
    }
}

/** One goal in the list: name, saved of target, the bar, and what's left or the pace. */
@Composable
private fun GoalCard(p: GoalProgress, onClick: () -> Unit) {
    val now = today(ACCRA)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 13.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(p.goal.name, style = MaterialTheme.typography.titleMedium, color = TextPrimary, modifier = Modifier.weight(1f), maxLines = 1)
            if (p.reached) Badge("Reached")
            if (p.archived) Badge("Archived")
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(p.saved.asCedis(), style = StatMoneyStyle, color = TextPrimary)
            Text(" of ${p.goal.target.asCedis()} · ${p.percent}%", style = MaterialTheme.typography.bodySmall, color = TextMuted)
        }
        Spacer(Modifier.height(8.dp))
        Bar(p.fraction, Accent, Border)
        Spacer(Modifier.height(7.dp))
        Text(
            when {
                p.reached || p.archived -> toGoText(p)
                else -> Goals.paceLine(p.pace, now) ?: toGoText(p)
            },
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
        )
    }
}

internal fun toGoText(p: GoalProgress): String = when {
    p.over > 0 -> "${p.over.asCedis()} more than the target"
    p.left == 0L -> "The whole target is saved"
    else -> "${p.left.asCedis()} to go"
}
