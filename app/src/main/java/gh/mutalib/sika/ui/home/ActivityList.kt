package gh.mutalib.sika.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.data.CashEntryEntity
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.countedInflow
import gh.mutalib.sika.ledger.countedOutflow
import gh.mutalib.sika.ledger.dateIn
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.parser.asMoneyOut
import gh.mutalib.sika.ui.theme.LabelStyle
import gh.mutalib.sika.ui.theme.StatMoneyStyle
import gh.mutalib.sika.ui.theme.Surface
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter

// Activity's list: its total, the day headings, and what it says when nothing matches.

/** Grouped by day, newest first: "TODAY", "YESTERDAY", then "MON 14 DEC 2026". */
internal fun byDay(rows: List<TransactionEntity>, cash: List<CashEntryEntity>, now: LocalDate): List<DayGroup> {
    val momo = rows.groupBy { Instant.ofEpochMilli(it.occurredAt).atZone(ACCRA).toLocalDate() }
    val typed = cash.groupBy { it.dateIn(ACCRA) }
    return (momo.keys + typed.keys).sortedDescending().map { date ->
        DayGroup(
            label = when (date) {
                // Upper case like every other day heading, as in his mockup (TODAY, YESTERDAY).
                now -> "TODAY"
                now.minusDays(1) -> "YESTERDAY"
                else -> DAY.format(date).uppercase()
            },
            rows = momo[date].orEmpty(),
            date = date,
            cash = typed[date].orEmpty(),
        )
    }
}

private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM yyyy")

/**
 * Money out on screen: the wallets' rows with fee and tax, plus typed cash spent. Counted the way
 * every total is (W2-4/W2-5) — a greyed bank debit adds nothing, an own move only its fee.
 */
private fun outOf(day: DayGroup): Long =
    day.rows.sumOf { it.countedOutflow() } +
        day.cash.filter { it.direction == Direction.OUT }.sumOf { it.amount }

/** Money in on screen, counted by the same rules. */
private fun inOf(day: DayGroup): Long =
    day.rows.sumOf { it.countedInflow() } +
        day.cash.filter { it.direction == Direction.IN }.sumOf { it.amount }

/** What left, as everywhere in the list. A list of nothing but money in says what came in instead. */
internal fun totalWords(days: List<DayGroup>): String {
    val out = days.sumOf { outOf(it) }
    val came = days.sumOf { inOf(it) }
    return if (out == 0L && came > 0L) "+${came.asCedis()}" else out.asMoneyOut()
}

/** What is on screen right now, and what it comes to. */
@Composable
internal fun Summary(shown: Int, days: List<DayGroup>) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(15.dp))
            .background(Surface)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (shown == 1) "1 transaction" else "$shown transactions",
            style = MaterialTheme.typography.bodyMedium,
            color = TextMuted,
            modifier = Modifier.weight(1f),
        )
        Text(totalWords(days), style = StatMoneyStyle, color = TextPrimary)
    }
}

/** A day, and what left the wallets that day: "Tuesday was GHS 183" at a glance. */
@Composable
internal fun DayHeading(day: DayGroup) {
    val out = outOf(day)
    Row(
        Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 2.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(day.label, style = LabelStyle, color = TextMuted, modifier = Modifier.weight(1f))
        if (out > 0) {
            Text(
                out.asMoneyOut(),
                style = MaterialTheme.typography.bodyMedium,
                color = TextMuted,
            )
        }
    }
}

/** No transactions at all — nothing to do with the filters. */
@Composable
internal fun NothingHereYet() {
    Column(
        Modifier.fillMaxWidth().padding(top = 60.dp, start = 20.dp, end = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "Nothing here yet",
            style = MaterialTheme.typography.headlineSmall,
            color = TextPrimary,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "Every money text Finotra reads becomes a row on this screen. None have been read " +
                "yet, so there is nothing to show — this is not a filter hiding them.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextMuted,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun NothingMatches() {
    Column(
        Modifier.fillMaxWidth().padding(top = 60.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "Nothing matches that",
            style = MaterialTheme.typography.headlineSmall,
            color = TextPrimary,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "Try another filter or account, or tap All.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextMuted,
            textAlign = TextAlign.Center,
        )
    }
}
