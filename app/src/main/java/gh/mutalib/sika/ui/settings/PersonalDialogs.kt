package gh.mutalib.sika.ui.settings

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.data.NAME_LIMIT
import gh.mutalib.sika.ui.DialogButtons
import gh.mutalib.sika.ui.DialogCard
import gh.mutalib.sika.ui.DialogField
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import java.time.format.DateTimeFormatter

private val LONG_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMMM yyyy")

/**
 * The way back into the two answers first run collected.
 *
 * ⚠ **Without these, a typo in a name is permanent** and a term entered in the wrong year can
 * never be corrected. An onboarding question with no editable home afterwards is a trap, and
 * Mutalib asked for the way back explicitly.
 */
@Composable
fun NameDialog(initial: String?, onSave: (String?) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(initial.orEmpty()) }
    fun save() = onSave(name.trim().takeIf { it.isNotEmpty() })
    DialogCard(onDismiss) {
        Text("Your name", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
        Spacer(Modifier.height(6.dp))
        Text(
            "For the greeting on Home, and to spot money you send to yourself.",
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
        )
        Spacer(Modifier.height(14.dp))
        DialogField(
            value = name,
            hint = "Your name",
            onChange = { name = it.take(NAME_LIMIT) },
            onDone = ::save,
            style = MaterialTheme.typography.titleMedium,
            keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "Leave it empty and the greeting just says the time of day.",
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
        )
        Spacer(Modifier.height(16.dp))
        DialogButtons("Save", onCancel = onDismiss, onConfirm = ::save)
    }
}
