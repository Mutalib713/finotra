package gh.mutalib.sika.ui.settings

import androidx.compose.foundation.background
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import gh.mutalib.sika.ui.theme.Danger
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import gh.mutalib.sika.data.NAME_LIMIT
import gh.mutalib.sika.data.TermEntity
import gh.mutalib.sika.ledger.today
import gh.mutalib.sika.ui.DayPicker
import gh.mutalib.sika.ui.DialogButtons
import gh.mutalib.sika.ui.DialogCard
import gh.mutalib.sika.ui.SuggestionField
import gh.mutalib.sika.ui.home.ACCRA
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.Border
import gh.mutalib.sika.ui.theme.Surface
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import java.time.LocalDate

// The box that adds or changes one semester.

/**
 * Editing one semester: its name, and the two dates.
 *
 * ⚠ **The name is free text with a suggestion already in it, never a picker.** Mutalib asked
 * for "first sem year 1 *or something*", and the "or something" is the load-bearing half —
 * KNUST's numbering is his, and another school's trimesters would make a fixed list nonsense.
 *
 * ⚠ **Both date buttons show the INCLUSIVE last day**, while the row stores an exclusive end.
 * Asking someone to enter "the day after my semester ends" would be correct and unusable.
 */
@Composable
fun TermEditor(
    term: TermEntity,
    /**
     * What the bulb offers, best guess first. The first entry is also the box's placeholder
     * and the name an untouched field falls back to on save, so this must never be empty.
     *
     * ⚠ **More than one, because the series is knowable and he may be adding out of order.**
     * A student setting up three semesters at once should not have to retype
     * "Year 2, first semester" by hand just because Sika guessed the next one in sequence.
     */
    suggestions: List<String>,
    onSave: (TermEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    // ⚠ **Nothing is filled in for a new one — Mutalib, 2026-09-03: "dont name and give date
    // automatically just suggest".** A pre-filled name and a pair of invented dates look like
    // answers, and an answer you did not give is one you stop reading. So a new semester opens
    // blank, with the name as a PLACEHOLDER and the dates as "Choose".
    val isNew = term.id == 0L
    var name by remember(term.id) { mutableStateOf(if (isNew) "" else term.name) }
    var start by remember(term.id) {
        mutableStateOf<LocalDate?>(if (isNew) null else term.start)
    }
    var lastDay by remember(term.id) {
        mutableStateOf<LocalDate?>(if (isNew) null else term.endExclusive.minusDays(1))
    }
    val suggestion = suggestions.first()
    var picking by remember { mutableStateOf<Edge?>(null) }
    // ⚠ **A name is required. Mutalib, 2026-09-04: saving with the box empty used to take
    // the suggestion, and he was right that it should not.** The suggestion is grey
    // placeholder text, which reads as a hint rather than as a value — so "save without
    // typing" felt like saving nothing and silently produced "First semester, Year 1".
    // A name someone did not choose is worse than being made to choose one, because the
    // whole point of naming semesters was that he calls them what he calls them.
    val named = name.isNotBlank()
    val ready = named && start != null && lastDay != null && lastDay!!.isAfter(start)

    DialogCard(onDismiss) {
        Text("Semester", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
        Spacer(Modifier.height(12.dp))
        // ⚠ **The bulb, not a chip and not the placeholder — third attempt, and his call.**
        // The placeholder failed because Material only draws one while the field is focused
        // AND empty, so the suggestion was invisible until he was already typing over it.
        // The chip that replaced it worked but was not what he kept asking for, and it put
        // a `labelSmall` heading beside `bodySmall` chip text — the font mismatch he
        // spotted. `SuggestionField` carries the whole pattern now.
        SuggestionField(
            value = name,
            onValueChange = { name = it.take(NAME_LIMIT) },
            prompt = "Which semester and year are you in?",
            examples = suggestions.take(2),
            placeholder = suggestion,
            label = "Name",
        )

        Spacer(Modifier.height(12.dp))
        DateButton("Starts", start) { picking = Edge.START }
        Spacer(Modifier.height(8.dp))
        DateButton("Ends", lastDay) { picking = Edge.END }

        // ⚠ Said plainly rather than silently corrected. Swapping the dates for him would
        // be guessing which one he mistyped.
        if (start != null && lastDay != null && !lastDay!!.isAfter(start)) {
            Spacer(Modifier.height(9.dp))
            Text(
                "The end has to come after the start.",
                style = MaterialTheme.typography.bodySmall,
                color = Danger,
            )
        }

        Spacer(Modifier.height(18.dp))
        DialogButtons("Save", enabled = ready, onCancel = onDismiss) {
            val first = start
            val last = lastDay
            if (first != null && last != null) {
                onSave(term.copy(name = name.trim(), startDay = first.toEpochDay(), endExclusiveDay = last.plusDays(1).toEpochDay()))
                onDismiss()
            }
        }
    }

    // ⚠ The calendar opens on a sensible date when none is set — that is the "suggest" half —
    // without writing anything back until he actually taps a day.
    when (picking) {
        Edge.START -> DayPicker(
            start = start ?: today(ACCRA),
            onPick = { start = it },
            onDismiss = { picking = null },
            title = "When does it start?",
        )
        Edge.END -> DayPicker(
            start = lastDay ?: (start ?: today(ACCRA)).plusMonths(4),
            onPick = { lastDay = it },
            onDismiss = { picking = null },
            title = "When does it end?",
        )
        null -> Unit
    }
}

private enum class Edge { START, END }

@Composable
private fun DateButton(label: String, value: LocalDate?, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(13.dp))
            .background(Surface)
            // ⚠ **The border is the fix, not the icons.** Mutalib, 2026-09-03: *"the start and
            // end it doesnt even show that it is a date picker"*. These rows sat directly under
            // an outlined text box wearing nothing but a fill, so they read as panels printing
            // a value rather than controls that open something. Matching the field's outline is
            // what puts them in the same family; the calendar says which kind of control, and
            // the chevron says it goes somewhere.
            .border(1.dp, Border, RoundedCornerShape(13.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(R.drawable.ic_calendar),
            contentDescription = null,
            tint = if (value == null) Accent else TextMuted,
            modifier = Modifier.size(15.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, color = TextMuted)
        Spacer(Modifier.weight(1f))
        Text(
            value?.let { TERM_DATE.format(it) } ?: "Choose",
            style = MaterialTheme.typography.bodyMedium,
            color = if (value == null) Accent else TextPrimary,
        )
        Spacer(Modifier.width(6.dp))
        Icon(
            painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = TextMuted,
            modifier = Modifier.size(13.dp),
        )
    }
}
