package gh.mutalib.sika.ui.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.center
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toOffset
import gh.mutalib.sika.R
import gh.mutalib.sika.ui.settings.RowDivider
import gh.mutalib.sika.ui.splash.LocalLogoHandover
import gh.mutalib.sika.ui.splash.MarkAndName
import gh.mutalib.sika.ui.theme.Border
import gh.mutalib.sika.ui.theme.MoneyFeature
import gh.mutalib.sika.ui.theme.Surface
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import java.util.Locale
import kotlin.math.roundToInt

// Setup screens 1 and 2: what Sika is, and what it does.

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WelcomeScreen(onNext: () -> Unit, onRestore: () -> Unit) {
    val clock = LocalSetupClock.current
    val opening = LocalLogoHandover.current
    OnboardingFrame(
        OnboardingStep.WELCOME,
        primary = "Get started", onPrimary = onNext, arrow = true,
        quiet = "Restoring after a reinstall?", onQuiet = onRestore,
    ) {
        // The logo doesn't arrive like the rest: the opening leaves it here.
        MarkAndName(
            Modifier
                .onGloballyPositioned { opening.place = it.positionInRoot() + it.size.center.toOffset() }
                .graphicsLayer { alpha = if (opening.carried) 0f else 1f },
        ) { WelcomeMark() }
        Spacer(Modifier.height(30.dp))
        Headline("Your money. One place.", Modifier.arrives(clock, 0))
        Sub("A simpler way to keep track of your money across mobile money, banks and other financial accounts.", Modifier.arrives(clock, 1))
        Spacer(Modifier.height(22.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf("Private", "Offline-first", "No login").forEachIndexed { i, word -> Pill(word, Modifier.arrives(clock, 2 + i)) }
        }
    }
}

@Composable
private fun Pill(text: String, modifier: Modifier) {
    val shape = RoundedCornerShape(50)
    Text(
        text,
        style = SetupType.fine.copy(fontWeight = FontWeight.W500),
        color = TextPrimary,
        modifier = modifier
            .clip(shape)
            .background(Surface)
            .border(1.dp, Border, shape)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

/** The figures in the card are made up: nothing has been read yet when this shows. */
@Composable
internal fun FeaturesScreen(onNext: () -> Unit) {
    val clock = LocalSetupClock.current
    OnboardingFrame(
        OnboardingStep.FEATURES,
        primary = "Continue", onPrimary = onNext, arrow = true,
        onSkip = onNext,
        centred = false,
    ) {
        Headline("Everything about your money, connected.", Modifier.arrives(clock, 0), centred = false)
        Spacer(Modifier.height(18.dp))
        SetupCard(Modifier.arrives(clock, 1)) {
            // The limit runs down from the whole GHS 300.00, and the saving up from nothing.
            Plan("Food limit", { "GHS %.2f left".format(Locale.UK, 300 - 186 * it) }, 0.62f, "62% of GHS 300.00 this month", fillsAt = 380)
            RowDivider()
            Plan("Saving for a laptop", { "${(34 * it).roundToInt()}%" }, 0.34f, "GHS 340.00 of GHS 1000.00, typed by you", fillsAt = 500)
        }
        Spacer(Modifier.height(8.dp))
        FEATURES.forEachIndexed { i, feature ->
            if (i > 0) RowDivider()
            PointRow(
                feature.icon, feature.title, feature.detail, Modifier.arrives(clock, 2 + i),
                moving = Modifier.shows(clock, 560 + i * 170, feature.gesture), tight = true,
            )
        }
    }
}

/** @param gesture what its icon does once, from 0 to 1, to show what the line is about. */
private class Feature(val icon: Int, val title: String, val detail: String, val gesture: GraphicsLayerScope.(Float) -> Unit)

private val FEATURES = listOf(
    Feature(R.drawable.ic_swap, "Automatic tracking", "Payments written down from your texts.") {
        translationX = through(it, 0f, -5f, 5f, 0f).dp.toPx()
    },
    Feature(R.drawable.ic_wallet, "All your accounts", "Mobile money and banks, together.") {
        translationY = through(it, 0f, -5f, 0f, 0f).dp.toPx()
    },
    Feature(R.drawable.ic_pencil, "Physical cash", "Type what you pay with notes and coins.") {
        rotationZ = through(it, 0f, -14f, 6f, 0f)
        translationX = through(it, 0f, -2f, 2f, 0f).dp.toPx()
    },
    Feature(R.drawable.ic_people, "Lent and borrowed", "Who owes you, and whom you owe.") {
        translationX = through(it, 0f, 4f, -2f, 0f).dp.toPx()
    },
    Feature(R.drawable.ic_chart_bars, "Reports and widgets", "A PDF to share, your month at a glance.") {
        scaleY = through(it, 1f, 0.2f, 1.12f, 1f)
    },
)

private fun Modifier.shows(clock: SetupClock, at: Int, gesture: GraphicsLayerScope.(Float) -> Unit) = graphicsLayer {
    transformOrigin = TransformOrigin(0.5f, 0.88f) // where the pictures stand
    gesture(clock.part(at, 620, SMOOTH))
}

@Composable
private fun Plan(name: String, figure: (Float) -> String, full: Float, detail: String, fillsAt: Int) {
    val counted by rememberPart(320, 900, SETTLE)
    val filled by rememberPart(fillsAt, 760, SMALL_BOUNCE)
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(name, style = SetupType.strong, color = TextPrimary, modifier = Modifier.weight(1f))
            Text(figure(counted), style = SetupType.strong.copy(fontSize = 15.sp, fontFeatureSettings = MoneyFeature), color = TextPrimary)
        }
        Meter(full * filled, Modifier.padding(top = 9.dp, bottom = 6.dp))
        Text(detail, style = SetupType.fine, color = TextMuted)
    }
}
