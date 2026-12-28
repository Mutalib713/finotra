package gh.mutalib.sika.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R
import gh.mutalib.sika.data.LineBy
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.RowFacts
import gh.mutalib.sika.ledger.SenderAccounts
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import gh.mutalib.sika.ui.theme.Warn

/**
 * Which account a payment is on, when its sender has several (PLAN A2-5). A guess says it is one and shows the
 * accounts to pick from; anything Finotra worked out can still be changed, one tap further in.
 *
 * ⚠ Not when the SIM says: that is the network's own word, and changing one text would not change the SIM.
 */
@Composable
internal fun WhichAccount(row: TransactionEntity, of: SenderAccounts, onPick: (Int) -> Unit) {
    val guessed = row.lineBy == LineBy.GUESS
    val canChange = row.lineBy != LineBy.SIM
    var open by remember(row.id) { mutableStateOf(guessed) }
    Detail(
        "Account", RowFacts.account(row),
        colour = if (guessed) Warn else TextPrimary,
        onClick = if (canChange && !guessed) ({ open = !open }) else null,
    )
    if (!canChange || !(open || guessed)) {
        if (canChange) TextLink("Wrong account?") { open = true }
        return
    }
    Text(
        when {
            row.lineBy == LineBy.HIM -> "You chose this one."
            !guessed -> "Finotra matched its balance to this account."
            row.balanceAfter == null -> "This text doesn’t say which SIM it came to, and shows no balance."
            else -> "This text doesn’t say which SIM it came to, and its balance fits neither account for sure."
        } + if (guessed) " Pick the right one if you know it." else "",
        style = MaterialTheme.typography.bodySmall,
        color = TextMuted,
    )
    Spacer(Modifier.height(8.dp))
    Column(Modifier.fillMaxWidth()) {
        of.accounts.forEach { account ->
            val here = account.line == row.line
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (here) Accent.copy(alpha = 0.14f) else Color.Transparent)
                    .clickable { onPick(account.line) }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(account.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                if (here) Icon(painterResource(R.drawable.ic_check), "On this one", tint = Accent, modifier = Modifier.size(18.dp))
            }
        }
    }
    Spacer(Modifier.height(6.dp))
}
