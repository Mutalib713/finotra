package gh.mutalib.sika.ui.cash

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
import gh.mutalib.sika.data.CashEntryEntity
import gh.mutalib.sika.ledger.CashBook
import gh.mutalib.sika.ledger.Period
import gh.mutalib.sika.ledger.dateIn
import gh.mutalib.sika.ledger.today
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.parser.asMoneyOut
import gh.mutalib.sika.ui.Aura
import gh.mutalib.sika.ui.home.ACCRA
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.AccentContrast
import gh.mutalib.sika.ui.theme.BalanceStyle
import gh.mutalib.sika.ui.theme.LabelStyle
import gh.mutalib.sika.ui.theme.StatMoneyStyle
import gh.mutalib.sika.ui.theme.Surface
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import gh.mutalib.sika.ui.TypedMark

/**
 * Physical cash — its own pocket (PLAN C1, his words: "if i have physical cash is different
 * from when i have momo").
 *
 * Cash left at the top, the two ways to type an entry under it, then every entry by day. Tap an
 * entry to change it or delete it.
 */
@Composable
fun CashScreen(
    book: CashBook,
    animated: Boolean,
    onBack: () -> Unit,
    onAdd: (out: Boolean) -> Unit,
    onEdit: (CashEntryEntity) -> Unit,
    onSetHaveNow: (Long) -> Unit,
    onClearStart: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var counting by remember { mutableStateOf(false) }
    val now = today(ACCRA)
    val month = Period.monthOf(now)
    val thisMonth = book.entries.filter { month.contains(it.dateIn(ACCRA)) }
    val days = book.entries.groupBy { it.dateIn(ACCRA) }.toSortedMap(reverseOrder())

    Box(modifier.fillMaxSize()) {
        Aura(animated = animated)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 50.dp, bottom = 150.dp),
        ) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(40.dp).clip(RoundedCornerShape(20.dp)).clickable(onClick = onBack),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_back_double),
                            contentDescription = "Back to Home",
                            tint = TextPrimary,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Text("Physical cash", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
                }
                Spacer(Modifier.height(14.dp))
            }

            item {
                LeftCard(book, onCount = { counting = true })
                Spacer(Modifier.height(11.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                    AddButton(R.drawable.ic_minus, "Spent cash", Modifier.weight(1f)) { onAdd(true) }
                    AddButton(R.drawable.ic_plus, "Got cash", Modifier.weight(1f)) { onAdd(false) }
                }
                if (thisMonth.isNotEmpty()) {
                    Spacer(Modifier.height(11.dp))
                    val out = thisMonth.filter { it.direction == Direction.OUT }.sumOf { it.amount }
                    val moneyIn = thisMonth.filter { it.direction == Direction.IN }.sumOf { it.amount }
                    Text(
                        "This month: ${out.asCedis()} spent, ${moneyIn.asCedis()} received. " +
                            "Both count in Home and the report, marked as typed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                    )
                }
            }

            if (days.isEmpty()) {
                item {
                    Spacer(Modifier.height(28.dp))
                    Text(
                        "Nothing typed yet. When you pay with notes or coins, type it here, so " +
                            "it counts toward your categories and limits like any payment does.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextMuted,
                    )
                }
            }

            days.forEach { (date, entries) ->
                item(key = "cash-day-$date") {
                    val out = entries.filter { it.direction == Direction.OUT }.sumOf { it.amount }
                    Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 2.dp), verticalAlignment = Alignment.Bottom) {
                        Text(dayLabel(date, now), style = LabelStyle, color = TextMuted, modifier = Modifier.weight(1f))
                        if (out > 0) Text(out.asMoneyOut(), style = MaterialTheme.typography.bodyMedium, color = TextMuted)
                    }
                }
                items(entries.sortedByDescending { it.occurredAt }, key = { "cash-${it.id}" }) { entry ->
                    CashRow(entry) { onEdit(entry) }
                }
            }

            item {
                Spacer(Modifier.height(22.dp))
                // ⚠ What this pocket cannot do, said where it is used (Sacred Rule 11's spirit).
                Text(
                    "Finotra can't see your cash, so cash left is only as right as what you type. " +
                        "If it's off, count your cash and set it again.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                )
            }
        }
    }

    if (counting) {
        HaveNowDialog(
            hasStart = book.start != null,
            onSet = { onSetHaveNow(it); counting = false },
            onForget = { onClearStart(); counting = false },
            onDismiss = { counting = false },
        )
    }
}

