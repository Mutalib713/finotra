package gh.mutalib.sika.ui.accounts

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.accounts.FindAccounts
import gh.mutalib.sika.accounts.FindFlow.Said
import gh.mutalib.sika.ledger.SenderAccount
import gh.mutalib.sika.ledger.SenderAccounts
import gh.mutalib.sika.ui.onboarding.QuietButton
import gh.mutalib.sika.ui.theme.TextMuted

private fun together(of: SenderAccounts) = if (of.accounts.size == 2) "both" else "all of them"

/** Settings › Your accounts, with one of a sender's several accounts tapped: its name, and whether it is read. */
@Composable
internal fun OneOfSeveralSheet(
    of: SenderAccounts,
    account: SenderAccount,
    reading: Boolean,
    onName: (String) -> Unit,
    onReading: (Boolean) -> Unit,
    onOne: () -> Unit,
) {
    IdentifySheet(
        address = account.plainName,
        note = listOfNotNull(account.sim, "From ${of.address}", transactions(account.transactions)).joinToString(" · "),
        start = Said(FindAccounts.Kind.OTHER, account.name.takeIf { account.named }),
        askKind = false,
        button = if (reading) "Save" else "Start reading it",
        onSave = { said ->
            onName(said.name.orEmpty())
            if (!reading) onReading(true)
        },
    ) {
        Spacer(Modifier.height(4.dp))
        if (reading) QuietButton(if (account.tied) "Stop reading ${together(of)}" else "Stop reading it") { onReading(false) }
        if (of.accounts.size == 2) QuietButton("It’s one account", onOne)
        Text(
            when {
                !reading && account.tied -> "New texts from ${of.address} are ignored."
                !reading -> "Its new texts are ignored. What is already in your ledger stays, and still counts."
                account.tied -> "They come in on the same SIM, so Finotra can only stop reading ${together(of)}. " +
                    "What is already in your ledger stays, and still counts."
                else -> "If you stop, new texts on this SIM are ignored. What is already in your ledger stays, and still counts."
            },
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
        )
    }
}
