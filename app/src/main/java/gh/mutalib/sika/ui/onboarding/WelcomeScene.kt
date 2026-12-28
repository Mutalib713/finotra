package gh.mutalib.sika.ui.onboarding

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.Group
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.Path
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.VectorComposable
import androidx.compose.ui.graphics.vector.VectorPainter
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.graphics.vector.toPath
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R
import gh.mutalib.sika.ui.splash.MARK_BESIDE_NAME
import gh.mutalib.sika.ui.splash.MARK_OVERSIZE
import gh.mutalib.sika.ui.splash.MarkDisc

/**
 * The logo on Welcome, showing what the app does: two money texts drop into the wallet, its card
 * dips to let each one in, and the chart on its front grows back. Still, it is the logo as it is
 * everywhere else.
 */
@Composable
internal fun WelcomeMark() {
    val clock = LocalSetupClock.current
    Box(Modifier.size(MARK_BESIDE_NAME), contentAlignment = Alignment.Center) {
        MarkDisc(MARK_BESIDE_NAME)
        // Between the disc and the wallet, so they go in behind its front.
        MessageCard(Modifier.fallsIn(clock, at = 250, side = -34f)) { 1f }
        MessageCard(Modifier.fallsIn(clock, at = 580, side = 26f)) { 1f }
        Image(movingWallet(), contentDescription = null, Modifier.requiredSize(MARK_BESIDE_NAME * MARK_OVERSIZE))
    }
}

/** Appears above the wallet, hangs there a moment, then drops in and is gone. Distances in dp. */
private fun Modifier.fallsIn(clock: SetupClock, at: Int, side: Float) = graphicsLayer {
    val shown = clock.part(at, 270, SETTLE)
    val fall = clock.part(at + 270, 378, FALL)
    val inside = clock.part(at + 648, 225)
    alpha = shown * (1f - clock.part(at + 873, 27))
    translationX = (side * (1f - fall)).dp.toPx()
    translationY = (-123f + 16f * shown + 62f * fall + 48f * inside).dp.toPx()
    scaleX = 0.7f + 0.3f * shown - 0.2f * fall - 0.2f * inside
    scaleY = scaleX
}

/**
 * The launcher icon's own drawing, with its card and its bars able to move.
 *
 * ⚠ It counts on the order `tools/icon/icon_shapes.py` draws in: the card first and the bars last,
 * all three in one path. `SetupMotionTest` fails if that changes.
 */
@Composable
private fun movingWallet(): VectorPainter {
    val wallet = ImageVector.vectorResource(R.drawable.ic_launcher_foreground)
    val parts = remember(wallet) { wallet.root.filterIsInstance<VectorPath>() }
    val bars = remember(parts) { oneByOne(parts.last().pathData) }
    val dip by rememberPart(800, 760, SMOOTH)
    val shrunk by rememberPart(150, 260, SMOOTH)
    return rememberVectorPainter(
        defaultWidth = wallet.defaultWidth,
        defaultHeight = wallet.defaultHeight,
        viewportWidth = wallet.viewportWidth,
        viewportHeight = wallet.viewportHeight,
        autoMirror = false,
    ) { _, _ ->
        Group(translationY = through(dip, 0f, 9f, 0f, 9f, 0f)) { Draw(parts.first()) }
        parts.subList(1, parts.lastIndex).forEach { Draw(it) }
        bars.forEachIndexed { i, bar ->
            val grown by rememberPart(1050 + i * 170, 560, SMALL_BOUNCE)
            val foot = remember(bar) { bar.toPath().getBounds().bottom }
            Group(scaleY = 1f - 0.88f * (shrunk - grown), pivotY = foot) { Draw(parts.last(), bar) }
        }
    }
}

@Composable
@VectorComposable
private fun Draw(part: VectorPath, outline: List<PathNode> = part.pathData) =
    Path(outline, fill = part.fill, fillAlpha = part.fillAlpha, pathFillType = part.pathFillType)

/** A path of several shapes as one list per shape. Each shape starts with a move. */
private fun oneByOne(nodes: List<PathNode>): List<List<PathNode>> {
    val starts = nodes.indices.filter { nodes[it] is PathNode.MoveTo } + nodes.size
    return starts.zipWithNext { from, to -> nodes.subList(from, to) }
}

private val FALL = CubicBezierEasing(0.5f, 0f, 0.8f, 0.5f)
