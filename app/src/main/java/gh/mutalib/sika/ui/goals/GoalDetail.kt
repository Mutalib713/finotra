package gh.mutalib.sika.ui.goals

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.width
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
import gh.mutalib.sika.data.GoalMoveEntity
import gh.mutalib.sika.ledger.GoalProgress
import gh.mutalib.sika.ledger.Goals
import gh.mutalib.sika.ledger.signed
import gh.mutalib.sika.ledger.today
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.ui.Action
import gh.mutalib.sika.ui.BackRow
import gh.mutalib.sika.ui.Bar
import gh.mutalib.sika.ui.DeleteQuestion
import gh.mutalib.sika.ui.Note
import gh.mutalib.sika.ui.WideButton
import gh.mutalib.sika.ui.dayOf
import gh.mutalib.sika.ui.home.ACCRA
import gh.mutalib.sika.ui.onDay
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.AccentContrast
import gh.mutalib.sika.ui.theme.BalanceStyle
import gh.mutalib.sika.ui.theme.Danger
import gh.mutalib.sika.ui.theme.LabelStyle
import gh.mutalib.sika.ui.theme.RowMoneyStyle
import gh.mutalib.sika.ui.theme.Surface
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import java.time.LocalDate
import gh.mutalib.sika.ui.TypedMark

// One goal: how far it has come, and every time money went in or out.

@Composable
internal fun GoalDetail(
    p: GoalProgress,
    onBack: () -> Unit,
    onEdit: (GoalEntity) -> Unit,
    onMove: (goalId: Long, takeOut: Boolean) -> Unit,
    onDeleteMove: (Long) -> Unit,
    onReached: (Long, Boolean) -> Unit,
    onArchived: (Long, Boolean) -> Unit,
    onDelete: (Long) -> Unit,
) {
    val now = today(ACCRA)
    var deleting by remember(p.goal.id) { mutableStateOf(false) }
    var deletingMove by remember(p.goal.id) { mutableStateOf<GoalMoveEntity?>(null) }
    val id = p.goal.id

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 50.dp, bottom = 150.dp),
    ) {
        item {
            BackRow(p.goal.name, "Back to savings goals", onBack)
            Spacer(Modifier.height(14.dp))
            SavedCard(p)
            val line = Goals.paceLine(p.pace, now)
            if (!p.reached && !p.archived && line != null) {
                Spacer(Modifier.height(11.dp))
                Note(line)
            }
            if (p.reached) {
                Spacer(Modifier.height(11.dp))
                Note("You marked this reached ${onDay(p.goal.reachedAt!!, now)}.")
            }
            if (p.full && !p.reached && !p.archived) {
                Spacer(Modifier.height(11.dp))
                // ⚠ Offered, never done for him: reaching the figure and being done are his call.
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Accent.copy(alpha = 0.14f))
                        .clickable { onReached(id, true) }.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("The whole target is saved. Mark it reached?", style = MaterialTheme.typography.bodyMedium, color = Accent)
                }
            }
            if (p.archived) {
                Spacer(Modifier.height(11.dp))
                Note("Archived ${onDay(p.goal.archivedAt!!, now)}. Bring it back to add to it again.")
            } else {
                Spacer(Modifier.height(11.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                    WideButton(R.drawable.ic_plus, "Put in", { onMove(id, false) }, Modifier.weight(1f))
                    WideButton(R.drawable.ic_minus, "Take out", { onMove(id, true) }, Modifier.weight(1f))
                }
            }

            Spacer(Modifier.height(18.dp))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Surface)) {
                if (!p.archived) {
                    Action(R.drawable.ic_check, if (p.reached) "Not reached after all" else "Mark as reached") {
                        onReached(id, !p.reached)
                    }
                    Action(R.drawable.ic_pencil, "Change name, target or date") { onEdit(p.goal) }
                }
                Action(R.drawable.ic_inbox, if (p.archived) "Bring back" else "Archive") { onArchived(id, !p.archived) }
                Action(R.drawable.ic_trash, "Delete this goal", Danger) { deleting = true }
            }

            Spacer(Modifier.height(22.dp))
            Text("History", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
            if (p.moves.isEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Nothing put in yet. Tap Put in when you set money aside for this.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMuted,
                )
            }
        }

        items(p.moves, key = { "move-${it.id}" }) { m ->
            MoveRow(m, now) { deletingMove = m }
        }

        item {
            Spacer(Modifier.height(22.dp))
            // ⚠ What a goal cannot do, said where it is used.
            Text(
                "Finotra can't see where you keep this money, so a goal is only as right as what you " +
                    "type. Putting money in doesn't change your balances or your cash left.",
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
            )
        }
    }

    if (deleting) {
        DeleteQuestion(
            title = "Delete \"${p.goal.name}\"?",
            text = "Its target and " + (if (p.moves.size == 1) "its 1 amount" else "its ${p.moves.size} amounts") +
                " go with it. Nothing else changes. This can't be undone; Archive keeps it instead.",
            onDelete = { onDelete(id); onBack() },
            onDismiss = { deleting = false },
        )
    }

    deletingMove?.let { m ->
        // ⚠ Checked here as well as in the database, so he is told why rather than shown a
        // button that does nothing.
        val allowed = p.saved - m.signed() >= 0L
        val what = (if (m.direction == Direction.IN) "Put in, " else "Taken out, ") + m.amount.asCedis() +
            " " + onDay(m.occurredAt, now)
        DeleteQuestion(
            title = if (allowed) "Delete this amount?" else "This can't be deleted",
            text = if (allowed) "$what. The goal's saved amount changes; nothing else does. This can't be undone."
            else "$what. Some of it was already taken out, so deleting it would leave this goal " +
                "below zero. Delete the amount taken out first.",
            onDelete = if (allowed) ({ onDeleteMove(m.id) }) else null,
            onDismiss = { deletingMove = null },
        )
    }
}

