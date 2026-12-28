package gh.mutalib.sika.ui.splash

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp

/**
 * Everything that moves on the opening screen, and when.
 *
 * ```
 *    0ms  an empty screen. Its colour turns from Android's to the app's    320ms
 *  120ms  a thin line of light appears and opens into the portal           460ms
 *  560ms  the mark rises out of it and bounces once                        640ms
 *  940ms  the portal shuts under it                                        240ms
 * 1240ms  the mark shrinks a little and slides left                        420ms
 * 1420ms  the letters of the name pop up beside it, one every 70ms         520ms each
 * ```
 *
 * Mutalib's storyboard, agreed 2026-12-23 (`design-scratch/splash/story-dark.png`): *"the blue oval
 * space appears then the app logo comes from it, so at the beginning the app logo isn't there"*.
 * The line of words under the name in its last picture was dropped the same day, at his word: too
 * quick to read, shown on every launch, and Welcome says it anyway.
 *
 * ⚠ **The mark is never on screen before the portal is.** Until that day it started in the middle,
 * sank through the portal and came back up. He never asked for the sinking: it was there to hide
 * the logo Android's own splash had already shown. That splash is blank now (`Theme.Sika.Splash`).
 *
 * ⚠ **Don't tighten this to make it feel quicker.** The first version was about a third shorter
 * and his words were "that was very fast".
 */
internal class SplashMotion(letterCount: Int) {
    val ground = Animatable(0f)
    val portalOpen = Animatable(0f)
    /** How far the mark is below its resting place, in dp. It starts hidden inside the portal. */
    val markDrop = Animatable(MARK_TRAVEL)
    val markScale = Animatable(1f)
    /** 0 is the middle of the screen, 1 is its place beside the name. */
    val slide = Animatable(0f)
    /** One per letter: 0 is not there yet, 1 is landed, and a bounce goes past 1 and back. */
    val letters = List(letterCount) { Animatable(0f) }

    /**
     * Plays the whole opening and returns when the last thing has landed.
     *
     * ⚠ **Every wait is a `delayMillis`, never a `delay()`.** `delay()` runs on the real clock and
     * ignores the animation speed set in Android's developer options, so on a phone set slower the
     * mark came out before the portal had opened (filmed 2026-12-23).
     */
    suspend fun enter() = coroutineScope {
        launch { ground.animateTo(1f, tween(320, easing = LinearOutSlowInEasing)) }
        launch {
            portalOpen.animateTo(1f, tween(460, delayMillis = 120, easing = FastOutSlowInEasing))
            portalOpen.animateTo(0f, tween(240, delayMillis = 360, easing = FastOutSlowInEasing))
        }
        launch { markDrop.animateTo(0f, tween(640, delayMillis = 560, easing = BOUNCE_ONCE)) }
        launch {
            markScale.animateTo(1.045f, tween(300, delayMillis = 560, easing = ARRIVE))
            markScale.animateTo(1f, tween(140, easing = FastOutSlowInEasing))
        }
        launch { slide.animateTo(1f, tween(420, delayMillis = 1240, easing = FastOutSlowInEasing)) }
        letters.forEachIndexed { i, letter ->
            launch { letter.animateTo(1f, tween(520, delayMillis = 1420 + 70 * i, easing = BUBBLE)) }
        }
    }
}

/** Arrives quickly and settles gently, with no bounce. */
private val ARRIVE = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

/**
 * Goes a little too far and comes back, once. A fixed curve rather than a spring, because a
 * spring's bounce depends on how fast the mark was already moving when it started.
 */
private val BOUNCE_ONCE = CubicBezierEasing(0.22f, 1.28f, 0.32f, 1f)

/** Pops: about a fifth too big, then a touch too small, then still. */
private val BUBBLE = Easing { t -> if (t >= 1f) 1f else 1f - exp(-5f * t) * cos(3f * PI.toFloat() * t) }
