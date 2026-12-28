package gh.mutalib.sika.ui.cash

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R
import gh.mutalib.sika.data.CashEntryEntity
import gh.mutalib.sika.data.CategoryEntity
import gh.mutalib.sika.ledger.CashEntries
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.parser.asPlainCedis
import gh.mutalib.sika.ui.AmountField
import gh.mutalib.sika.ui.BoxLabel
import gh.mutalib.sika.ui.Chip
import gh.mutalib.sika.ui.CloseKeyboardWith
import gh.mutalib.sika.ui.DayPicker
import gh.mutalib.sika.ui.DeleteQuestion
import gh.mutalib.sika.ui.IconChip
import gh.mutalib.sika.ui.NoteField
import gh.mutalib.sika.ui.SaveButton
import gh.mutalib.sika.ui.SheetColumn
import gh.mutalib.sika.ui.home.ACCRA
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.AccentContrast
import gh.mutalib.sika.ui.theme.Danger
import gh.mutalib.sika.ui.theme.SurfaceRaised
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import gh.mutalib.sika.ui.TypedNote
import gh.mutalib.sika.ui.WordButton

/**
 * Type one cash entry, or change or delete one (PLAN C1).
 *
 * The order is the order of the question in his head: spent or received, how much, on what,
 * what it was, when. Only the amount is required; the time starts at now, because cash is
 * typed most often at the moment it is spent.
 *
 * ⚠ **Nothing is written until Save** — the same rule as the transaction sheet (2026-08-31):
 * a tap selects, Save writes.
 *
 * @param entry the entry being changed, or null for a new one.
 * @param startOut for a new entry, whether it opens on "Spent" (true) or "Received".
 * @param spendCategories the same spending list a MoMo payment is offered.
 * @param moneyInCategories offered for cash received only while [labelMoneyIn] is on (PLAN I1).
 */
@Composable
fun CashEntrySheet(
    entry: CashEntryEntity?,
    startOut: Boolean,
    spendCategories: List<CategoryEntity>,
    moneyInCategories: List<CategoryEntity>,
    labelMoneyIn: Boolean,
    onSave: (occurredAt: Long, direction: Direction, amount: Long, label: String?, note: String?) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val key = entry?.id ?: -1L
    var out by remember(key) { mutableStateOf(entry?.let { it.direction == Direction.OUT } ?: startOut) }
    var amount by remember(key) { mutableStateOf(entry?.amount?.asPlainCedis().orEmpty()) }
    var label by remember(key) { mutableStateOf(entry?.label) }
    var note by remember(key) { mutableStateOf(entry?.note.orEmpty()) }
    val opened = remember(key) { System.currentTimeMillis() }
    val startAt = remember(key) { Instant.ofEpochMilli(entry?.occurredAt ?: opened).atZone(ACCRA) }
    var date by remember(key) { mutableStateOf(startAt.toLocalDate()) }
    var time by remember(key) { mutableStateOf(startAt.toLocalTime().withSecond(0).withNano(0)) }
    var asking by remember(key) { mutableStateOf<Asking?>(null) }
    CloseKeyboardWith(key)

    // A label from the other list must not ride along when the direction flips.
    val offered = if (out) spendCategories else if (labelMoneyIn) moneyInCategories else emptyList()
    val shownLabel = label?.takeIf { l -> offered.any { it.name == l } || (entry?.label == l && (entry.direction == Direction.OUT) == out) }

    // Today's time is checked against the clock at Save, not when the sheet opened.
    val occurredAt = CashEntries.at(date, time, ACCRA)
    val problem = CashEntries.problem(amount, occurredAt, maxOf(System.currentTimeMillis(), opened))
    val parsed = CashEntries.amountOf(amount)
    val changed = entry == null || parsed != entry.amount || (entry.direction == Direction.OUT) != out ||
        shownLabel != entry.label || note.trim() != entry.note.orEmpty() || occurredAt != entry.occurredAt
    val ready = problem == null && parsed != null && changed

    SheetColumn(modifier) {
        Text(
            if (entry == null) "Physical cash" else "Change this cash entry",
            style = MaterialTheme.typography.headlineSmall,
            color = TextPrimary,
        )
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Spent", selected = out) { if (!out) { out = true; label = null } }
            Chip("Received", selected = !out) { if (out) { out = false; label = null } }
        }
        Spacer(Modifier.height(16.dp))

        BoxLabel("HOW MUCH?")
        AmountField(amount) { amount = it }
        Spacer(Modifier.height(16.dp))

        if (out || labelMoneyIn) {
            BoxLabel(if (out) "ON WHAT?" else "WHERE DID IT COME FROM?", gap = 8.dp)
            LabelChips(offered.map { it.name }, shownLabel) { label = it }
            Spacer(Modifier.height(16.dp))
        }

        BoxLabel(if (out) "WHAT WAS IT?" else "A NOTE")
        NoteField(note, if (out) "Rice, trotro, kenkey - optional" else "Optional") { note = it }
        Spacer(Modifier.height(16.dp))

        BoxLabel("WHEN?", gap = 8.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconChip(R.drawable.ic_calendar, dayText(date)) { asking = Asking.DATE }
            IconChip(R.drawable.ic_clock, TIME.format(time)) { asking = Asking.TIME }
        }
        Spacer(Modifier.height(18.dp))

        SaveButton(
            ready = ready,
            label = when {
                ready -> if (out) "Save cash spent" else "Save cash received"
                problem != null -> problem
                else -> "Saved"
            },
        ) {
            onSave(
                occurredAt,
                if (out) Direction.OUT else Direction.IN,
                parsed ?: return@SaveButton,
                shownLabel,
                note.trim().ifEmpty { null },
            )
            onDismiss()
        }
        TypedNote(
            "You type cash yourself. No message stands behind it, so Finotra can't " +
                "check it, and it never enters the balance check.",
        )
        if (entry != null) DeleteLink { asking = Asking.DELETE }
    }

    when (asking) {
        Asking.DATE -> {
            val today = LocalDate.now(ACCRA)
            DayPicker(start = date, onPick = { date = it }, onDismiss = { asking = null }) { it <= today }
        }
        Asking.TIME -> TimeDialog(start = time, onPick = { time = it }, onDismiss = { asking = null })
        Asking.DELETE -> if (entry != null) {
            DeleteQuestion(
                title = "Delete this cash entry?",
                text = (if (entry.direction == Direction.OUT) "Cash spent, " else "Cash received, ") +
                    entry.amount.asCedis() + ". It leaves every total and the report. " +
                    "This can't be undone, but you can type it again.",
                onDelete = { onDelete(); onDismiss() },
                onDismiss = { asking = null },
            )
        }
        null -> Unit
    }
}

