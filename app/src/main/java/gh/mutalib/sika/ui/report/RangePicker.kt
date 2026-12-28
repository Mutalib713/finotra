package gh.mutalib.sika.ui.report

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.AccentContrast
import gh.mutalib.sika.ui.theme.SurfaceRaised
import gh.mutalib.sika.ui.theme.TextMuted
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Material's date-range picker, for a custom report (R1, 2026-12-06).
 *
 * ⚠ **The picker works in UTC millis and Sika in Africa/Accra dates**, converted through UTC
 * in both directions exactly as [gh.mutalib.sika.ui.DayPicker] does. Accra is
 * UTC+0 so a slip would be invisible here and a day out anywhere else.
 *
 * Days after [today] cannot be picked: there is nothing there yet, and a range that runs into
 * the future would report an end it has not reached.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RangePicker(
    initialFirst: LocalDate,
    initialLast: LocalDate,
    today: LocalDate,
    onPick: (LocalDate, LocalDate) -> Unit,
    onDismiss: () -> Unit,
) {
    val latest = remember(today) { today.toUtcMillis() }
    // ⚠ Material throws on a day outside its years, or a last day before the first. A range stepped
    // back past 2020, or one that runs beyond today, has to open like any other.
    val last = minOf(initialLast, today)
    val first = minOf(initialFirst, last)
    val state = rememberDateRangePickerState(
        initialSelectedStartDateMillis = first.toUtcMillis(),
        initialSelectedEndDateMillis = last.toUtcMillis(),
        yearRange = minOf(2020, first.year)..today.year,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis <= latest
            override fun isSelectableYear(year: Int): Boolean = year <= today.year
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        colors = DatePickerDefaults.colors(containerColor = SurfaceRaised),
        confirmButton = {
            TextButton(
                // One day picked and no end yet means a one-day range — the most literal
                // reading of what was tapped, rather than a button that does nothing.
                enabled = state.selectedStartDateMillis != null,
                onClick = {
                    val first = state.selectedStartDateMillis?.toLocalDate() ?: return@TextButton
                    val last = state.selectedEndDateMillis?.toLocalDate() ?: first
                    onPick(first, last)
                },
            ) {
                Text("Show", style = MaterialTheme.typography.titleMedium, color = Accent)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", style = MaterialTheme.typography.titleMedium, color = TextMuted)
            }
        },
    ) {
        DateRangePicker(
            state = state,
            title = {
                Text(
                    "Pick the first and last day",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextMuted,
                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp),
                )
            },
            colors = DatePickerDefaults.colors(
                containerColor = SurfaceRaised,
                selectedDayContainerColor = Accent,
                selectedDayContentColor = AccentContrast,
                dayInSelectionRangeContainerColor = Accent.copy(alpha = 0.22f),
                todayDateBorderColor = Accent,
            ),
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}

private fun LocalDate.toUtcMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

private fun Long.toLocalDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()
