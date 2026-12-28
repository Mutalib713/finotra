package gh.mutalib.sika.ui.settings

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import gh.mutalib.sika.parser.asPlainCedis
import gh.mutalib.sika.parser.parseMoney
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.data.CATEGORY_LIMIT
import gh.mutalib.sika.ui.AskDialog
import gh.mutalib.sika.ui.DialogButtons
import gh.mutalib.sika.ui.DialogCard
import gh.mutalib.sika.ui.DialogField
import gh.mutalib.sika.ui.agree
import gh.mutalib.sika.ui.count
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary

// The questions asked on the Categories screen: a new one, a limit, putting away and deleting.

/**
 * Sets, changes or removes one category's monthly limit (PLAN B1).
 *
 * ⚠ **Says what the limit does before asking for it**: two alerts a month, at 80% and 100%,
 * and nothing more. A limit that silently did something else — blocked a payment, nagged daily —
 * would be a different feature from the one he asked for, and Sika cannot stop a MoMo payment
 * anyway: it only reads the texts afterwards.
 */
@Composable
internal fun LimitDialog(row: CategoryRow, onSave: (Long?) -> Unit, onDismiss: () -> Unit) {
    val name = row.category.name
    val current = row.category.monthlyLimit
    var text by remember {
        mutableStateOf(current?.asPlainCedis().orEmpty())
    }
    // parseMoney is the SMS parser's own reader: "300", "300.5", "1,200.00". Anything else, or
    // zero, is not a limit and leaves Save greyed rather than storing a guess.
    val typed = parseMoney(text)?.takeIf { it > 0L }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun submit() {
        focus.clearFocus(force = true)
        keyboard?.hide()
        if (typed != null) onSave(typed)
    }
    DialogCard(onDismiss) {
        Text("Monthly limit for $name", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
        Spacer(Modifier.height(6.dp))
        Text(
            "Finotra tells you when $name reaches 80% of this in a month, and again at 100%. " +
                "It cannot stop a payment, only tell you.",
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
        )
        Spacer(Modifier.height(14.dp))
        DialogField(
            value = text,
            hint = "300.00",
            onChange = { text = it.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(12) },
            onDone = { submit() },
            prefix = "GHS ",
            keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        )
        Spacer(Modifier.height(16.dp))
        DialogButtons(
            confirm = "Save",
            enabled = typed != null && typed != current,
            // Removing is offered only where there is something to remove.
            cancel = if (current != null) "Remove" else "Cancel",
            onCancel = { if (current != null) onSave(null) else onDismiss() },
            onConfirm = { submit() },
        )
    }
}

/**
 * ⚠ **Names what is going, and says the one thing that is not obvious**: this is the only
 * action on the screen that cannot be undone. Everything else here is a switch.
 */
@Composable
internal fun DeleteDialog(rows: List<CategoryRow>, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val what = if (rows.firstOrNull()?.category?.forMoneyIn == true) count(rows.size, "label", "labels")
    else count(rows.size, "category", "categories")
    AskDialog(
        title = "Delete $what?",
        text = rows.joinToString(", ") { it.category.name } + ". " +
            agree(rows.size, "It goes", "They go") + " for good — this is the one " +
            "thing here you cannot undo. You can add the " +
            agree(rows.size, "name", "names") + " again later, but " +
            agree(rows.size, "it starts", "they start") + " empty.",
        confirm = "Delete",
        danger = true,
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}

@Composable
internal fun PutAwayDialog(row: CategoryRow, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AskDialog(
        title = "Put ${row.category.name} away?",
        text = if (row.uses == 0) {
            "It stops appearing when you label something. You can bring it back any time."
        } else {
            "It stops appearing when you label something. Its " +
                count(row.uses, "transaction") + " " +
                agree(row.uses, "keeps the label it already has", "keep the label they already have") +
                ", and the report still counts the money. You can bring it back any time."
        },
        confirm = "Put it away",
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}

@Composable
internal fun AddCategoryDialog(onAdd: (String) -> Unit, onDismiss: () -> Unit, moneyIn: Boolean = false) {
    var name by remember { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun submit() {
        focus.clearFocus(force = true)
        keyboard?.hide()
        if (name.isNotBlank()) onAdd(name)
    }
    DialogCard(onDismiss) {
        Text(
            if (moneyIn) "New money-in label" else "New category",
            style = MaterialTheme.typography.headlineSmall,
            color = TextPrimary,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            if (moneyIn) "A name for where money comes from, and that is all."
            else "A name, and that is all. Every category is drawn in the same palette.",
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
        )
        Spacer(Modifier.height(14.dp))
        DialogField(
            value = name,
            hint = if (moneyIn) "Scholarship" else "Barber",
            onChange = { name = it.take(CATEGORY_LIMIT) },
            onDone = { submit() },
        )
        Spacer(Modifier.height(16.dp))
        DialogButtons("Add it", enabled = name.isNotBlank(), onCancel = onDismiss, onConfirm = { submit() })
    }
}
