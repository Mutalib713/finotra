package gh.mutalib.sika.ui.accounts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R
import gh.mutalib.sika.accounts.AccountScan
import gh.mutalib.sika.accounts.FindAccounts.Found
import gh.mutalib.sika.accounts.FindAccounts.Status
import gh.mutalib.sika.accounts.FindFlow
import gh.mutalib.sika.accounts.FindFlow.Said
import gh.mutalib.sika.ui.onboarding.PrimaryButton
import gh.mutalib.sika.ui.onboarding.QuietButton
import gh.mutalib.sika.ui.settings.Footnote
import gh.mutalib.sika.ui.settings.RowDivider
import gh.mutalib.sika.ui.settings.SectionLabel
import gh.mutalib.sika.ui.settings.SettingsCard
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.AccentContrast
import gh.mutalib.sika.ui.theme.Border
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary

// "Find my accounts" once the scan has started: its progress, the list it found, and what was added.

internal fun LazyListScope.scanning(progress: AccountScan.Progress, animated: Boolean, onStop: () -> Unit) {
    val at = when (progress) {
        AccountScan.Progress.Senders -> 0
        is AccountScan.Progress.Texts -> 1
        is AccountScan.Progress.Grouping -> 2
    }
    item {
        Spacer(Modifier.height(30.dp))
        SettingsCard {
            listOf(
                "Checking who sends texts" to null,
                "Finding money texts" to (progress as? AccountScan.Progress.Texts)?.let { "Sender ${it.done} of ${it.of}" },
                "Sorting what it found" to null,
            ).forEachIndexed { i, (title, sub) ->
                if (i > 0) RowDivider()
                Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                        when {
                            i < at -> Icon(painterResource(R.drawable.ic_check), "Done", tint = Accent, modifier = Modifier.size(17.dp))
                            i == at -> Spinner(animated)
                            else -> Box(Modifier.size(7.dp).clip(RoundedCornerShape(4.dp)).background(TextMuted.copy(alpha = 0.4f)))
                        }
                    }
                    Spacer(Modifier.width(13.dp))
                    Column {
                        Text(title, style = MaterialTheme.typography.titleMedium, color = if (i <= at) TextPrimary else TextMuted)
                        if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = TextMuted)
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        QuietButton("Stop", onStop)
    }
}

/** Still, for someone who has turned animations off. */
@Composable
private fun Spinner(animated: Boolean) {
    if (animated) {
        CircularProgressIndicator(Modifier.size(17.dp), color = Accent, strokeWidth = 2.dp, trackColor = Border)
    } else {
        CircularProgressIndicator(progress = { 0.35f }, modifier = Modifier.size(17.dp), color = Accent, strokeWidth = 2.dp, trackColor = Border)
    }
}

@Composable
internal fun Working(title: String, sub: String) {
    Column(Modifier.fillMaxWidth().padding(top = 70.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spinner(animated = true)
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
        Spacer(Modifier.height(6.dp))
        Text(sub, style = MaterialTheme.typography.bodyMedium, color = TextMuted)
    }
}

internal fun LazyListScope.results(
    state: FindState,
    onTick: (String, Boolean) -> Unit,
    onIdentify: (String) -> Unit,
    onSave: () -> Unit,
) {
    val report = state.report ?: return
    val rescan = FindFlow.isRescan(report)
    item {
        val n = FindFlow.shown(report).size
        Text(
            (if (rescan) "$n new since your last scan. " else "") +
                "Tick the ones Finotra should read. The counts are texts that look like money, not " +
                "confirmed payments.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextMuted,
        )
    }
    FindFlow.groups(report).forEach { group ->
        item(key = group.status) {
            GroupHeading(group.status)
            GroupCard(group.rows, state, onTick, onIdentify)
        }
    }
    item {
        val adding = FindFlow.toAdd(report, state.ticks).size
        Footnote(
            "Unticking a sender stops its new texts being read. Transactions already in your ledger stay.",
        )
        Spacer(Modifier.height(18.dp))
        PrimaryButton(if (adding == 0) "Done" else "Add selected accounts", onClick = onSave)
    }
}

/** Ready, Auto-read or Identify, and under it what that means. Setup's results screen uses it too. */
@Composable
internal fun GroupHeading(status: Status) {
    SectionLabel(FindFlow.title(status).uppercase())
    Text(
        FindFlow.note(status),
        style = MaterialTheme.typography.bodySmall,
        color = TextMuted,
        modifier = Modifier.padding(start = 4.dp, bottom = 9.dp),
    )
}

@Composable
private fun GroupCard(rows: List<Found>, state: FindState, onTick: (String, Boolean) -> Unit, onIdentify: (String) -> Unit) {
    SettingsCard {
        rows.forEachIndexed { i, found ->
            if (i > 0) RowDivider()
            val unknown = found.status == Status.IDENTIFY
            FoundRow(
                found = found,
                said = state.said[found.key],
                ticked = FindFlow.ticked(found, state.ticks),
                onTick = { on ->
                    // An Identify sender is asked about before it is first switched on.
                    if (on && unknown && state.said[found.key] == null) onIdentify(found.key) else onTick(found.key, on)
                },
                onOpen = if (unknown) ({ onIdentify(found.key) }) else null,
            )
        }
    }
}

@Composable
private fun FoundRow(found: Found, said: Said?, ticked: Boolean, onTick: (Boolean) -> Unit, onOpen: (() -> Unit)?) {
    val name = FindFlow.name(found, typed = null, said)
    Row(
        Modifier
            .fillMaxWidth()
            .then(
                if (onOpen != null) {
                    Modifier.clickable(onClickLabel = "Say what this sender is", onClick = onOpen)
                } else {
                    Modifier.toggleable(value = ticked, role = Role.Checkbox, onValueChange = onTick)
                },
            )
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleMedium, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Text(
                (if (name != found.address) "From ${found.address} · " else "") +
                    found.line?.simName?.let { "$it · " }.orEmpty() + FindFlow.counts(found),
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
            )
            when {
                said != null -> Text("You said: ${FindFlow.title(said.kind)}", style = MaterialTheme.typography.bodySmall, color = Accent)
                found.status == Status.IDENTIFY -> Text("Identify this sender", style = MaterialTheme.typography.bodySmall, color = Accent)
            }
        }
        Spacer(Modifier.width(12.dp))
        TickBox(ticked, onTick.takeIf { onOpen != null }, label = name)
    }
}

/**
 * A tick box in the app's own shapes. [onChange] null when the whole row is the switch; otherwise
 * [label] is what a screen reader says it ticks.
 */
@Composable
internal fun TickBox(on: Boolean, onChange: ((Boolean) -> Unit)? = null, label: String? = null) {
    Box(
        Modifier
            .then(
                if (onChange != null) {
                    Modifier.clip(RoundedCornerShape(12.dp))
                        .toggleable(value = on, role = Role.Checkbox, onValueChange = onChange)
                        .semantics { if (label != null) contentDescription = label }
                } else {
                    Modifier
                },
            )
            .padding(8.dp)
            .size(24.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (on) Accent else Color.Transparent)
            .border(1.5.dp, if (on) Accent else TextMuted, RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (on) Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = AccentContrast, modifier = Modifier.size(16.dp))
    }
}

internal fun LazyListScope.done(done: FindFlow.Done, onDone: () -> Unit) {
    item {
        Spacer(Modifier.height(26.dp))
        Text(
            when (done.added.size) {
                0 -> "Nothing added"
                1 -> "1 account added"
                else -> "${done.added.size} accounts added"
            },
            style = MaterialTheme.typography.headlineSmall,
            color = TextPrimary,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            when {
                done.readLater -> "Your choices are saved, but the texts couldn't be read just now. Finotra tries again " +
                    "the next time it opens."
                done.added.isEmpty() -> "You can switch a sender on later, in Settings under Your accounts."
                else -> "New texts are read as they arrive. Readings Finotra isn't sure of are marked Guessed: tap one to check it."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = TextMuted,
        )
        if (done.added.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            SettingsCard {
                done.added.forEachIndexed { i, a ->
                    if (i > 0) RowDivider()
                    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                        Text(a.name, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            if (done.readLater) {
                                "Not read yet"
                            } else {
                                (if (a.transactions == 1) "1 transaction" else "${a.transactions} transactions") + " in your ledger" +
                                    if (a.unread > 0) " · ${a.unread} text${if (a.unread == 1) "" else "s"} Finotra couldn't read" else ""
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(22.dp))
        PrimaryButton("Done", onClick = onDone)
    }
}