@Composable
private fun SavedCard(p: GoalProgress) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Accent)
            .padding(horizontal = 18.dp, vertical = 16.dp),
    ) {
        Text("SAVED", style = LabelStyle, color = AccentContrast.copy(alpha = 0.68f))
        Spacer(Modifier.height(3.dp))
        Text(p.saved.asCedis(), style = BalanceStyle, color = AccentContrast)
        Text(
            "of ${p.goal.target.asCedis()} · ${p.percent}%",
            style = MaterialTheme.typography.bodyMedium,
            color = AccentContrast.copy(alpha = 0.8f),
        )
        Spacer(Modifier.height(10.dp))
        Bar(p.fraction, AccentContrast, AccentContrast.copy(alpha = 0.18f))
        Spacer(Modifier.height(10.dp))
        Text(toGoText(p), style = MaterialTheme.typography.titleMedium, color = AccentContrast)
        Spacer(Modifier.height(2.dp))
        Text(
            "Typed by you · not read from a message",
            style = MaterialTheme.typography.bodySmall,
            color = AccentContrast.copy(alpha = 0.75f),
        )
    }
}

@Composable
private fun MoveRow(m: GoalMoveEntity, now: LocalDate, onClick: () -> Unit) {
    val putIn = m.direction == Direction.IN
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
            Modifier.size(31.dp).clip(RoundedCornerShape(10.dp)).background(Accent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(if (putIn) R.drawable.ic_plus else R.drawable.ic_minus),
                contentDescription = null,
                tint = Accent,
                modifier = Modifier.size(15.dp),
            )
        }
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(
                m.note ?: if (putIn) "Put in" else "Taken out",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                maxLines = 1,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                TypedMark()
                Text(
                    (if (m.note != null) (if (putIn) " · Put in" else " · Taken out") else "") +
                        " · " + dayOf(m.occurredAt, now),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                    maxLines = 1,
                )
            }
        }
        Text(
            (if (putIn) "+" else "−") + m.amount.asCedis(),
            style = RowMoneyStyle,
            color = if (putIn) Accent else TextPrimary,
        )
    }
}
