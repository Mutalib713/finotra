package gh.mutalib.sika.ui.onboarding

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R
import gh.mutalib.sika.accounts.FindFlow
import gh.mutalib.sika.ui.settings.Chevron
import gh.mutalib.sika.ui.settings.RowDivider
import gh.mutalib.sika.ui.settings.SectionLabel
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary

// Setup screen 7: what was connected, turning on notifications, and two things to do next.

/**
 * @param scan where the saving has got to: his texts are read while this screen is up, and the
 * way out waits for that, so Home never opens on half a ledger.
 * @param smsOff he set Sika up without its texts, so there is nothing to count: cash is offered first.
 */
@Composable
internal fun AllSetScreen(
    scan: FindFlow.Step,
    connected: Int,
    imported: Int,
    smsOff: Boolean,
    notificationsOn: Boolean,
    onNotifications: () -> Unit,
    onFinished: (AfterSetup) -> Unit,
) {
    val clock = LocalSetupClock.current
    val reading = scan == FindFlow.Step.SAVING
    var held by rememberSaveable { mutableStateOf(false) }
    // Every way out goes through here, the two offers below as well as the button.
    val leave = { to: AfterSetup -> if (notificationsNeeded(smsOff, notificationsOn)) held = true else onFinished(to) }
    OnboardingFrame(
        OnboardingStep.ALL_SET,
        primary = if (reading) "Reading your texts…" else "Go to my dashboard",
        onPrimary = { leave(AfterSetup.HOME) },
        ready = !reading, arrow = !reading,
    ) {
        DoneMark()
        Spacer(Modifier.height(18.dp))
        Headline("You’re all set!", Modifier.arrives(clock, 1))
        when {
            smsOff -> Sub("Finotra can’t see your texts, so for now it tracks what you type. You can turn on SMS access in Settings.", Modifier.arrives(clock, 2))
            scan == FindFlow.Step.FAILED ->
                Sub("Something went wrong while adding your accounts. Look at them in Settings, under Your accounts.", Modifier.arrives(clock, 2))
            else -> Counts(reading, connected, imported)
        }
        Spacer(Modifier.height(if (smsOff) 20.dp else 12.dp))
        NotificationCheck(notificationsOn, smsOff, onNotifications, Modifier.arrives(clock, 3))
        Part(4) { SectionLabel("WHEN YOU’RE READY") }
        SetupCard(Modifier.arrives(clock, 5)) {
            if (smsOff) {
                NextRow(R.drawable.ic_wallet, "Add your cash", "What you have in notes and coins", !reading) { leave(AfterSetup.CASH) }
                RowDivider()
            }
            NextRow(R.drawable.ic_chart_donut, "Set a monthly limit", "For food, data or anything else", !reading) { leave(AfterSetup.LIMIT) }
            RowDivider()
            NextRow(R.drawable.ic_goal, "Start a savings goal", "A laptop, fees, a phone", !reading) { leave(AfterSetup.GOAL) }
        }
    }
    if (held && !notificationsOn) NotificationsFirst(onTurnOn = onNotifications, onDismiss = { held = false })
}

/** The figures run up once the texts have been read, and not before the card has landed. */
@Composable
private fun Counts(reading: Boolean, connected: Int, imported: Int) {
    val clock = LocalSetupClock.current
    val landed by remember(clock) { derivedStateOf { clock.past(700) } }
    Spacer(Modifier.height(20.dp))
    SetupCard(Modifier.arrives(clock, 2)) {
        listOf("Connected accounts" to connected, "Transaction messages imported" to imported).forEachIndexed { i, (label, count) ->
            if (i > 0) RowDivider()
            if (reading) CountLine(label, "…") else CountingLine(label, if (landed) count else 0, lasts = 900)
        }
    }
}

@Composable
private fun NextRow(icon: Int, title: String, detail: String, ready: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = ready, onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(icon, size = 40.dp, glyph = 19.dp)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(title, style = SetupType.strong, color = TextPrimary)
            Text(detail, style = SetupType.detail, color = TextMuted)
        }
        Chevron()
    }
}