/** What is open over the sheet. */
private enum class Asking { DATE, TIME, DELETE }

/** The categories, with the entry's own among them even when it has since been put away. */
@Composable
private fun LabelChips(offered: List<String>, chosen: String?, onChoose: (String?) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        (offered + listOfNotNull(chosen)).distinct().forEach { name ->
            // A second tap on the chosen one clears it: a category is optional here.
            Chip(name, selected = chosen == name) { onChoose(if (chosen == name) null else name) }
        }
    }
}

@Composable
private fun DeleteLink(onClick: () -> Unit) {
    Spacer(Modifier.height(10.dp))
    Row(
        Modifier.clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_trash), contentDescription = null, tint = Danger, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(8.dp))
        Text("Delete this entry", style = MaterialTheme.typography.bodyMedium, color = Danger)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(start: LocalTime, onPick: (LocalTime) -> Unit, onDismiss: () -> Unit) {
    val state = rememberTimePickerState(initialHour = start.hour, initialMinute = start.minute, is24Hour = false)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceRaised,
        confirmButton = { WordButton("Set", Accent) { onPick(LocalTime.of(state.hour, state.minute)); onDismiss() } },
        dismissButton = { WordButton("Cancel", TextMuted, onClick = onDismiss) },
        text = {
            TimePicker(
                state = state,
                colors = TimePickerDefaults.colors(
                    clockDialSelectedContentColor = AccentContrast,
                    selectorColor = Accent,
                    timeSelectorSelectedContainerColor = Accent.copy(alpha = 0.25f),
                    periodSelectorSelectedContainerColor = Accent.copy(alpha = 0.25f),
                ),
            )
        },
    )
}

private fun dayText(date: LocalDate): String {
    val today = LocalDate.now(ACCRA)
    return when (date) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> DAY.format(date)
    }
}

private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM")
private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mma")
