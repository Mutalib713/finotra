package gh.mutalib.sika.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.BuildConfig
import gh.mutalib.sika.R
import gh.mutalib.sika.ui.agree
import gh.mutalib.sika.ui.count
import gh.mutalib.sika.sms.LastRead
import gh.mutalib.sika.ui.home.ACCRA
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.Danger
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import gh.mutalib.sika.ui.theme.Warn

// The two ends of Settings: how the reading is going, and what Sika cannot do.

/**
 * The one claim in this app that can be checked rather than believed.
 *
 * ⚠ Worded as a fact and a way to verify it, not as a promise. "We respect your privacy" is
 * what every app says; "no internet permission, look it up in app info" is something the
 * operating system will confirm or contradict.
 */
@Composable
internal fun About() {
    Column(Modifier.padding(top = 22.dp)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(TextMuted.copy(alpha = 0.18f)))
        Row(Modifier.padding(top = 15.dp)) {
            Icon(
                painterResource(R.drawable.ic_shield),
                contentDescription = null,
                tint = Accent,
                modifier = Modifier.size(17.dp),
            )
            Spacer(Modifier.width(11.dp))
            Column {
                Text(
                    "No internet permission.",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    "Finotra can't send anything anywhere. A file leaves only when you export or " +
                        "share it. You can check the permission in Android's app info.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "Finotra " + BuildConfig.VERSION_NAME,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                )
            }
        }
    }
}

/**
 * One line saying whether Sika is doing its job.
 *
 * Four states, and the worst one is the loudest: no SMS access makes every other setting on
 * this screen beside the point, so it is said in the danger colour with the words to match.
 */
@Composable
internal fun StateLine(state: SettingsState, smsGranted: Boolean) {
    val bad = !smsGranted
    val dot = when {
        bad -> Danger
        state.transactions == 0 -> Warn
        state.allBalancing -> Accent
        else -> Warn
    }
    val head = when {
        bad -> "SMS access is off"
        state.transactions == 0 -> "No money texts found yet"
        state.allBalancing -> "Reading your messages"
        else -> count(state.gaps, "transaction") + " " +
            agree(state.gaps, "does", "do") + " not add up"
    }
    val tail = when {
        bad -> " · Finotra sees nothing"
        state.transactions == 0 -> " · nothing to show"
        state.allBalancing -> " · ${state.transactions} so far, all balancing"
        else -> " · out of ${state.transactions}"
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(dot))
        Spacer(Modifier.width(8.dp))
        Text(
            head,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.W600),
            color = if (bad) Danger else TextPrimary,
        )
        Text(tail, style = MaterialTheme.typography.bodySmall, color = TextMuted)
    }
}

/**
 * PLAN T2. "Newest MoMo text: today, 9:15AM" under the state line, indented to sit under its
 * words rather than its dot.
 *
 * ⚠ **Why the newest text and not the check time:** the check runs every time the app opens,
 * so on this screen it would always say "just now". If a MoMo payment has just arrived and the
 * time here is older, Sika is not seeing MTN's texts — and nothing else in the app would say so.
 */
@Composable
internal fun NewestLine(lastRead: LastRead.Snapshot) {
    val now = java.time.ZonedDateTime.now(ACCRA)
    val text = lastRead.newestAt?.let { "Newest money text: " + LastRead.describe(it, now, ACCRA) }
        ?: "No money text seen on this phone yet"
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = TextMuted,
        modifier = Modifier.padding(start = 15.dp),
    )
}
