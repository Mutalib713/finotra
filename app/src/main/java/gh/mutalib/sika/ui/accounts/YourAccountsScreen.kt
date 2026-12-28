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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.accounts.FindAccounts
import gh.mutalib.sika.accounts.FindFlow
import gh.mutalib.sika.accounts.FindFlow.Said
import gh.mutalib.sika.data.LineEntity
import gh.mutalib.sika.data.SenderEntity
import gh.mutalib.sika.ledger.SenderAccounts
import gh.mutalib.sika.parser.Wallet
import gh.mutalib.sika.ui.Aura
import gh.mutalib.sika.ui.SikaSheet
import gh.mutalib.sika.ui.onboarding.QuietButton
import gh.mutalib.sika.ui.settings.Chevron
import gh.mutalib.sika.ui.settings.Footnote
import gh.mutalib.sika.ui.settings.RowDivider
import gh.mutalib.sika.ui.settings.SectionLabel
import gh.mutalib.sika.ui.settings.SettingsCard
import gh.mutalib.sika.ui.settings.SubScreenHeader
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary

/**
 * Settings › Your accounts (PLAN W2-7): whose texts Sika reads. The built-in ones, the ones he
 * added, and the ones he left out — so a sender he unticked is never lost, only off. Any of them
 * can be renamed or switched off, the built-in ones too (since 2026-12-23).
 *
 * ⚠ Turning one off stops NEW texts. Its transactions stay in the ledger and in every total, and
 * the screen says so: quietly removing months of spending would be the worse surprise.
 */
@Composable
fun YourAccountsScreen(
    accounts: YourAccounts,
    /** PLAN A2: the senders with several accounts, or that he said have only one. */
    senders: List<SenderAccounts>,
    lines: LinesViewModel,
    animated: Boolean,
    onBack: () -> Unit,
    onDiscover: () -> Unit,
    onDescribe: (SenderEntity, Said) -> Unit,
    onReading: (SenderEntity, Boolean, Said?) -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by rememberSaveable { mutableStateOf<String?>(null) }

    Box(modifier.fillMaxSize()) {
        Aura(animated = animated)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 50.dp, bottom = 150.dp),
        ) {
            item {
                SubScreenHeader("Your accounts", onBack)
                Spacer(Modifier.height(10.dp))
                Text(
                    "Finotra reads texts from these senders and no others.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMuted,
                )
            }
            if (accounts.builtIn.isNotEmpty()) {
                item {
                    SectionLabel("BUILT IN")
                    SenderCard(accounts.builtIn, senders) { open = it }
                    Footnote("Tap one to rename it or stop reading it.")
                }
            }
            if (accounts.added.isNotEmpty()) {
                item {
                    SectionLabel("ADDED BY YOU")
                    SenderCard(accounts.added, senders) { open = it }
                    Footnote("Tap one to rename it or stop reading it.")
                }
            }
            if (accounts.notRead.isNotEmpty()) {
                item {
                    SectionLabel("NOT READ")
                    SenderCard(accounts.notRead, senders) { open = it }
                    Footnote("You left these out. Tap one to start reading it.")
                }
            }
            item {
                Spacer(Modifier.height(22.dp))
                DiscoverButton(onDiscover)
            }
        }
    }

    val line = open?.let { key -> (accounts.builtIn + accounts.added + accounts.notRead).firstOrNull { it.key == key } }
    val of = line?.let { senders.firstOrNull { s -> LineEntity.senderKeyOf(s.chain) == it.sender.key } }
    val account = of?.accounts?.firstOrNull { it.line == line.line }
    if (line != null && of != null && account != null && of.several) {
        SikaSheet(onDismiss = { open = null }) {
            OneOfSeveralSheet(
                of, account, reading = line.sender.ticked,
                onName = { lines.name(of.chain, mapOf(account.line to it)); open = null },
                onReading = { lines.setReading(of.chain, account.line, it); open = null },
                onOne = { lines.join(of.chain); open = null },
            )
        }
    } else if (line != null) {
        val sender = line.sender
        SikaSheet(onDismiss = { open = null }) {
            val kind = kindOf(sender)
            val builtIn = Wallet.forSender(sender.address)
            IdentifySheet(
                address = builtIn?.title ?: sender.address,
                note = transactions(line.transactions),
                start = if (kind != null || sender.displayName != null) Said(kind ?: FindAccounts.Kind.OTHER, sender.displayName) else null,
                askKind = builtIn == null,
                button = if (sender.ticked) "Save" else "Start reading it",
                onSave = { said ->
                    if (sender.ticked) onDescribe(sender, said) else onReading(sender, true, said)
                    open = null
                },
            ) {
                if (of?.joined == true) QuietButton("It’s really two accounts") { lines.split(of.chain); open = null }
                if (sender.ticked) {
                    Spacer(Modifier.height(4.dp))
                    QuietButton("Stop reading it") { onReading(sender, false, null); open = null }
                    Text(
                        "New texts from it will be ignored." + when (line.transactions) {
                            0 -> ""
                            1 -> " 1 transaction already in your ledger will stay, and still counts."
                            else -> " ${line.transactions} transactions already in your ledger will stay, and still count."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                    )
                }
            }
        }
    }
}

@Composable
private fun SenderCard(lines: List<AccountLine>, senders: List<SenderAccounts>, onOpen: (String) -> Unit) {
    SettingsCard {
        lines.forEachIndexed { i, line ->
            if (i > 0) RowDivider()
            val s = line.sender
            val account = line.line?.let { at ->
                senders.firstOrNull { it.several && LineEntity.senderKeyOf(it.chain) == s.key }?.accounts?.firstOrNull { it.line == at }
            }
            val name = account?.name ?: nameOf(s)
            Line(
                name = name,
                sub = listOfNotNull(
                    account?.sim,
                    "From ${s.address}".takeIf { name != s.address },
                    kindOf(s).takeIf { Wallet.forSender(s.address) == null }?.let(FindFlow::title),
                    transactions(line.transactions),
                ).joinToString(" · "),
                onClick = { onOpen(line.key) },
            ) { Chevron() }
        }
    }
}

/** What an account is: known for a built-in one, else what he said, else null. */
private fun kindOf(sender: SenderEntity): FindAccounts.Kind? = when (Wallet.forSender(sender.address)?.isBank) {
    true -> FindAccounts.Kind.BANK
    false -> FindAccounts.Kind.MOBILE_MONEY
    null -> FindAccounts.Kind.entries.firstOrNull { it.name == sender.kind }
}

@Composable
private fun Line(name: String, sub: String, onClick: () -> Unit, trailing: @Composable () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleMedium, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Text(sub, style = MaterialTheme.typography.bodySmall, color = TextMuted)
        }
        Spacer(Modifier.width(12.dp))
        trailing()
    }
}

internal fun transactions(n: Int): String = when (n) {
    0 -> "No transactions"
    1 -> "1 transaction"
    else -> "$n transactions"
}
