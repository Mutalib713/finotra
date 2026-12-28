package gh.mutalib.sika.ui.onboarding

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R
import gh.mutalib.sika.accounts.AccountScan.Progress
import gh.mutalib.sika.accounts.FindAccounts.Counts
import gh.mutalib.sika.ui.settings.RowDivider
import gh.mutalib.sika.ui.theme.Accent

// Setup screens 3 and 4: asking to look for his accounts, and looking.

/**
 * Says what Android is about to ask, and what Sika does with the answer, before Android asks it.
 *
 * ⚠ **"Android asks about all texts" is the honest line, and it stays.** Android has no permission
 * for "only the money ones", so its question sounds much wider than what Sika does with it.
 *
 * @param granted he said yes earlier (or came back a step): the button then goes straight to the
 * scan, and there is no "myself" link, because everything can be unticked on the next screen.
 * @param refused he said no at least once. Android stops showing its question after a second no,
 * so its own settings page is offered too.
 */
@Composable
internal fun FindScreen(
    granted: Boolean,
    refused: Boolean,
    onAllow: () -> Unit,
    onOpenSettings: () -> Unit,
    onByHand: () -> Unit,
) {
    val clock = LocalSetupClock.current
    OnboardingFrame(
        OnboardingStep.FIND,
        primary = if (granted) "Find my accounts" else "Allow SMS access", onPrimary = onAllow,
        quiet = "I’ll add them myself".takeIf { !granted }, onQuiet = onByHand,
    ) {
        LookingLens(Modifier.arrives(clock, 0))
        Spacer(Modifier.height(16.dp))
        Headline("Let’s find your accounts.", Modifier.arrives(clock, 1))
        Sub("Finotra looks through your texts for the mobile money services and banks you use.", Modifier.arrives(clock, 2))
        Spacer(Modifier.height(18.dp))
        SetupCard(Modifier.arrives(clock, 3)) {
            listOf(
                Triple(R.drawable.ic_phone, "Stays on this phone", "Your messages are read here. They are never uploaded."),
                Triple(R.drawable.ic_message, "Android asks about all texts", "Its permission covers every text. Finotra keeps only the money ones."),
                Triple(R.drawable.ic_sliders, "Your control", "You choose which accounts Finotra tracks."),
            ).forEachIndexed { i, (icon, title, detail) ->
                if (i > 0) RowDivider()
                PointRow(icon, title, detail, tile = Modifier.pops(clock, 460 + i * 110))
            }
        }
        if (refused && !granted) {
            Fine("SMS access is off. If Android doesn’t ask again, you can turn it on in its settings.", centred = true)
            Fine(IF_GREYED_OUT, centred = true)
            Text(
                "Open Android settings",
                style = SetupType.detail.copy(fontWeight = FontWeight.W600),
                color = Accent,
                textAlign = TextAlign.Center,
                modifier = Modifier.clickable(onClick = onOpenSettings).padding(12.dp),
            )
        }
    }
}

/** The figures are the scan's own, not a show: they stop when it stops. */
@Composable
internal fun ScanningScreen(progress: Progress, onStop: () -> Unit) {
    val counts = when (progress) {
        Progress.Senders -> Counts()
        is Progress.Texts -> progress.counts
        is Progress.Grouping -> progress.counts
    }
    val full by animateFloatAsState(
        when (progress) {
            Progress.Senders -> 0f
            is Progress.Texts -> progress.done.toFloat() / progress.of
            is Progress.Grouping -> 1f
        },
        tween(COUNT_UP), label = "scan",
    )
    val clock = LocalSetupClock.current
    OnboardingFrame(OnboardingStep.SCANNING, primary = null, quiet = "Stop", onQuiet = onStop) {
        ScanningLens(Modifier.arrives(clock, 0))
        Spacer(Modifier.height(16.dp))
        Headline("Finding your accounts", Modifier.arrives(clock, 1))
        Sub("Finotra is looking for money texts and who sent them. This stays on your phone.", Modifier.arrives(clock, 2))
        Meter(full, Modifier.arrives(clock, 3).padding(top = 26.dp, bottom = 14.dp))
        SetupCard(Modifier.arrives(clock, 4)) {
            CountingLine("Texts checked", counts.checked)
            RowDivider()
            CountingLine("Money texts", counts.money)
            RowDivider()
            CountingLine("Accounts found", counts.accounts)
        }
    }
}

