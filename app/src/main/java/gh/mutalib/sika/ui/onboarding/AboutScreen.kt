package gh.mutalib.sika.ui.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import gh.mutalib.sika.data.NAME_LIMIT
import gh.mutalib.sika.ui.DayPicker
import gh.mutalib.sika.ui.accounts.TickBox
import gh.mutalib.sika.ui.fieldColors
import gh.mutalib.sika.ui.settings.SectionLabel
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.Border
import gh.mutalib.sika.ui.theme.Surface
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import java.io.Serializable
import java.time.LocalDate
import java.time.format.DateTimeFormatter

// Setup screen 6: his name, and whether he is a student. Both optional.

/** What he has answered so far. The flow keeps it, so back and a rotation don't lose it. */
internal data class AboutYou(
    val name: String = "",
    /** Null until he taps one. Not answering is the same as No, but neither box is ticked for him. */
    val student: Boolean? = null,
    val start: LocalDate? = null,
    val end: LocalDate? = null,
) : Serializable {
    val datesWrong: Boolean get() = student == true && start != null && end != null && !end.isAfter(start)
}

private enum class DateField { START, END }

/**
 * ⚠ **The dates only appear under a Yes** — Mutalib's shape, 2026-09-01: the question and its
 * consequence stay visible together, so the dates are plainly because of the answer above them.
 * Leaving them empty is a real answer: someone setting this up in the holidays has no term to name.
 */
@Composable
internal fun AboutScreen(about: AboutYou, onChange: (AboutYou) -> Unit, onNext: () -> Unit, onSkip: () -> Unit) {
    var picking by rememberSaveable { mutableStateOf<DateField?>(null) }
    val focus = LocalFocusManager.current
    val clock = LocalSetupClock.current
    OnboardingFrame(
        OnboardingStep.ABOUT,
        primary = "Continue", onPrimary = onNext, arrow = true, ready = !about.datesWrong,
        quiet = "Skip", onQuiet = onSkip,
        centred = false,
    ) {
        Headline("A little about you.", Modifier.arrives(clock, 0), centred = false)
        Sub("Both are optional, and they stay on this phone.", Modifier.arrives(clock, 1), centred = false)
        Spacer(Modifier.height(8.dp))
        Part(2) { SectionLabel("YOUR NAME") }
        Part(3) { NameBox(about.name) { onChange(about.copy(name = it)) } }
        Fine("For the greeting on Home, and to spot money you send to yourself.", Modifier.arrives(clock, 4))
        Spacer(Modifier.height(10.dp))
        Part(5) { SectionLabel("ARE YOU A STUDENT?") }
        Row(Modifier.arrives(clock, 6), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf("Yes" to true, "No" to false).forEach { (label, value) ->
                Answer(label, chosen = about.student == value, Modifier.weight(1f)) {
                    focus.clearFocus()
                    onChange(about.copy(student = value))
                }
            }
        }
        Fine("Yes adds a semester view to your report.", Modifier.arrives(clock, 7))
        Reveal(about.student == true) {
            Column {
                Spacer(Modifier.height(10.dp))
                SectionLabel("WHEN DOES YOUR SEMESTER RUN?")
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    DateBox("Starts", about.start, Modifier.weight(1f)) { picking = DateField.START }
                    DateBox("Ends", about.end, Modifier.weight(1f)) { picking = DateField.END }
                }
                Fine(
                    if (about.datesWrong) "It has to end after it starts. Change one of the dates." else "Leave them empty if you don’t know yet.",
                )
            }
        }
    }

    picking?.let { field ->
        DayPicker(
            title = if (field == DateField.START) "When does it start?" else "When does it end?",
            start = if (field == DateField.START) about.start else about.end,
            onPick = { onChange(if (field == DateField.START) about.copy(start = it) else about.copy(end = it)) },
            onDismiss = { picking = null },
        )
    }
}

@Composable
private fun NameBox(name: String, onChange: (String) -> Unit) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = name,
        onValueChange = { onChange(it.take(NAME_LIMIT)) },
        singleLine = true,
        placeholder = { Text("Type your name", style = SetupType.sub, color = TextMuted) },
        textStyle = SetupType.strong.copy(fontSize = 18.sp),
        shape = RoundedCornerShape(16.dp),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
        colors = fieldColors(),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun Answer(label: String, chosen: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Row(
        modifier
            .clip(shape)
            .background(Surface)
            .border(if (chosen) 1.5.dp else 1.dp, if (chosen) Accent else Border, shape)
            .selectable(selected = chosen, role = Role.RadioButton, onClick = onClick)
            .padding(start = 16.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = SetupType.strong, color = TextPrimary, modifier = Modifier.weight(1f))
        TickBox(chosen)
    }
}

@Composable
private fun DateBox(label: String, date: LocalDate?, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier
            .clip(shape)
            .background(Surface)
            .border(1.dp, Border, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
    ) {
        Text(label, style = SetupType.detail, color = TextMuted)
        Text(date?.format(DATE) ?: "Pick a date", style = SetupType.strong, color = if (date == null) TextMuted else TextPrimary)
    }
}

private val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy")
