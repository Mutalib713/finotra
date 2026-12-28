package gh.mutalib.sika.ui.splash

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.ui.theme.TextPrimary

/** Live text, not a picture. It was "Sika" until 2026-12-27, and the code still goes by that name. */
internal const val SPLASH_NAME = "Finotra"

/**
 * The name, each letter popping up like a bubble: it grows out of nothing, goes a little too big,
 * and settles.
 *
 * @param landed how far along the letter at this position is. 0 is not there, 1 is landed.
 */
@Composable
internal fun SplashName(landed: (Int) -> Float, modifier: Modifier = Modifier) {
    val style = nameStyle()
    // One label for the whole name, or a screen reader would spell it out letter by letter.
    Row(modifier.clearAndSetSemantics { contentDescription = SPLASH_NAME }) {
        SPLASH_NAME.forEachIndexed { i, letter ->
            Text(
                letter.toString(),
                style = style,
                color = TextPrimary,
                modifier = Modifier.graphicsLayer {
                    val now = landed(i)
                    scaleX = now
                    scaleY = now
                    translationY = (1f - now) * 26.dp.toPx()
                    alpha = (now * 2f).coerceIn(0f, 1f)
                    transformOrigin = TransformOrigin(0.5f, 0.75f) // about where the letters stand
                },
            )
        }
    }
}

/**
 * The name's lettering: as big as there is room for beside the mark, up to 56.
 *
 * ⚠ In dp, not sp, on purpose. The name is half of the logo, and the mark beside it doesn't grow
 * with the phone's text size either. In sp, "Finotra" ran off the screen once the text was turned up.
 */
@Composable
private fun nameStyle(): TextStyle {
    val measurer = rememberTextMeasurer()
    // headlineSmall because SikaTypography defines only a few styles, and any other one falls back
    // to Material's typeface instead of IBM Plex.
    val base = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.W600)
    val screen = LocalWindowInfo.current.containerSize.width
    return with(LocalDensity.current) {
        fun sized(share: Float) = base.copy(fontSize = (56.dp * share).toSp(), lineHeight = (64.dp * share).toSp())
        val room = screen - (SCREEN_EDGE * 2 + MARK_BESIDE_NAME + NAME_GAP).toPx()
        sized((room / measurer.measure(SPLASH_NAME, sized(1f)).size.width).coerceIn(0.4f, 1f))
    }
}

/** The empty margin the setup screens keep on each side. */
private val SCREEN_EDGE = 26.dp
