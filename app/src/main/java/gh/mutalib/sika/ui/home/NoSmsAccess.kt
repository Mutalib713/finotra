package gh.mutalib.sika.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary

/**
 * An empty Home when Sika may not read the texts.
 *
 * ⚠ **Not the same as finding nothing.** Home used to say it "looked through the inbox and found
 * nothing" here, which is untrue: it was never allowed to look (seen on the emulator, 2026-12-23).
 */
@Composable
internal fun NoSmsAccess(onAllow: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(top = 44.dp, bottom = 10.dp, start = 14.dp, end = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "Nothing here yet",
            style = MaterialTheme.typography.headlineSmall,
            color = TextPrimary,
            textAlign = TextAlign.Center,
        )
        Text(
            "SMS access is off, so Finotra can’t find your payments by itself. What you type below still counts.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 10.dp),
        )
        Text(
            "Turn on SMS access",
            style = MaterialTheme.typography.titleMedium,
            color = Accent,
            modifier = Modifier
                .padding(top = 6.dp)
                .clip(RoundedCornerShape(14.dp))
                .clickable(onClick = onAllow)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        )
    }
}
