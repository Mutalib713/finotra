package gh.mutalib.sika.ui.onboarding

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.Border
import gh.mutalib.sika.ui.theme.Surface

// The magnifying glass over a row of texts, on setup screens 3 and 4. A money text's first line
// lights up when the glass has been over it.

/** Looking for accounts, before he has said yes: the glass passes over three texts once. */
@Composable
internal fun LookingLens(modifier: Modifier = Modifier) {
    val clock = LocalSetupClock.current
    Lens(modifier, glassAt = { through(clock.part(260, 1500, SMOOTH), -92f, 92f, 0f) }) {
        MessageCard(Modifier.at { -82f }) { 0f }
        MessageCard(Modifier.at { 0f }) { clock.part(1125, 375) }
        MessageCard(Modifier.at { 82f }) { 0f }
    }
}

/** While the scan runs: the texts stream past under the glass. */
@Composable
internal fun ScanningLens(modifier: Modifier = Modifier) {
    if (!LocalSetupClock.current.animated) return LookingLens(modifier)
    val stream = rememberInfiniteTransition(label = "stream")
    val t by stream.animateFloat(0f, 1f, infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "stream")
    Lens(modifier, glassAt = { 0f }) {
        repeat(4) { i ->
            // Four of them, a quarter of the way apart, so the row never runs dry.
            val place = { (t + i / 4f) % 1f }
            MessageCard(Modifier.at { 186f - 372f * place() }) { if (i % 2 == 1) ((place() - 0.46f) / 0.06f).coerceIn(0f, 1f) else 0f }
        }
    }
}

/** @param glassAt how far the glass is from the middle, in dp. */
@Composable
private fun Lens(modifier: Modifier, glassAt: () -> Float, texts: @Composable BoxScope.() -> Unit) {
    val glass = Accent
    Box(modifier.fillMaxWidth().height(118.dp).clipToBounds(), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxWidth().height(118.dp).fadedSides(), contentAlignment = Alignment.Center, content = texts)
        Icon(
            painterResource(R.drawable.ic_search),
            contentDescription = null, // the words under it say the same
            tint = glass,
            modifier = Modifier
                .size(84.dp)
                .at(glassAt)
                .drawBehind { drawCircle(glass.copy(alpha = 0.12f), radius = size.width / 3, center = Offset(size.width, size.width) * (11f / 24f)) },
        )
    }
}

/** Texts come and go at the edges instead of being cut off. */
private fun Modifier.fadedSides() = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    val fade = Brush.horizontalGradient(0f to Color.Transparent, 0.22f to Color.Black, 0.78f to Color.Black, 1f to Color.Transparent)
    drawRect(fade, blendMode = BlendMode.DstIn)
}

private fun Modifier.at(x: () -> Float) = graphicsLayer { translationX = x().dp.toPx() }

/** A text message, drawn small. [money] turns its first line to the accent colour, from 0 to 1. */
@Composable
internal fun MessageCard(modifier: Modifier = Modifier, money: () -> Float) {
    val shape = RoundedCornerShape(11.dp, 11.dp, 11.dp, 3.dp)
    val plain = Border
    val lit = Accent
    Column(
        modifier.size(52.dp, 38.dp).clip(shape).background(Surface).border(1.dp, plain, shape).padding(horizontal = 9.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        val line = RoundedCornerShape(2.dp)
        Box(Modifier.fillMaxWidth().height(4.dp).clip(line).drawBehind { drawRect(lerp(plain, lit, money())) })
        Box(Modifier.fillMaxWidth(0.6f).height(4.dp).clip(line).background(plain))
    }
}
