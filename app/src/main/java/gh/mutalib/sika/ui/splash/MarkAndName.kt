package gh.mutalib.sika.ui.splash

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R

/**
 * The app's mark with its name beside it. This is where the opening ends, and the Welcome screen
 * starts from the same picture, with a [mark] of its own that can move.
 *
 * Beside, never under: Mutalib, 2026-12-23, "sika should come to the side not under".
 */
@Composable
internal fun MarkAndName(modifier: Modifier = Modifier, mark: @Composable () -> Unit) {
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(NAME_GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        mark()
        SplashName(landed = { 1f })
    }
}

/** The mark on its navy disc, [size] across: the two drawings of the launcher icon, cut to a circle. */
@Composable
internal fun Mark(size: Dp) {
    Box(contentAlignment = Alignment.Center) {
        MarkDisc(size)
        MarkLayer(R.drawable.ic_launcher_foreground, size)
    }
}

/** The disc alone. */
@Composable
internal fun MarkDisc(size: Dp) = MarkLayer(R.drawable.ic_launcher_background, size)

@Composable
private fun MarkLayer(layer: Int, size: Dp) {
    Box(Modifier.size(size).clip(CircleShape), contentAlignment = Alignment.Center) {
        Image(
            painter = painterResource(layer),
            contentDescription = null, // the name is written right beside it
            modifier = Modifier.requiredSize(size * MARK_OVERSIZE),
        )
    }
}

/**
 * The drawings are bigger than the disc, on purpose: the same 3 to 2 as Android draws a launcher
 * icon, so the mark looks like the one on the phone.
 */
internal const val MARK_OVERSIZE = 1.5f

/** Small enough to read as a pair with the name. */
internal val MARK_BESIDE_NAME = 104.dp
internal val NAME_GAP = 16.dp
