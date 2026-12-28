package gh.mutalib.sika.ui.accounts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R
import gh.mutalib.sika.ledger.SenderAccounts
import gh.mutalib.sika.ui.home.ACCRA
import gh.mutalib.sika.ui.onboarding.IconTile
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.AccentContrast
import gh.mutalib.sika.ui.theme.Border
import gh.mutalib.sika.ui.theme.Surface
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import java.time.LocalDate

/**
 * On Home until he answers it (PLAN A2-4): Finotra has split a sender's texts in two accounts, or asks whether it
 * should. It says so once, because the figures above it now count two accounts where there was one. What it says is
 * in [SeveralAccountsWords].
 */
@Composable
internal fun SeveralAccountsCard(of: SenderAccounts, onOne: () -> Unit, onSeveral: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    val words = SeveralAccountsWords.of(of, LocalDate.now(ACCRA))
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Surface).border(1.dp, Border, shape).padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            IconTile(R.drawable.ic_sim, size = 36.dp, glyph = 18.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(words.title, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Spacer(Modifier.height(3.dp))
                Text(words.why, style = MaterialTheme.typography.bodySmall, color = TextMuted)
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // With three or more, "one account" could mean several things, so the sheet asks instead.
            if (of.accounts.size < 3) CardButton(words.one, filled = false, Modifier.weight(1f), onOne)
            CardButton(words.several, filled = true, Modifier.weight(1f), onSeveral)
        }
    }
}

@Composable
private fun CardButton(label: String, filled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier
            .clip(shape)
            .then(if (filled) Modifier.background(Accent) else Modifier.border(1.dp, Border, shape))
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp, horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium, color = if (filled) AccentContrast else TextPrimary, maxLines = 1)
    }
}
