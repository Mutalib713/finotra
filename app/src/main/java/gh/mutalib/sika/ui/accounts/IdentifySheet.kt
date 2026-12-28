package gh.mutalib.sika.ui.accounts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.accounts.FindAccounts.Found
import gh.mutalib.sika.accounts.FindAccounts.Kind
import gh.mutalib.sika.accounts.FindFlow
import gh.mutalib.sika.accounts.FindFlow.Said
import gh.mutalib.sika.ui.Chip
import gh.mutalib.sika.ui.CloseKeyboardWith
import gh.mutalib.sika.ui.SaveButton
import gh.mutalib.sika.ui.SheetColumn
import gh.mutalib.sika.ui.SikaSheet
import gh.mutalib.sika.ui.debts.NameField
import gh.mutalib.sika.ui.theme.LabelStyle
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary

// The sheet that asks what a sender is, and the kind chips it shares with the hand form.

/**
 * "What sends these texts?" — for a sender Sika can't place (PLAN W2: Mobile money / Bank /
 * Payment app / Other, or a name), and for renaming one on "Your accounts".
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IdentifySheet(
    address: String,
    note: String?,
    start: Said?,
    button: String,
    onSave: (Said) -> Unit,
    modifier: Modifier = Modifier,
    /** False for a built-in account: what it is, is known, so only its name is asked. */
    askKind: Boolean = true,
    extra: @Composable () -> Unit = {},
) {
    var kind by rememberSaveable { mutableStateOf(start?.kind) }
    var name by rememberSaveable { mutableStateOf(start?.name.orEmpty()) }
    CloseKeyboardWith(0L)
    val said = if (askKind) FindFlow.said(kind, name) else start?.copy(name = name.trim().ifEmpty { null })
    SheetColumn(modifier.imePadding()) {
        Text(address, style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
        if (note != null) {
            Spacer(Modifier.height(3.dp))
            Text(note, style = MaterialTheme.typography.bodySmall, color = TextMuted)
        }
        Spacer(Modifier.height(18.dp))
        if (askKind) {
            Text("WHAT SENDS THESE TEXTS?", style = LabelStyle, color = TextMuted)
            Spacer(Modifier.height(9.dp))
            KindChips(kind) { kind = it }
            Spacer(Modifier.height(16.dp))
        }
        Text("NAME", style = LabelStyle, color = TextMuted)
        Spacer(Modifier.height(7.dp))
        NameField(name, "What you call it, optional") { name = it }
        Spacer(Modifier.height(18.dp))
        SaveButton(ready = said != null, label = if (said != null) button else "Pick one, or type a name") { said?.let(onSave) }
        extra()
    }
}

/** The same sheet over a scan's results: what is this sender? Saying so also ticks it. */
@Composable
internal fun IdentifyFound(found: Found, said: Said?, onSave: (Said) -> Unit, onDismiss: () -> Unit) {
    SikaSheet(onDismiss) {
        IdentifySheet(found.address, found.why, start = said, button = "Read this sender", onSave = onSave)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KindChips(kind: Kind?, onPick: (Kind) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Kind.entries.forEach { k -> Chip(FindFlow.title(k), selected = k == kind) { onPick(k) } }
    }
}
