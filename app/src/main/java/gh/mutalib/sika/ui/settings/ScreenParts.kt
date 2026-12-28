package gh.mutalib.sika.ui.settings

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R
import gh.mutalib.sika.ui.theme.Border
import gh.mutalib.sika.ui.theme.Danger
import gh.mutalib.sika.ui.theme.SurfaceRaised
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import kotlinx.coroutines.delay

// What every settings screen has around its rows: the heading with its back arrow, the note under a card, and the message at the bottom.

/** The footnote under a card. Explains a consequence; never decorates. */
@Composable
fun Footnote(text: String, emphasis: String? = null) {
    Column(Modifier.padding(start = 4.dp, end = 4.dp, top = 12.dp)) {
        Text(text, style = MaterialTheme.typography.bodySmall, color = TextMuted)
        if (emphasis != null) {
            Spacer(Modifier.height(5.dp))
            Text(
                emphasis,
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.W600),
                color = TextPrimary,
            )
        }
    }
}

/**
 * What just happened, said once and then gone.
 *
 * ⚠ **Every action on these screens is silent otherwise.** Putting a category away removes a
 * row from a list you may not be looking at; restoring a file changes nothing you can see
 * until you go back to Home. An action with no visible result reads as a broken button, which
 * is how someone ends up pressing it four times.
 *
 * Dismisses itself after a few seconds, and on a tap. Sits above the dock rather than over it.
 */
@Composable
fun SettingsToast(toast: Toast?, onDismiss: () -> Unit) {
    if (toast == null) return
    LaunchedEffect(toast) {
        delay(if (toast.bad) 6_000 else 3_500)
        onDismiss()
    }
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(SurfaceRaised)
            .border(1.dp, if (toast.bad) Danger else Border, RoundedCornerShape(16.dp))
            .clickable(onClick = onDismiss)
            .padding(horizontal = 15.dp, vertical = 13.dp),
    ) {
        Text(
            toast.text,
            style = MaterialTheme.typography.bodyMedium,
            color = if (toast.bad) Danger else TextPrimary,
        )
    }
}

/** The header every sub-screen shares: the double chevron back, a title, an optional action. */
@Composable
fun SubScreenHeader(
    title: String,
    onBack: () -> Unit,
    // Read aloud by TalkBack. Past reports is reached from the Report tab too, where "Back to
    // Settings" would be a lie about where the button goes.
    backLabel: String = "Back to Settings",
    action: @Composable () -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier.size(40.dp).clip(RoundedCornerShape(20.dp)).clickable(onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_back_double),
                contentDescription = backLabel,
                tint = TextPrimary,
                modifier = Modifier.size(21.dp),
            )
        }
        Text(
            title,
            style = MaterialTheme.typography.headlineSmall,
            color = TextPrimary,
            modifier = Modifier.weight(1f),
        )
        action()
    }
}
