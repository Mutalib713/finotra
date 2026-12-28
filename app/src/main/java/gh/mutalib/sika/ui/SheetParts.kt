package gh.mutalib.sika.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R
import gh.mutalib.sika.data.NOTE_LIMIT
import gh.mutalib.sika.ledger.CashEntries
import gh.mutalib.sika.ui.glass
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.AccentContrast
import gh.mutalib.sika.ui.theme.Border
import gh.mutalib.sika.ui.theme.CellMoneyStyle
import gh.mutalib.sika.ui.theme.LabelStyle
import gh.mutalib.sika.ui.theme.Surface
import gh.mutalib.sika.ui.theme.SurfaceRaised
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextOnGlass
import gh.mutalib.sika.ui.theme.TextPrimary

// The parts every bottom sheet is built from: the sheet itself, its boxes, chips and Save button.

/**
 * Closes the keyboard with the sheet.
 *
 * ⚠ It does not leave on its own. Dismissing the sheet removes the box from the screen without ever
 * telling the keyboard, which then sits over whatever comes next. Both calls are needed: clearing
 * focus tells Compose the box is done, hide() tells the system window to go away.
 */
@Composable
internal fun CloseKeyboardWith(key: Long) {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    DisposableEffect(key) {
        onDispose {
            focus.clearFocus(force = true)
            keyboard?.hide()
        }
    }
}

@Composable
internal fun SheetColumn(modifier: Modifier, content: @Composable () -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp))
            .background(SurfaceRaised)
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp)
            .padding(top = 10.dp, bottom = 22.dp),
    ) {
        Box(
            Modifier
                .align(Alignment.CenterHorizontally)
                .width(38.dp)
                .height(4.dp)
                .clip(CircleShape)
                .background(TextMuted.copy(alpha = 0.45f)),
        )
        Spacer(Modifier.height(16.dp))
        content()
    }
}

@Composable
internal fun Field(filled: Boolean, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Surface)
            .border(1.dp, if (filled) Accent else Border, RoundedCornerShape(14.dp))
            .padding(horizontal = 13.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
internal fun AmountField(value: String, allowMinus: Boolean = false, onChange: (String) -> Unit) {
    Field(filled = value.isNotEmpty()) {
        Text("GHS", style = LabelStyle, color = TextMuted)
        Spacer(Modifier.width(8.dp))
        BasicTextField(
            value = value,
            // Digits, one point and commas; CashEntries.amountOf decides what it means.
            onValueChange = { typed -> onChange(typed.filter { it.isDigit() || it == '.' || it == ',' || (allowMinus && it == '-') }.take(12)) },
            singleLine = true,
            textStyle = CellMoneyStyle.copy(color = TextPrimary),
            cursorBrush = SolidColor(Accent),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
            modifier = Modifier.weight(1f),
            decorationBox = { inner ->
                if (value.isEmpty()) Text("0.00", style = CellMoneyStyle, color = TextMuted)
                inner()
            },
        )
    }
}

@Composable
internal fun SaveButton(ready: Boolean, label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(if (ready) Accent else Border)
            .clickable(enabled = ready, onClick = onClick)
            .padding(vertical = 15.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Grey Save says why in words, never just by being grey.
        Text(label, style = MaterialTheme.typography.titleMedium, color = if (ready) AccentContrast else TextMuted)
    }
}

/** A selected chip carries dark text on the accent, never white: that measures 1.49:1 (docs/ui-guidelines.md). */
@Composable
internal fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(19.dp))
            .then(if (selected) Modifier.background(Accent) else Modifier.glass(corner = 19.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium, color = if (selected) AccentContrast else TextOnGlass)
    }
}

@Composable
internal fun IconChip(icon: Int, label: String, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(19.dp))
            .glass(corner = 19.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = TextOnGlass, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.titleMedium, color = TextOnGlass)
    }
}

/** One line of typing, for inside a [Field]. */
@Composable
internal fun RowScope.TextBox(
    value: String,
    hint: String,
    onChange: (String) -> Unit,
    keyboard: KeyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
    actions: KeyboardActions = KeyboardActions.Default,
) {
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = TextPrimary),
        cursorBrush = SolidColor(Accent),
        keyboardOptions = keyboard,
        keyboardActions = actions,
        modifier = Modifier.weight(1f),
        decorationBox = { inner ->
            if (value.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyMedium, color = TextMuted)
            inner()
        },
    )
}

/**
 * A box for a few words of his own.
 *
 * ⚠ **It has to LOOK like a box.** The first one was a filled shape with grey placeholder text, and he
 * did not know it was typeable until he happened to tap it. The outline, the pencil and the label
 * above it are what say "you write here" before anything is touched.
 */
@Composable
internal fun NoteField(value: String, hint: String, counted: Boolean = false, onChange: (String) -> Unit) {
    val focus = LocalFocusManager.current
    Field(filled = value.isNotEmpty()) {
        Icon(
            painterResource(R.drawable.ic_pencil),
            contentDescription = null,
            tint = if (value.isEmpty()) TextMuted else Accent,
            modifier = Modifier.size(15.dp),
        )
        Spacer(Modifier.width(10.dp))
        TextBox(value, hint, { onChange(it.take(NOTE_LIMIT)) }, actions = KeyboardActions(onDone = { focus.clearFocus() }))
        if (counted && value.isNotEmpty()) {
            Text("${value.length}/$NOTE_LIMIT", style = MaterialTheme.typography.bodySmall, color = TextMuted)
        }
    }
}

/** ⚠ Said on the form itself, so it is read before the first entry, not discovered after the hundredth. */
@Composable
internal fun TypedNote(text: String) {
    Spacer(Modifier.height(14.dp))
    HorizontalDivider(color = Border)
    Spacer(Modifier.height(12.dp))
    Row(verticalAlignment = Alignment.Top) {
        TypedMark(Modifier.padding(top = 1.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = TextMuted)
    }
}

/** The small capitals over a box or a row of chips. */
@Composable
internal fun BoxLabel(text: String, gap: Dp = 7.dp) {
    Text(text, style = LabelStyle, color = TextMuted)
    Spacer(Modifier.height(gap))
}
