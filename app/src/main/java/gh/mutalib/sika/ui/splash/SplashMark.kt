package gh.mutalib.sika.ui.splash

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.ui.theme.Accent
import kotlin.math.max

/**
 * The app's mark on its disc, and the portal it comes out of. `SplashMotion` decides when each
 * thing moves; this file only draws it.
 *
 * ⚠ **What makes it a portal is that its front edge hides the mark.** The oval is drawn first, the
 * mark over it, and any part of the mark below the oval's front edge isn't drawn, like something
 * rising out of a hole. A mark that only slides over the oval looks like a disc on an ellipse,
 * which is why Mutalib picked this one out of six (2026-09-03).
 *
 * The values come in as functions so that a moving mark redraws without laying the screen out again.
 *
 * @param drop how far below its resting place the mark is, in dp. [MARK_TRAVEL] hides it completely.
 * @param portalOpen 0 is shut, 1 is fully open.
 */
@Composable
internal fun SplashMark(drop: () -> Float, scale: () -> Float, portalOpen: () -> Float) {
    val portalColour = Accent // read here because drawing code can't read the theme
    Box(
        Modifier
            .size(MARK_DISC)
            .drawBehind { drawOval(portalColour, portal(portalOpen()).topLeft, portal(portalOpen()).size) }
            .hiddenBelowTheFrontEdge(portalOpen)
            .graphicsLayer {
                translationY = drop().dp.toPx()
                scaleX = scale()
                scaleY = scale()
                transformOrigin = TransformOrigin(0.5f, 1f) // grows upwards, away from the portal
            },
    ) {
        Mark(MARK_DISC)
    }
}

/**
 * The portal's oval, centred on the bottom edge of the resting mark. It starts as a thin line that
 * gets longer, and only then opens: growing evenly looks like a balloon being blown up.
 */
private fun DrawScope.portal(open: Float): Rect {
    val width = PORTAL_W.toPx() * (open / 0.55f).coerceIn(0f, 1f)
    val height = if (open <= 0f) 0f else max(LINE_H.toPx(), PORTAL_H.toPx() * ((open - 0.3f) / 0.7f).coerceIn(0f, 1f))
    return Rect(Offset(size.width / 2 - width / 2, size.height - height / 2), Size(width, height))
}

/** Draws the mark only where it is above the portal's middle line, or still inside the oval. */
private fun Modifier.hiddenBelowTheFrontEdge(open: () -> Float) = drawWithContent {
    val visible = Path().apply {
        addRect(Rect(-size.width, -size.height, size.width * 2, size.height))
        addOval(portal(open()))
    }
    clipPath(visible) { this@drawWithContent.drawContent() }
}

internal val MARK_DISC = 160.dp

private val PORTAL_W = 190.dp
private val PORTAL_H = 48.dp
private val LINE_H = 3.dp

/** Far enough down that the top of the disc is still under the portal's front edge. */
internal val MARK_TRAVEL = (MARK_DISC + PORTAL_H / 2).value
