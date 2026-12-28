package gh.mutalib.sika.ui.onboarding

import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.Border
import gh.mutalib.sika.ui.theme.MoneyFeature
import gh.mutalib.sika.ui.theme.Surface
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import java.util.Locale

// The words, cards and rows the setup screens are made of, at the sizes of the board he agreed
// (2026-12-23, design-scratch/onboarding/E-dark.png). They are a step bigger than the rest of the
// app, because each of these screens says one thing.

internal object SetupType {
    val title: TextStyle
        @Composable get() = MaterialTheme.typography.headlineSmall
            .copy(fontSize = 27.sp, lineHeight = 33.sp, letterSpacing = (-0.012).em)
    val sub: TextStyle
        @Composable get() = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp, lineHeight = 22.sp)
    val strong: TextStyle
        @Composable get() = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp)
    val detail: TextStyle
        @Composable get() = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp)
    val fine: TextStyle
        @Composable get() = MaterialTheme.typography.bodyMedium.copy(lineHeight = 19.sp)
}

@Composable
internal fun Headline(text: String, modifier: Modifier = Modifier, centred: Boolean = true) = Text(
    text,
    style = SetupType.title,
    color = TextPrimary,
    textAlign = if (centred) TextAlign.Center else TextAlign.Start,
    modifier = modifier.fillMaxWidth().semantics { heading() },
)

@Composable
internal fun Sub(text: String, modifier: Modifier = Modifier, centred: Boolean = true) = Text(
    text,
    style = SetupType.sub,
    color = TextMuted,
    textAlign = if (centred) TextAlign.Center else TextAlign.Start,
    modifier = modifier.fillMaxWidth().padding(top = 10.dp),
)

@Composable
internal fun Fine(text: String, modifier: Modifier = Modifier, centred: Boolean = false) = Text(
    text,
    style = SetupType.fine,
    color = TextMuted,
    textAlign = if (centred) TextAlign.Center else TextAlign.Start,
    modifier = modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 9.dp),
)

/**
 * An icon on its own soft square: large at the top of a screen, small at the start of a row.
 *
 * @param moving moves the icon inside its square. [modifier] moves the two together.
 */
@Composable
internal fun IconTile(icon: Int, modifier: Modifier = Modifier, size: Dp = 44.dp, glyph: Dp = 21.dp, moving: Modifier = Modifier) {
    Box(
        modifier.size(size).clip(RoundedCornerShape(size * 0.3f)).background(Accent.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = Accent, modifier = moving.size(glyph))
    }
}

/** @param marked takes the accent border: the one card on the screen that wants an answer. */
@Composable
internal fun SetupCard(modifier: Modifier = Modifier, marked: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Surface)
            .border(if (marked) 1.5.dp else 1.dp, if (marked) Accent else Border, shape)
            .padding(horizontal = 16.dp, vertical = 3.dp),
        content = content,
    )
}

/** One point in a list: an icon, what it is, and one line about it. [tile] and [moving] are [IconTile]'s. */
@Composable
internal fun PointRow(
    icon: Int,
    title: String,
    detail: String,
    modifier: Modifier = Modifier,
    tile: Modifier = Modifier,
    moving: Modifier = Modifier,
    tight: Boolean = false,
) {
    Row(modifier.fillMaxWidth().padding(vertical = if (tight) 10.dp else 13.dp)) {
        IconTile(icon, tile, moving = moving)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = SetupType.strong, color = TextPrimary)
            Spacer(Modifier.height(1.dp))
            Text(detail, style = SetupType.detail, color = TextMuted)
        }
    }
}

/** A thing Sika counted, and how many. */
@Composable
internal fun CountLine(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 13.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = SetupType.sub, color = TextMuted, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Text(value, style = SetupType.strong.copy(fontSize = 18.sp, fontFeatureSettings = MoneyFeature), color = TextPrimary)
    }
}

/** A count that runs up to each new figure, so a fast scan can still be followed by eye. */
@Composable
internal fun CountingLine(label: String, count: Int, lasts: Int = COUNT_UP) {
    val shown by animateIntAsState(count, tween(lasts), label = label)
    CountLine(label, grouped(shown))
}

internal const val COUNT_UP = 450

/** A filled bar. [fraction] is 0 to 1. */
@Composable
internal fun Meter(fraction: Float, modifier: Modifier = Modifier) {
    val full = fraction.coerceIn(0f, 1f)
    val shape = RoundedCornerShape(4.dp)
    Box(modifier.progressSemantics(full).fillMaxWidth().height(7.dp).clip(shape).background(Border)) {
        Box(Modifier.fillMaxWidth(full).height(7.dp).clip(shape).background(Accent))
    }
}

/** 1248 as "1,248". */
internal fun grouped(n: Int): String = String.format(Locale.UK, "%,d", n)
