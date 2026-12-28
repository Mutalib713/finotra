package gh.mutalib.sika.ui.accounts

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R
import gh.mutalib.sika.accounts.FindAccounts.Found
import gh.mutalib.sika.accounts.FindAccounts.Kind
import gh.mutalib.sika.accounts.FindFlow
import gh.mutalib.sika.data.NAME_LIMIT
import gh.mutalib.sika.ui.CloseKeyboardWith
import gh.mutalib.sika.ui.Field
import gh.mutalib.sika.ui.SaveButton
import gh.mutalib.sika.ui.TextBox
import gh.mutalib.sika.ui.debts.NameField
import gh.mutalib.sika.ui.settings.Footnote
import gh.mutalib.sika.ui.settings.RowDivider
import gh.mutalib.sika.ui.settings.SettingsCard
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.LabelStyle
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import gh.mutalib.sika.ui.theme.Warn

// "Add an account": the form for a sender the scan did not suggest.

/** Add one by hand: the kind, his name for it, its last digits if he wants them, and its sender. */
@Composable
internal fun ManualForm(state: FindState, onSave: (Found, Kind, String) -> Unit) {
    val report = state.report ?: return
    val candidates = FindFlow.candidates(report)
    var kind by rememberSaveable { mutableStateOf<Kind?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    var digits by rememberSaveable { mutableStateOf("") }
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    var filter by rememberSaveable { mutableStateOf("") }
    CloseKeyboardWith(0L)
    val sender = candidates.firstOrNull { it.key == picked }

    if (candidates.isEmpty()) {
        Text(
            "There is no other sender on this phone to add. An account needs at least one text from its " +
                "bank or wallet first.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextMuted,
        )
        return
    }

    Text("WHAT KIND IS IT?", style = LabelStyle, color = TextMuted)
    Spacer(Modifier.height(9.dp))
    KindChips(kind) { kind = it }
    Spacer(Modifier.height(16.dp))
    Text("NAME", style = LabelStyle, color = TextMuted)
    Spacer(Modifier.height(7.dp))
    NameField(name, "What you call it") { name = it }
    Spacer(Modifier.height(16.dp))
    Text("LAST DIGITS, OPTIONAL", style = LabelStyle, color = TextMuted)
    Spacer(Modifier.height(7.dp))
    TextField(digits, "3 or 4 digits of the account number", KeyboardType.Number) { typed -> digits = typed.filter { it.isDigit() }.take(4) }
    Spacer(Modifier.height(16.dp))
    Text("WHO SENDS ITS TEXTS?", style = LabelStyle, color = TextMuted)
    Spacer(Modifier.height(7.dp))
    if (candidates.size > SHORT_LIST) {
        TextField(filter, "Search senders", KeyboardType.Text) { filter = it }
        Spacer(Modifier.height(9.dp))
    }
    val matching = candidates.filter { filter.isBlank() || it.address.contains(filter.trim(), ignoreCase = true) }
    // The picked one always stays on the list, whatever is typed in the search.
    val listed = (listOfNotNull(sender) + matching.filter { it != sender }).take(SHORT_LIST)
    SettingsCard {
        listed.forEachIndexed { i, found ->
            if (i > 0) RowDivider()
            Row(
                Modifier
                    .fillMaxWidth()
                    .toggleable(value = found.key == picked, role = Role.RadioButton) { picked = found.key }
                    .padding(vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(found.address, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Text(FindFlow.counts(found), style = MaterialTheme.typography.bodySmall, color = TextMuted)
                }
                if (found.key == picked) {
                    Icon(painterResource(R.drawable.ic_check), "Picked", tint = Accent, modifier = Modifier.size(19.dp))
                }
            }
        }
        if (listed.isEmpty()) {
            Text(
                "No sender by that name on this phone.",
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
                modifier = Modifier.padding(vertical = 14.dp),
            )
        }
    }
    val hidden = matching.count { it != sender } - listed.count { it != sender }
    if (hidden > 0) Footnote("$hidden more. Search to find one.")
    if (sender != null && sender.possible == 0) {
        Spacer(Modifier.height(10.dp))
        Text(
            "None of its texts look like money, so Finotra may find nothing to read.",
            style = MaterialTheme.typography.bodySmall,
            color = Warn,
        )
    }
    Spacer(Modifier.height(18.dp))
    val problem = FindFlow.manualProblem(kind, name, digits, sender)
    SaveButton(ready = problem == null, label = problem ?: "Add this account") {
        val k = kind
        if (k != null && sender != null) onSave(sender, k, FindFlow.manualName(name, digits))
    }
    Footnote(
        "Finotra reads its texts by itself from then on. An account that sends no texts can't be added yet: " +
            "only Physical cash is kept by hand.",
    )
}

@Composable
private fun TextField(value: String, hint: String, type: KeyboardType, onChange: (String) -> Unit) {
    Field(filled = value.isNotEmpty()) {
        TextBox(value, hint, { onChange(it.take(NAME_LIMIT)) }, KeyboardOptions(keyboardType = type, imeAction = ImeAction.Done))
    }
}

/** How many senders the hand form lists before it offers a search. */
private const val SHORT_LIST = 8
