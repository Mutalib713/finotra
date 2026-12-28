package gh.mutalib.sika.ui.onboarding

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.AccentContrast
import gh.mutalib.sika.ui.theme.Border
import gh.mutalib.sika.ui.theme.SurfaceRaised
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import kotlin.math.abs

// The frame every setup screen sits in, and the buttons and answers other screens borrow.
// The cards and rows inside a screen are in SetupPieces.kt.

/**
 * One setup screen: content, then the seven dashes, then its buttons. When he moves on, the content
 * slides away while the dashes and the button simply become the next screen's.
 *
 * ⚠ **The dashes sit above the button, not at the top of the screen.** Mutalib's correction,
 * 2026-09-01, and he is right: they belong beside the control that advances them, where they can be
 * read as "three more presses" rather than as decoration.
 *
 * ⚠ **The content scrolls.** Every screen here fits on a Pixel 6 Pro at the default text size and
 * none of them fit at the largest one, and a setup screen whose button has been pushed off the
 * bottom is a dead end with no way past it.
 *
 * @param primary null on the scanning screen, which moves on by itself.
 * @param centred the screens with one icon or mark sit in the middle; the ones with a list start at the top.
 */
@Composable
internal fun OnboardingFrame(
    step: OnboardingStep,
    primary: String?,
    onPrimary: () -> Unit = {},
    ready: Boolean = true,
    arrow: Boolean = false,
    quiet: String? = null,
    onQuiet: () -> Unit = {},
    onSkip: (() -> Unit)? = null,
    centred: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val clock = LocalSetupClock.current
    Column(
        Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .imePadding()
            .padding(top = 8.dp, bottom = 12.dp),
    ) {
        Box(Modifier.fillMaxWidth().padding(horizontal = SIDE).heightIn(min = 34.dp).goneOnLeaving(clock)) {
            if (onSkip != null) SkipLink(onSkip, Modifier.align(Alignment.CenterEnd))
        }
        // The padding is inside what scrolls, so a part that slides in isn't cut off at the edge.
        Column(
            Modifier.weight(1f).slidesAway(clock).verticalScroll(rememberScrollState()).padding(horizontal = SIDE),
            verticalArrangement = if (centred) Arrangement.Center else Arrangement.Top,
            horizontalAlignment = if (centred) Alignment.CenterHorizontally else Alignment.Start,
        ) {
            if (!centred) Spacer(Modifier.height(30.dp))
            content()
            Spacer(Modifier.height(16.dp))
        }
        Column(Modifier.padding(horizontal = SIDE).goneOnLeaving(clock)) {
            Dashes(step)
            if (primary != null) PrimaryButton(primary, ready = ready, arrow = arrow, onClick = onPrimary)
            if (quiet != null) QuietButton(quiet, onQuiet)
        }
    }
}

private val SIDE = 26.dp

private fun Modifier.slidesAway(clock: SetupClock) = graphicsLayer {
    translationX = clock.leaving() * 70.dp.toPx()
    alpha = 1f - abs(clock.leaving())
}

/** The next screen draws its own in the same place, and two on top of each other would show. */
private fun Modifier.goneOnLeaving(clock: SetupClock) = graphicsLayer { alpha = if (clock.leaving() == 0f) 1f else 0f }

@Composable
private fun SkipLink(onSkip: () -> Unit, modifier: Modifier) {
    Text(
        "Skip",
        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.W600),
        color = TextMuted,
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onSkip)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    )
}

@Composable
private fun Dashes(step: OnboardingStep) {
    val total = OnboardingStep.entries.size
    val clock = LocalSetupClock.current
    val now = Accent
    val past = Accent.copy(alpha = 0.4f)
    val toCome = Border
    Canvas(
        Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 16.dp)
            .height(3.dp)
            .clearAndSetSemantics { contentDescription = "Step ${step.ordinal + 1} of $total" },
    ) {
        val grown = clock.part(0, 320, SMOOTH) // this screen's dash gets longer as it lights up
        val short = 20.dp.toPx()
        val long = short + 8.dp.toPx() * grown
        val gap = 6.dp.toPx()
        var x = (size.width - (total - 1) * (short + gap) - long) / 2
        repeat(total) { i ->
            val width = if (i == step.ordinal) long else short
            val colour = if (i == step.ordinal) lerp(toCome, now, grown) else if (i < step.ordinal) past else toCome
            drawRoundRect(colour, Offset(x, 0f), Size(width, size.height), CornerRadius(size.height / 2))
            x += width + gap
        }
    }
}

/** Dark ink on the aqua, never white — 1.49:1. docs/ui-guidelines.md. */
@Composable
fun PrimaryButton(label: String, ready: Boolean = true, arrow: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(if (ready) Accent else Accent.copy(alpha = 0.35f))
            .clickable(enabled = ready, onClick = onClick)
            .padding(vertical = 17.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val ink = if (ready) AccentContrast else TextPrimary
        Text(label, style = MaterialTheme.typography.titleMedium, color = ink)
        if (arrow) Icon(painterResource(R.drawable.ic_arrow_right), contentDescription = null, tint = ink, modifier = Modifier.size(18.dp))
    }
}

@Composable
fun QuietButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 15.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.titleMedium,
            color = TextMuted,
            textAlign = TextAlign.Center,
        )
    }
}

/** A tappable answer. The chosen one takes the accent border rather than a filled panel. */
@Composable
fun ChoiceCard(label: String, detail: String, chosen: Boolean, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (chosen) Accent.copy(alpha = 0.10f) else SurfaceRaised)
            .border(1.dp, if (chosen) Accent else Border, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 14.dp),
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
        Spacer(Modifier.height(3.dp))
        Text(detail, style = MaterialTheme.typography.bodySmall, color = TextMuted)
    }
}

/**
 * Content that slides in underneath an answer.
 *
 * ⚠ **`expandVertically`, not just a fade.** Mutalib asked for the semester dates to animate
 * in below the Yes rather than take their own page, and the height change is the part that
 * carries the meaning: the screen visibly grows *because of* what you just tapped. A fade
 * alone would look like it had been there all along and you had missed it.
 */
@Composable
fun Reveal(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(animationSpec = tween(220)) + fadeIn(tween(220, delayMillis = 60)),
        exit = shrinkVertically(animationSpec = tween(160)) + fadeOut(tween(120)),
    ) { content() }
}
