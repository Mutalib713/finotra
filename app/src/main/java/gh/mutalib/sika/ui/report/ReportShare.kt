package gh.mutalib.sika.ui.report

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R
import gh.mutalib.sika.ui.DialogButtons
import gh.mutalib.sika.ui.DialogCard
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.Border
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary

// Sharing a report: the button, and the warning and choice of file before anything leaves the app.

/** "Share as a file" — opens the warning first, never the share sheet directly (R6). */
@Composable
internal fun ShareButton(onClick: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Accent.copy(alpha = 0.14f))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(R.drawable.ic_share),
            contentDescription = null,
            tint = Accent,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text("Share as a file", style = MaterialTheme.typography.titleMedium, color = Accent)
    }
}

/**
 * ⚠ **Said BEFORE the share sheet, every time** (R6, his rule): the file carries names and
 * amounts, and once it is sent Sika cannot call it back. A share sheet is two taps from
 * WhatsApp; the warning is the last moment it can still be a decision.
 */
@Composable
internal fun ShareWarning(
    label: String,
    count: Int,
    onShare: (ReportFormat) -> Unit,
    onDismiss: () -> Unit,
) {
    // PLAN K2. PDF first: most people sharing a report want to read it, not total it again.
    var format by remember { mutableStateOf(ReportFormat.PDF) }
    DialogCard(onDismiss, corner = 20.dp, inside = 17.dp) {
        Text("Share $label?", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
        Spacer(Modifier.height(7.dp))
        Text(
            "The file lists all ${if (count == 1) "1 transaction" else "$count transactions"}: " +
                "who you paid or got money from, the amounts, and your balance after each.",
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "Once you send it, it is out of Finotra's hands. Anyone who gets it can read it, " +
                "and Finotra cannot take it back.",
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
        )
        Spacer(Modifier.height(13.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FormatChoice("PDF", "To read or print", format == ReportFormat.PDF, Modifier.weight(1f)) {
                format = ReportFormat.PDF
            }
            FormatChoice("CSV", "For a spreadsheet", format == ReportFormat.CSV, Modifier.weight(1f)) {
                format = ReportFormat.CSV
            }
        }
        Spacer(Modifier.height(15.dp))
        DialogButtons("Share", onCancel = onDismiss, onConfirm = { onShare(format) })
    }
}

/** One of the two file kinds in the share warning (K2). Outlined when off, accent-edged when on. */
@Composable
private fun FormatChoice(
    title: String,
    sub: String,
    on: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .border(if (on) 2.dp else 1.dp, if (on) Accent else Border, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = if (on) Accent else TextPrimary)
        Text(sub, style = MaterialTheme.typography.bodySmall, color = TextMuted)
    }
}
