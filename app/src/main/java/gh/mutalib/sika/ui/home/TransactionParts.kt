/*
 * The pieces of a payment's sheet, top to bottom. TransactionSheet decides which of them show.
 */
package gh.mutalib.sika.ui.home

import gh.mutalib.sika.ledger.MOVED_LABEL
import gh.mutalib.sika.ledger.unmovedNote
import gh.mutalib.sika.notify.GapAlert
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R
import gh.mutalib.sika.data.CategoryEntity
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.data.CATEGORY_LIMIT
import gh.mutalib.sika.ledger.RowFacts
import gh.mutalib.sika.ui.Chip
import gh.mutalib.sika.ui.TextBox
import gh.mutalib.sika.ui.glass
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.AccentContrast
import gh.mutalib.sika.ui.theme.CellMoneyStyle
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextOnGlass
import gh.mutalib.sika.ui.theme.TextPrimary
import gh.mutalib.sika.ui.theme.Warn
import java.time.Instant

/** How much, who, when, and what it was if that was ever written down. */
@Composable
internal fun PaymentHead(row: TransactionEntity) {
    val incoming = row.direction == Direction.IN
    Spacer(Modifier.height(2.dp))
    Text(
        (if (incoming) "+" else "−") + row.amount.asCedis(),
        style = CellMoneyStyle,
        color = if (incoming) Accent else TextPrimary,
    )
    Spacer(Modifier.height(5.dp))
    Text(
        RowFacts.who(row) + " · " + WHEN.format(Instant.ofEpochMilli(row.occurredAt).atZone(ACCRA)),
        style = MaterialTheme.typography.bodyMedium,
        color = TextMuted,
    )
    row.note?.takeIf { it.isNotBlank() }?.let { written ->
        Spacer(Modifier.height(4.dp))
        Text(written, style = MaterialTheme.typography.titleMedium, color = Accent)
    }
}

/**
 * PLAN W2-4: a bank debit whose balance didn't move. His decision, 2026-12-19: not counted, listed
 * greyed, one tap counts it if it was real. A counted one says so and can be put back.
 */
@Composable
internal fun UnmovedNote(row: TransactionEntity, onSwitch: () -> Unit) {
    Spacer(Modifier.height(14.dp))
    Text(
        if (row.countAnyway) "${row.wallet.short} said debited, but your balance didn't change. You chose to count it."
        else unmovedNote(row) + ", so Finotra isn't counting it as spending.",
        style = MaterialTheme.typography.bodyMedium,
        color = TextMuted,
    )
    TextLink(if (row.countAnyway) "Don't count it" else "Count it", onSwitch)
}

/** PLAN W2-5: money moved between his own wallets. */
@Composable
internal fun OwnMoveNote(row: TransactionEntity, onUndo: () -> Unit) {
    val feeCounts = row.direction == Direction.OUT && row.fee + (row.tax ?: 0L) > 0L
    Spacer(Modifier.height(14.dp))
    Chip(label = MOVED_LABEL, selected = true, onClick = {})
    Spacer(Modifier.height(6.dp))
    Text(
        "Not spending and not money in" + if (feeCounts) ". The fee still counts as spending." else ".",
        style = MaterialTheme.typography.bodySmall,
        color = TextMuted,
    )
    TextLink("Not a move", onUndo)
}

/** PLAN D1: lent, borrowed, paid back. */
@Composable
internal fun DebtChip(debtText: String?, incoming: Boolean, onClick: () -> Unit) {
    Spacer(Modifier.height(10.dp))
    Row(
        Modifier
            .clip(RoundedCornerShape(19.dp))
            .glass(corner = 19.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_people), contentDescription = null, tint = Accent, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            debtText?.let { "$it · Change" } ?: if (incoming) "They paid me back" else "I lent this",
            style = MaterialTheme.typography.titleMedium,
            color = Accent,
        )
    }
}

/**
 * ⚠ **Money coming in is not asked for a spending category** (Mutalib, 2026-09-02): Food, Transport and
 * Data are questions with no answer when nothing has been spent, and they left every payment received
 * in "still need a category" for good. A label on the screen only; nothing is written.
 */
@Composable
internal fun MoneyInNote() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Chip(label = "Money in", selected = true, onClick = {})
        Spacer(Modifier.width(10.dp))
        Text("Not spending, so it needs no category", style = MaterialTheme.typography.bodySmall, color = TextMuted)
    }
}

/** The categories, with a "+" at the end so one can be made at the moment it is needed. */
@Composable
internal fun CategoryChips(categories: List<CategoryEntity>, chosen: String?, onPick: (String) -> Unit, onAdd: (String) -> Unit) {
    var adding by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        categories.forEach { Chip(it.name, selected = chosen == it.name) { onPick(it.name) } }
        Box(
            Modifier.size(38.dp).clip(CircleShape).clickable { adding = true }.glass(corner = 19.dp),
            contentAlignment = Alignment.Center,
        ) { Text("+", style = MaterialTheme.typography.titleMedium, color = TextOnGlass) }
    }
    if (adding) {
        Spacer(Modifier.height(12.dp))
        NewCategoryField(name, onValue = { name = it }) {
            if (name.isNotBlank()) {
                onAdd(name)
                onPick(name.trim())
            }
            name = ""
            adding = false
        }
    }
}

@Composable
private fun NewCategoryField(value: String, onValue: (String) -> Unit, onDone: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().glass(corner = 16.dp).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextBox(value, "New category", { onValue(it.take(CATEGORY_LIMIT)) }, actions = KeyboardActions(onDone = { onDone() }))
        Text(
            "Add",
            style = MaterialTheme.typography.titleMedium,
            color = if (value.isBlank()) TextMuted else Accent,
            modifier = Modifier.clickable(enabled = value.isNotBlank(), onClick = onDone),
        )
    }
}

@Composable
internal fun AlwaysBox(name: String, ticked: Boolean, onTick: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onTick(!ticked) }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = ticked,
            onCheckedChange = onTick,
            colors = CheckboxDefaults.colors(
                checkedColor = Accent,
                checkmarkColor = AccentContrast,
                uncheckedColor = TextMuted,
            ),
        )
        Spacer(Modifier.width(4.dp))
        Text("Always label $name this way", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
    }
}

/**
 * Money that moved before this payment with no message to explain it, and the place to say what it was.
 *
 * ⚠ The same [GapAnswer] as the Home card, not a second copy. Once answered the card leaves Home, so
 * this is where the answer can still be changed.
 */
@Composable
internal fun GapSection(row: TransactionEntity, categories: List<String>, pastNotes: List<String>, onSave: (String?, String?) -> Unit) {
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(R.drawable.ic_warning), contentDescription = null, tint = Warn, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(9.dp))
        Text(
            // Says which way the balance moved, once the size is stored.
            row.gapAmount?.takeIf { it != 0L }?.let { GapAlert.headline(it) + " before this one" }
                ?: "This one doesn't add up against the balance before it",
            style = MaterialTheme.typography.bodySmall,
            color = Warn,
        )
    }
    GapAnswer(
        categories = gapCategoriesFor(row.gapAmount ?: 0L, categories),
        category = row.gapCategory,
        note = row.gapNote,
        pastNotes = pastNotes,
        onSave = onSave,
    )
}
