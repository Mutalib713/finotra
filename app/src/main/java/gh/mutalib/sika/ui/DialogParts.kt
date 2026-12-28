/*
 * The parts every question in the app is built from: the card it opens in, its buttons and its box.
 */
package gh.mutalib.sika.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.AccentContrast
import gh.mutalib.sika.ui.theme.Border
import gh.mutalib.sika.ui.theme.Danger
import gh.mutalib.sika.ui.theme.Surface
import gh.mutalib.sika.ui.theme.SurfaceRaised
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary

@Composable
internal fun DialogCard(
    onDismiss: () -> Unit,
    corner: Dp = 22.dp,
    inside: Dp = 19.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(corner)
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().clip(shape).background(SurfaceRaised).border(1.dp, Border, shape).padding(inside),
            content = content,
        )
    }
}

/**
 * A question with two answers.
 *
 * ⚠ [text] says what happens and what survives, before anything does. "Are you sure?" answers none of
 * what someone worries about and leaves them to guess.
 */
@Composable
internal fun AskDialog(
    title: String,
    text: String,
    confirm: String,
    danger: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    DialogCard(onDismiss) {
        Text(title, style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
        Spacer(Modifier.height(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = TextMuted)
        Spacer(Modifier.height(18.dp))
        DialogButtons(confirm, danger = danger, onCancel = onDismiss, onConfirm = onConfirm)
    }
}

/** @param cancel what the left button says, when it does more than close. */
@Composable
internal fun DialogButtons(
    confirm: String,
    enabled: Boolean = true,
    danger: Boolean = false,
    cancel: String = "Cancel",
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        DialogButton(cancel, filled = false, modifier = Modifier.weight(1f), onClick = onCancel)
        DialogButton(confirm, filled = true, enabled = enabled, danger = danger, modifier = Modifier.weight(1f), onClick = onConfirm)
    }
}

/**
 * Never white on the accent — 1.49:1, invisible. docs/ui-guidelines.md.
 *
 * ⚠ **[danger] only for what cannot be undone.** Putting a category away is a switch, so it gets the
 * ordinary accent; colouring both red would teach the red to mean nothing. And a button that can't be
 * used yet is greyed, never one that looks available and ignores the tap.
 */
@Composable
internal fun DialogButton(
    label: String,
    filled: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    val fill = when {
        !enabled -> Border
        danger -> Danger
        else -> Accent
    }
    Box(
        modifier
            .clip(shape)
            .then(if (filled) Modifier.background(fill) else Modifier.border(1.dp, Border, shape))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.titleMedium,
            color = when {
                filled && enabled -> AccentContrast
                filled -> TextMuted
                else -> TextPrimary
            },
        )
    }
}

@Composable
internal fun DialogField(
    value: String,
    hint: String,
    onChange: (String) -> Unit,
    onDone: () -> Unit,
    prefix: String? = null,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    keyboard: KeyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        prefix = prefix?.let { { Text(it, style = MaterialTheme.typography.bodyMedium, color = TextMuted) } },
        placeholder = { Text(hint, style = MaterialTheme.typography.bodyMedium, color = TextMuted) },
        textStyle = style,
        shape = RoundedCornerShape(14.dp),
        keyboardOptions = keyboard,
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        colors = fieldColors(),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
internal fun fieldColors(accent: Color = Accent, resting: Color = Border) = OutlinedTextFieldDefaults.colors(
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary,
    focusedBorderColor = accent,
    unfocusedBorderColor = resting,
    focusedContainerColor = Surface,
    unfocusedContainerColor = Surface,
    cursorColor = accent,
)

/**
 * Deleting something typed by hand.
 *
 * @param onDelete null when it can't be deleted; [text] then says why, instead of a button that does
 *   nothing.
 */
@Composable
internal fun DeleteQuestion(title: String, text: String, onDelete: (() -> Unit)?, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceRaised,
        title = { Text(title, color = TextPrimary) },
        text = { Text(text, color = TextMuted) },
        confirmButton = {
            if (onDelete == null) WordButton("OK", Accent, onClick = onDismiss)
            else WordButton("Delete", Danger) { onDismiss(); onDelete() }
        },
        dismissButton = if (onDelete == null) null else ({ WordButton("Keep it", TextMuted, onClick = onDismiss) }),
    )
}

/** The bare-word button Android's own dialogs use. */
@Composable
internal fun WordButton(label: String, color: Color, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled) {
        Text(label, style = MaterialTheme.typography.titleMedium, color = color)
    }
}
