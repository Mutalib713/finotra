package gh.mutalib.sika.ui.accounts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R
import gh.mutalib.sika.accounts.ReadingRules
import gh.mutalib.sika.data.TemplateEntity
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.ui.AskDialog
import gh.mutalib.sika.ui.Aura
import gh.mutalib.sika.ui.home.ACCRA
import gh.mutalib.sika.ui.settings.CircleButton
import gh.mutalib.sika.ui.settings.Footnote
import gh.mutalib.sika.ui.settings.SettingsCard
import gh.mutalib.sika.ui.settings.SettingsSwitch
import gh.mutalib.sika.ui.settings.SubScreenHeader
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import java.time.Instant
import java.time.format.DateTimeFormatter

/**
 * Settings › Reading rules (PLAN W2-8): the wordings he taught Sika on "Fix this reading", each
 * with a switch and a delete. ⚠ Not "Automatic labels": those pick a category for a shop, these
 * decide how a sender's text is read.
 */
@Composable
fun ReadingRulesScreen(
    rules: List<ReadingRules.Line>,
    busy: Boolean,
    animated: Boolean,
    onBack: () -> Unit,
    onEnabled: (TemplateEntity, Boolean) -> Unit,
    onDelete: (TemplateEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    var deleting by rememberSaveable { mutableStateOf<Long?>(null) }
    Box(modifier.fillMaxSize()) {
        Aura(animated = animated)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 50.dp, bottom = 150.dp),
        ) {
            item {
                SubScreenHeader("Reading rules", onBack)
                Spacer(Modifier.height(10.dp))
                Text(
                    if (rules.isEmpty()) {
                        "None yet. When Finotra misreads a text from a sender you added, open the transaction and " +
                            "tap \"Fix this reading\". The wording it learns is listed here."
                    } else {
                        "How Finotra reads a wording you corrected. Each rule is used for its own sender only."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMuted,
                )
                Spacer(Modifier.height(14.dp))
            }
            items(rules, key = { it.rule.id }) { line ->
                RuleCard(line, busy, onEnabled = { onEnabled(line.rule, it) }, onDelete = { deleting = line.rule.id })
                Spacer(Modifier.height(11.dp))
            }
            if (rules.isNotEmpty()) {
                item { Footnote("Switching a rule off reads that sender's texts again without it. Labels and notes stay.") }
            }
        }
    }

    val line = deleting?.let { id -> rules.firstOrNull { it.rule.id == id } }
    if (line != null) {
        AskDialog(
            title = "Delete this rule?",
            text = when (line.texts) {
                0 -> "It isn't reading any texts now, so no transactions change."
                1 -> "The 1 transaction it read stays in your ledger, with its label and note. Finotra reads " +
                    "the text again by itself, so the figures may change back."
                else -> "The ${line.texts} transactions it read stay in your ledger, with their labels and " +
                    "notes. Finotra reads the texts again by itself, so the figures may change back."
            } + " To get the rule back you'd have to fix a reading again.",
            confirm = "Delete",
            danger = true,
            onConfirm = {
                onDelete(line.rule)
                deleting = null
            },
            onDismiss = { deleting = null },
        )
    }
}

@Composable
private fun RuleCard(line: ReadingRules.Line, busy: Boolean, onEnabled: (Boolean) -> Unit, onDelete: () -> Unit) {
    val rule = line.rule
    SettingsCard {
        Column(Modifier.fillMaxWidth().padding(vertical = 13.dp)) {
            Row(
                Modifier.clickable(enabled = !busy) { onEnabled(!rule.enabled) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(line.sender, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        (if (rule.direction == Direction.IN) "Money in" else "Money out") +
                            " · learned " + LEARNED.format(Instant.ofEpochMilli(rule.createdAt).atZone(ACCRA)),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                    )
                }
                SettingsSwitch(rule.enabled, enabled = !busy) { onEnabled(it) }
            }
            Spacer(Modifier.height(9.dp))
            Text("\"${line.wording}\"", style = MaterialTheme.typography.bodyMedium, color = TextMuted)
            Spacer(Modifier.height(5.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when {
                        !rule.enabled -> "Off, so not used"
                        line.texts == 1 -> "Reads 1 of your texts"
                        else -> "Reads ${line.texts} of your texts"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                CircleButton(
                    icon = R.drawable.ic_trash,
                    description = "Delete this rule for ${line.sender}",
                    tint = TextMuted,
                    onClick = { if (!busy) onDelete() },
                )
            }
        }
    }
}

private val LEARNED = DateTimeFormatter.ofPattern("d MMM yyyy")
