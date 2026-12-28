package gh.mutalib.sika.ui.onboarding

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R
import gh.mutalib.sika.ui.theme.Accent
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The tick on the last screen: a ring draws itself round it, the tick is written, a few dots fly out. */
@Composable
internal fun DoneMark() {
    val clock = LocalSetupClock.current
    val colour = Accent
    val measure = remember { PathMeasure() }
    Box(
        Modifier.drawBehind {
            ring(measure, colour, drawn = clock.part(200, 600, SMOOTH), gone = clock.part(800, 400))
            dots(colour, clock.part(760, 640, SETTLE))
        },
        contentAlignment = Alignment.Center,
    ) {
        IconTile(R.drawable.ic_check, Modifier.pops(clock, 140), size = 72.dp, glyph = 34.dp, moving = Modifier.writtenIn { clock.part(520, 360, SMOOTH) })
    }
}

private fun DrawScope.ring(measure: PathMeasure, colour: Color, drawn: Float, gone: Float) {
    if (drawn <= 0f || gone >= 1f) return
    val round = Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size).inflate(8.dp.toPx()), CornerRadius(30.dp.toPx()))) }
    val soFar = Path()
    measure.setPath(round, forceClosed = false)
    measure.getSegment(0f, measure.length * drawn, soFar)
    drawPath(soFar, colour, alpha = 1f - gone, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
}

private fun DrawScope.dots(colour: Color, out: Float) {
    if (out <= 0f || out >= 1f) return
    repeat(8) { i ->
        val angle = (i * 45 + 22) * PI.toFloat() / 180f
        val far = (36 + 40 * out).dp.toPx()
        drawCircle(colour, radius = (3.5f - 2f * out).dp.toPx(), center = center + Offset(cos(angle), sin(angle)) * far, alpha = 1f - out)
    }
}

/** Shows the picture from the left as [progress] goes from 0 to 1, the way a tick is written. */
private fun Modifier.writtenIn(progress: () -> Float) = drawWithContent {
    clipRect(right = size.width * progress()) { this@drawWithContent.drawContent() }
}