/**
 * Home's card for the cash pocket (PLAN C1): cash left, or an invitation to start. Tap to open
 * the cash screen.
 */
@Composable
fun CashCard(book: CashBook, monthCashOut: Long, onOpen: () -> Unit, modifier: Modifier = Modifier) {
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
            Icon(painterResource(R.drawable.ic_wallet), contentDescription = null, tint = Accent, modifier = Modifier.size(15.dp))
        }
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text("PHYSICAL CASH", style = LabelStyle, color = TextMuted)
            Spacer(Modifier.height(2.dp))
            when {
                book.leftNow != null -> {
                    Text("${book.leftNow!!.asCedis()} left", style = StatMoneyStyle, color = TextPrimary, maxLines = 1)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TypedMark()
                        if (monthCashOut > 0) {
                            Text(
                                " · ${monthCashOut.asCedis()} spent this month",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted,
                            )
                        }
                    }
                }
                book.inUse -> {
                    Text("${monthCashOut.asCedis()} spent this month", style = StatMoneyStyle, color = TextPrimary, maxLines = 1)
                    Text("Set the cash you have to see cash left", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                }
                else -> {
                    Text("Paid with notes or coins?", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Text("Type it here so it counts too", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                }
            }
        }
        Icon(
            painterResource(R.drawable.ic_chevron_right),
            contentDescription = "Open physical cash",
            tint = TextMuted,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun LeftCard(book: CashBook, onCount: () -> Unit) {
    val left = book.leftNow
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Accent)
            .padding(horizontal = 18.dp, vertical = 16.dp),
    ) {
        Text("CASH LEFT", style = LabelStyle, color = AccentContrast.copy(alpha = 0.68f))
        Spacer(Modifier.height(3.dp))
        if (left != null) {
            Text(left.asCedis(), style = BalanceStyle, color = AccentContrast)
            Text(
                "Worked out from what you typed · not read from a message",
                style = MaterialTheme.typography.bodySmall,
                color = AccentContrast.copy(alpha = 0.75f),
            )
        } else {
            Text(
                "Not set yet",
                style = MaterialTheme.typography.headlineSmall,
                color = AccentContrast,
            )
            Text(
                "Count the cash you have now, and Finotra keeps it up to date from what you type.",
                style = MaterialTheme.typography.bodySmall,
                color = AccentContrast.copy(alpha = 0.75f),
            )
        }
        if (left != null && left < 0) {
            Spacer(Modifier.height(6.dp))
            // ⚠ Never hidden or floored at zero: below zero means something was typed wrong or
            // forgotten, and that is exactly what he needs to see.
            Text(
                "Below zero: an amount received may be missing. Count your cash and set it again.",
                style = MaterialTheme.typography.bodySmall,
                color = AccentContrast,
            )
        }
        Spacer(Modifier.height(11.dp))
        Text(
            if (left == null) "Set the cash you have now" else "Count again",
            style = MaterialTheme.typography.titleMedium,
            color = AccentContrast,
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(AccentContrast.copy(alpha = 0.13f))
                .clickable(onClick = onCount)
                .padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun AddButton(icon: Int, label: String, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .clip(RoundedCornerShape(17.dp))
            .background(Surface)
            .clickable(onClick = onClick)
            .padding(vertical = 13.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.titleMedium, color = Accent)
    }
}

private fun dayLabel(date: LocalDate, today: LocalDate): String = when (date) {
    today -> "Today"
    today.minusDays(1) -> "Yesterday"
    else -> DAY.format(date).uppercase()
}

private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM")
