package gh.mutalib.sika.ui.debts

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
import gh.mutalib.sika.data.DebtEntity
import gh.mutalib.sika.data.DebtKind
import gh.mutalib.sika.ledger.Debts
import gh.mutalib.sika.ledger.Person
import gh.mutalib.sika.ledger.today
import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.ui.Action
import gh.mutalib.sika.ui.BackRow
import gh.mutalib.sika.ui.DeleteQuestion
import gh.mutalib.sika.ui.WideButton
import gh.mutalib.sika.ui.dayOf
import gh.mutalib.sika.ui.home.ACCRA
import gh.mutalib.sika.ui.onDay
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.AccentContrast
import gh.mutalib.sika.ui.theme.BalanceStyle
import gh.mutalib.sika.ui.theme.LabelStyle
import gh.mutalib.sika.ui.theme.RowMoneyStyle
import gh.mutalib.sika.ui.theme.Surface
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import java.time.LocalDate
import gh.mutalib.sika.ui.TypedMark

// One person: what is owed, and every payment and typed debt behind it.

@Composable
internal fun PersonDetail(
    p: Person,
    all: List<DebtEntity>,
    onBack: () -> Unit,
    onAdd: (kind: DebtKind?, person: String?) -> Unit,
    onDeleteLine: (Long) -> Unit,
    onOpenPayment: (String) -> Unit,
    paymentName: (String) -> String?,
) {
    val now = today(ACCRA)
    var deleting by remember(p.key) { mutableStateOf<DebtEntity?>(null) }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 50.dp, bottom = 150.dp),
    ) {
        item {
            BackRow(p.name, "Back to people", onBack)
            Spacer(Modifier.height(14.dp))
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Accent)
                    .padding(horizontal = 18.dp, vertical = 16.dp),
            ) {
                if (p.iOwe > 0L && p.owedToMe == 0L) {
                    Text("YOU OWE ${p.name.uppercase()}", style = LabelStyle, color = AccentContrast.copy(alpha = 0.68f))
                    Spacer(Modifier.height(3.dp))
                    Text(p.iOwe.asCedis(), style = BalanceStyle, color = AccentContrast)
                } else {
                    Text("OWES YOU", style = LabelStyle, color = AccentContrast.copy(alpha = 0.68f))
                    Spacer(Modifier.height(3.dp))
                    Text(p.owedToMe.asCedis(), style = BalanceStyle, color = AccentContrast)
                    if (p.iOwe > 0L) {
                        Text(
                            "And you owe ${p.name} ${p.iOwe.asCedis()}. Finotra keeps the two apart.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = AccentContrast.copy(alpha = 0.85f),
                        )
                    }
                }
                if (p.settled) {
                    Spacer(Modifier.height(4.dp))
                    Text("All settled", style = MaterialTheme.typography.titleMedium, color = AccentContrast)
                }
            }

            Spacer(Modifier.height(11.dp))
            // Settling, partly or fully: the amount is his to type, the whole balance offered.
            if (p.owedToMe > 0L || p.iOwe > 0L) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                    if (p.owedToMe > 0L) {
                        WideButton(R.drawable.ic_check, "They paid back", { onAdd(DebtKind.REPAID_TO_ME, p.name) }, Modifier.weight(1f))
                    }
                    if (p.iOwe > 0L) {
                        WideButton(R.drawable.ic_check, "I paid back", { onAdd(DebtKind.REPAID_BY_ME, p.name) }, Modifier.weight(1f))
                    }
                }
                Spacer(Modifier.height(11.dp))
            }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Surface)) {
                Action(R.drawable.ic_plus, "I lent ${p.name} more") { onAdd(DebtKind.LENT, p.name) }
                Action(R.drawable.ic_minus, "I borrowed from ${p.name}") { onAdd(DebtKind.BORROWED, p.name) }
            }

            Spacer(Modifier.height(22.dp))
            Text("History", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
        }

        items(p.lines, key = { "line-${it.id}" }) { line ->
            LineRow(line, now, line.txId?.let(paymentName)) {
                val tx = line.txId
                if (tx != null) onOpenPayment(tx) else deleting = line
            }
        }

        item {
            Spacer(Modifier.height(22.dp))
            // ⚠ What this cannot do, said where it is used.
            Text(
                "Finotra can't tell when someone pays you back in cash, or whose money a payment " +
                    "in is: mark it yourself. A payment marked here changes only its own figures; " +
                    "a typed one changes no total at all.",
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
            )
        }
    }

    deleting?.let { line ->
        // ⚠ Checked here as well as in the database, so he is told why rather than shown a
        // button that does nothing.
        val problem = Debts.deleteProblem(line, all)
        DeleteQuestion(
            title = if (problem == null) "Delete this?" else "This can't be deleted",
            text = Debts.lineText(line) + " " + onDay(line.occurredAt, now) + ". " +
                (problem ?: "What ${p.name} owes changes; nothing else does. This can't be undone."),
            onDelete = if (problem == null) ({ onDeleteLine(line.id) }) else null,
            onDismiss = { deleting = null },
        )
    }
}

@Composable
private fun LineRow(line: DebtEntity, now: LocalDate, payment: String?, onClick: () -> Unit) {
    val towardHim = line.kind == DebtKind.REPAID_TO_ME || line.kind == DebtKind.BORROWED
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
                painterResource(if (line.txId != null) R.drawable.ic_message else R.drawable.ic_people),
                contentDescription = null,
                tint = Accent,
                modifier = Modifier.size(15.dp),
            )
        }
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(line.note ?: Debts.lineText(line).substringBeforeLast(" GHS"), style = MaterialTheme.typography.titleMedium, color = TextPrimary, maxLines = 1)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (line.txId == null) TypedMark()
                Text(
                    (if (line.txId != null) "Payment" + (payment?.let { " · ${it.trim()}" } ?: " · not on this phone") else "") +
                        " · " + dayOf(line.occurredAt, now),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                    maxLines = 1,
                )
            }
        }
        Text(
            (if (towardHim) "+" else "−") + line.amount.asCedis(),
            style = RowMoneyStyle,
            color = if (towardHim) Accent else TextPrimary,
        )
    }
}
