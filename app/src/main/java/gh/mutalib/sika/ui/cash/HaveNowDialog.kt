package gh.mutalib.sika.ui.cash

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.ledger.CashBook
import gh.mutalib.sika.ledger.CashEntries
import gh.mutalib.sika.ui.AmountField
import gh.mutalib.sika.ui.WordButton
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.SurfaceRaised
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import gh.mutalib.sika.ui.theme.Warn

// The question "How much cash do you have now?".

/**
 * "How much cash do you have now?" — a number he can count, never "what did you start with?".
 * See [CashBook.startFor].
 */
@Composable
internal fun HaveNowDialog(hasStart: Boolean, onSet: (Long) -> Unit, onForget: () -> Unit, onDismiss: () -> Unit) {
    var typed by remember { mutableStateOf("") }
    val amount = CashEntries.countOf(typed)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceRaised,
        title = { Text("How much cash do you have now?", color = TextPrimary) },
        text = {
            Column {
                Text(
                    "Count the notes and coins on you. Cash left starts from this, then follows " +
                        "what you type. Your entries stay as they are.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMuted,
                )
                Spacer(Modifier.height(12.dp))
                AmountField(typed) { typed = it }
                if (typed.isNotEmpty() && amount == null) {
                    Spacer(Modifier.height(6.dp))
                    Text("That isn't an amount Finotra can read", style = MaterialTheme.typography.bodySmall, color = Warn)
                }
                if (hasStart) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Stop showing cash left",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Accent,
                        modifier = Modifier.clickable(onClick = onForget).padding(vertical = 6.dp),
                    )
                }
            }
        },
        confirmButton = {
            WordButton("Set", if (amount != null) Accent else TextMuted, enabled = amount != null) { amount?.let(onSet) }
        },
        dismissButton = { WordButton("Cancel", TextMuted, onClick = onDismiss) },
    )
}
