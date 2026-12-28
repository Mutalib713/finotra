/*
 * The one calendar every date in the app is picked with.
 */
package gh.mutalib.sika.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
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
 * Material's calendar in Sika's colours.
 *
 * ⚠ **It works in UTC millis and Sika works in Africa/Accra dates**, and the conversion is written out
 * in both directions rather than left to luck. Accra is UTC+0, so a mistake here would be invisible on
 * the phone this was built on and a day out everywhere else.
 *
 * A hand-built calendar would have been worse: date entry is a solved problem with real accessibility
 * behaviour attached.
 *
 * @param start the day it opens on.
 * @param allowed the days that can be picked at all.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DayPicker(
    start: LocalDate?,
    onPick: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
    title: String? = null,
    allowed: (LocalDate) -> Boolean = { true },
) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = start?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean = allowed(utcDay(utcTimeMillis))
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        colors = DatePickerDefaults.colors(containerColor = SurfaceRaised),
        confirmButton = {
            WordButton("Set", Accent) {
                state.selectedDateMillis?.let { onPick(utcDay(it)) }
                onDismiss()
            }
        },
        dismissButton = { WordButton("Cancel", TextMuted, onClick = onDismiss) },
    ) {
        if (title == null) {
            DatePicker(state = state, colors = pickerColors())
        } else {
            DatePicker(
                state = state,
                title = {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium,
                        color = TextMuted,
                        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp),
                    )
                },
                colors = pickerColors(),
            )
        }
    }
}

private fun utcDay(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun pickerColors() = DatePickerDefaults.colors(
    containerColor = SurfaceRaised,
    selectedDayContainerColor = Accent,
    selectedDayContentColor = AccentContrast,
    todayDateBorderColor = Accent,
)
