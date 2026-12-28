package gh.mutalib.sika.ui.accounts

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.accounts.Corrections
import gh.mutalib.sika.accounts.FixForm
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.AccountChoice
import gh.mutalib.sika.ledger.Accounts
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.ui.SaveButton
import gh.mutalib.sika.ui.home.ACCRA
import gh.mutalib.sika.ui.onboarding.QuietButton
import gh.mutalib.sika.ui.settings.Footnote
import gh.mutalib.sika.ui.settings.RowDivider
import gh.mutalib.sika.ui.settings.SectionLabel
import gh.mutalib.sika.ui.settings.SettingsCard
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import gh.mutalib.sika.ui.theme.Warn
import java.time.Instant

// The second half of "Fix this reading": what the new rule would do to that sender's older texts.

@Composable
internal fun Check(
    row: TransactionEntity,
    form: FixForm,
    checked: Corrections.Checked,
    saving: Boolean,
    onSave: () -> Unit,
    onBack: () -> Unit,
) {
    val p = checked.preview
    val sender = Accounts.name(AccountChoice.of(row))
    Text(
        when {
            p.outOf <= 1 -> "This is the only text Finotra has from $sender so far."
            p.reads == p.outOf -> "Reads all ${p.outOf} texts from $sender"
            else -> "Reads ${p.reads} of ${p.outOf} texts from $sender"
        },
        style = MaterialTheme.typography.headlineSmall,
        color = TextPrimary,
    )
    Spacer(Modifier.height(7.dp))
    Text(
        when (p.changes) {
            0 -> if (form.unchanged(row)) "None of your transactions change. Finotra will keep reading this wording the same way."
            else "None of your transactions change."
            1 -> "1 transaction changes."
            else -> "${p.changes} transactions change."
        } + when (p.newlyRead) {
            0 -> ""
            1 -> if (p.changes == 1) " It is a text Finotra couldn't read before." else " 1 of them is a text Finotra couldn't read before."
            else -> " ${p.newlyRead} of them are texts Finotra couldn't read before."
        },
        style = MaterialTheme.typography.bodyMedium,
        color = TextMuted,
    )
    if (p.reads < p.outOf) {
        Spacer(Modifier.height(5.dp))
        Text(
            if (p.outOf - p.reads == 1) "The other 1 is worded differently, so it stays as it is."
            else "The other ${p.outOf - p.reads} are worded differently, so they stay as they are.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextMuted,
        )
    }
    // A name or fee he typed that the text never writes is the same on every text this rule reads.
    listOfNotNull(
        checked.spec.fixedWho?.takeIf { it.isNotBlank() }?.let { "\"$it\" isn't written in this text, so Finotra will put that name on every text this rule reads." },
        checked.spec.fixedFee?.takeIf { it > 0L }?.let { "The text doesn't write a fee, so Finotra will put ${it.asCedis()} on every text this rule reads." },
    ).forEach {
        Spacer(Modifier.height(9.dp))
        Text(it, style = MaterialTheme.typography.bodyMedium, color = Warn)
    }
    if (checked.examples.isNotEmpty()) {
        SectionLabel(if (p.changes > checked.examples.size) "NEWEST ${checked.examples.size} CHANGES" else "WHAT CHANGES")
        SettingsCard {
            checked.examples.forEachIndexed { i, e ->
                if (i > 0) RowDivider()
                ExampleRow(e)
            }
        }
    }
    Footnote("Finotra uses this for texts from $sender only. You can switch it off in Settings, under Reading rules.")
    Spacer(Modifier.height(18.dp))
    SaveButton(
        ready = !saving,
        label = if (saving) "Saving…" else when (p.changes) {
            0 -> "Save this rule"
            1 -> "Save and change 1"
            else -> "Save and change ${p.changes}"
        },
        onClick = onSave,
    )
    Spacer(Modifier.height(4.dp))
    if (!saving) QuietButton("Go back", onBack)
}

@Composable
private fun ExampleRow(e: Corrections.Example) {
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        Text(
            WHEN.format(Instant.ofEpochMilli(e.receivedAt).atZone(ACCRA)),
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
        )
        Spacer(Modifier.height(6.dp))
        SideLine("Now", e.before?.let { facts(it, e.after) } ?: "Not read", strong = false)
        Spacer(Modifier.height(4.dp))
        SideLine("After", facts(e.after, e.before), strong = true)
    }
}

@Composable
private fun SideLine(label: String, text: String, strong: Boolean) {
    Row {
        Text(label, style = MaterialTheme.typography.bodySmall, color = if (strong) Accent else TextMuted, modifier = Modifier.width(46.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = if (strong) TextPrimary else TextMuted, modifier = Modifier.weight(1f))
    }
}

/** The amount and name always; the fee and balance only where the two readings differ. */
private fun facts(s: Corrections.Side, other: Corrections.Side?): String = listOfNotNull(
    (if (s.direction == Direction.IN) "+" else "−") + s.amount.asCedis(),
    s.who.ifBlank { "no name" },
    "fee ${s.fee.asCedis()}".takeIf { s.fee != (other?.fee ?: 0L) },
    (s.balance?.let { "balance ${it.asCedis()}" } ?: "no balance").takeIf { other != null && s.balance != other.balance },
).joinToString(" · ")
