package gh.mutalib.sika.ui.debts

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.parser.asPlainCedis
import gh.mutalib.sika.data.NAME_LIMIT
import gh.mutalib.sika.ui.Chip
import gh.mutalib.sika.ui.Field
import gh.mutalib.sika.ui.TextBox

// The boxes both debt sheets use.

@Composable
internal fun NameField(value: String, hint: String, onChange: (String) -> Unit) {
    val focus = LocalFocusManager.current
    Field(filled = value.isNotEmpty()) {
        TextBox(
            value = value,
            hint = hint,
            onChange = { onChange(it.take(NAME_LIMIT)) },
            keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
            actions = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Next) }),
        )
    }
}

@Composable
internal fun Suggestions(names: List<String>, onPick: (String) -> Unit) {
    if (names.isEmpty()) return
    Spacer(Modifier.height(8.dp))
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        names.take(SUGGESTIONS).forEach { name -> Chip(name, selected = false) { onPick(name) } }
    }
}

/** Pesewas as he would type them: 4000 → "40", 4050 → "40.50". */
internal fun typed(pesewas: Long): String =
    if (pesewas % 100 == 0L) (pesewas / 100).toString() else pesewas.asPlainCedis()

private const val SUGGESTIONS = 6
