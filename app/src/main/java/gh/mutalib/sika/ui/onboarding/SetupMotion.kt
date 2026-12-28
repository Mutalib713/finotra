package gh.mutalib.sika.ui.onboarding

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.ui.animationsEnabled

// How the setup screens move. Mutalib's mix, 2026-12-27, from three he could play side by side:
// "combine bouncy and little screens". A screen's parts bounce in one after another, and once they
// have landed one small scene plays. The scenes are in WelcomeScene, LensScene and DoneMark.

/**
 * How long one setup screen has been up, in milliseconds. One clock for the whole screen, like
 * Home's entrance, so its parts can't drift out of step.
 *
 * ⚠ Read it while drawing (inside `graphicsLayer`, `drawBehind`) wherever possible. Read while
 * composing, it rebuilds that piece of the screen for every frame: go through [rememberPart] there.
 *
 * @param animated false when animations are switched off in Android's settings. The clock then
 * starts at its end, so everything is simply in place.
 * @param leaving 0 while the screen is up, 1 once it has gone.
 */
internal class SetupClock(
    val animated: Boolean = false,
    private val elapsed: () -> Float = { END },
    val leaving: () -> Float = { 0f },
) {
    /** How far along something is that starts at [at] and takes [lasts]: 0 before it, 1 after it. */
    fun part(at: Int, lasts: Int, easing: Easing = LinearEasing): Float =
        easing.transform(((elapsed() - at) / lasts).coerceIn(0f, 1f))

    fun past(at: Int): Boolean = elapsed() >= at

    companion object {
        /** The bell on the last screen is the last thing to stop. */
        const val END = 3_300f
    }
}

internal val LocalSetupClock = staticCompositionLocalOf { SetupClock() }

/**
 * @param run false while the app's opening is still playing over the first screen, or Welcome would
 * be over before anyone could see it.
 */
@Composable
internal fun rememberSetupClock(run: Boolean, leaving: State<Float>): SetupClock {
    val context = LocalContext.current
    val animated = remember { animationsEnabled(context) }
    // Saved, so turning the phone doesn't play the screen again.
    var played by rememberSaveable { mutableStateOf(!animated) }
    val elapsed = remember { Animatable(if (played) SetupClock.END else 0f) }
    LaunchedEffect(run) {
        if (!run || played) return@LaunchedEffect
        // Straight, because each part has its own easing and this would ease them twice.
        elapsed.animateTo(SetupClock.END, tween(SetupClock.END.toInt(), easing = LinearEasing))
        played = true
    }
    return remember(leaving) { SetupClock(animated, { elapsed.value }, { leaving.value }) }
}

/** [SetupClock.part] for reading while composing: only redone when the figure itself changes. */
@Composable
internal fun rememberPart(at: Int, lasts: Int, easing: Easing = LinearEasing): State<Float> {
    val clock = LocalSetupClock.current
    return remember(clock, at, lasts) { derivedStateOf { clock.part(at, lasts, easing) } }
}

/** One part of a screen, for things that don't take a modifier. [order] is its place in the queue. */
@Composable
internal fun Part(order: Int, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().arrives(LocalSetupClock.current, order), content = content)

/** Rises into place and goes a little too far before it settles. */
internal fun Modifier.arrives(clock: SetupClock, order: Int): Modifier {
    val at = 90 + order * 55
    return graphicsLayer {
        val landed = clock.part(at, 540, BOUNCE)
        alpha = clock.part(at, 140)
        translationY = (1f - landed) * 28.dp.toPx()
        scaleX = 0.9f + 0.1f * landed
        scaleY = scaleX
    }
}

/** Slides in from the right: the accounts the scan found. */
internal fun Modifier.slidesIn(clock: SetupClock, at: Int): Modifier = graphicsLayer {
    alpha = clock.part(at, 200)
    translationX = (1f - clock.part(at, 560, SMALL_BOUNCE)) * 80.dp.toPx()
}

/** Grows out of nothing, a little too big at first. */
internal fun Modifier.pops(clock: SetupClock, at: Int): Modifier = graphicsLayer {
    scaleX = 0.3f + 0.7f * clock.part(at, 520, BOUNCE)
    scaleY = scaleX
    alpha = clock.part(at, 180)
}

/** Passes through [values] at an even pace while [t] goes from 0 to 1, and stays on the last one. */
internal fun through(t: Float, vararg values: Float): Float {
    val place = t.coerceIn(0f, 1f) * (values.size - 1)
    val i = place.toInt().coerceAtMost(values.size - 2)
    return values[i] + (values[i + 1] - values[i]) * (place - i)
}

internal val BOUNCE = CubicBezierEasing(0.22f, 1.5f, 0.36f, 1f)
internal val SMALL_BOUNCE = CubicBezierEasing(0.22f, 1.25f, 0.36f, 1f)
/** Arrives quickly and settles gently, with no bounce. */
internal val SETTLE = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
internal val SMOOTH = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)
