package gh.mutalib.sika.ui.accounts

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.today
import gh.mutalib.sika.ledger.RowFacts
import gh.mutalib.sika.ledger.SenderAccount
import gh.mutalib.sika.ledger.SenderAccounts
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.ui.CloseKeyboardWith
import gh.mutalib.sika.ui.SaveButton
import gh.mutalib.sika.ui.SheetColumn
import gh.mutalib.sika.ui.debts.NameField
import gh.mutalib.sika.ui.home.ACCRA
import gh.mutalib.sika.ui.onboarding.QuietButton
import gh.mutalib.sika.ui.theme.Border
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * "Name your accounts" (PLAN A2-4). The SIM, the balance and the last payment are what tell him which is which,
 * so each account shows all three above its name.
 */
@Composable
internal fun NameAccountsSheet(of: SenderAccounts, onSave: (Map<Int, String>) -> Unit, onOne: () -> Unit) {
    // Only what he typed: an account he didn't touch keeps the name it has.
    var typed by rememberSaveable(of.chain) { mutableStateOf(emptyMap<Int, String>()) }
    CloseKeyboardWith(0L)
    SheetColumn(Modifier.imePadding()) {
        Text("Name your accounts", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
        Spacer(Modifier.height(3.dp))
        Text(
            (if (of.accounts.size == 2) "Both" else "All") + " send you SMS as ${of.address}.",
            style = MaterialTheme.typography.bodyMedium, color = TextMuted,
        )
        Spacer(Modifier.height(16.dp))
        of.accounts.forEach { account ->
            NamedAccount(account, typed[account.line] ?: if (account.named) account.name else "") {
                typed = typed + (account.line to it)
            }
            Spacer(Modifier.height(11.dp))
        }
        Spacer(Modifier.height(5.dp))
        SaveButton(ready = true, label = "Save") { onSave(typed) }
        QuietButton(if (of.accounts.size == 2) "It’s one account" else "They’re all one account", onOne)
    }
}

@Composable
private fun NamedAccount(account: SenderAccount, name: String, onName: (String) -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(Modifier.fillMaxWidth().border(1.dp, Border, shape).padding(13.dp)) {
        Text(
            listOfNotNull(account.sim ?: account.plainName, account.balance?.asCedis()).joinToString(" · "),
            style = MaterialTheme.typography.titleMedium, color = TextPrimary,
        )
        Spacer(Modifier.height(2.dp))
        Text(account.last?.let(::lastPayment) ?: "No payments yet", style = MaterialTheme.typography.bodySmall, color = TextMuted)
        Spacer(Modifier.height(10.dp))
        NameField(name, account.plainName, onName)
    }
}

/** "Last: from Kofi Sample, GHS 60.00, Monday". */
private fun lastPayment(row: TransactionEntity): String =
    "Last: " + (if (row.direction == Direction.IN) "from " else "") + RowFacts.who(row) + ", " + row.amount.asCedis() + ", " + day(row)

private fun day(row: TransactionEntity): String {
    val date = Instant.ofEpochMilli(row.occurredAt).atZone(ACCRA).toLocalDate()
    val now: LocalDate = today(ACCRA)
    return when {
        date == now -> "today"
        date == now.minusDays(1) -> "yesterday"
        date.isAfter(now.minusDays(7)) -> WEEKDAY.format(date)
        else -> DATE.format(date)
    }
}

private val WEEKDAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE")
private val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy")
