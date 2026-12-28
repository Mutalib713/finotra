package gh.mutalib.sika.ui.splash

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import gh.mutalib.sika.R
import gh.mutalib.sika.ui.animationsEnabled
import gh.mutalib.sika.ui.theme.Bg
import kotlinx.coroutines.delay

/**
 * The opening screen: a portal opens on an empty screen, the mark comes out of it and slides left,
 * and the name bounces in beside it. `SplashMotion` has the timing, `SplashMark` and `SplashName`
 * the drawing.
 *
 * **It is not a second splash.** Android 12 and up shows one for every app, and nothing can come
 * before it. `Theme.Sika.Splash` leaves that one blank, in the colour this screen starts on, so
 * the two look like one empty screen.
 *
 * **It ends inside the next screen.** On the first run that is Welcome, which has the same logo
 * higher up, so the logo glides there ([LogoHandover]). Any other screen is faded into.
 *
 * **It also covers a wait.** Sika reads the money texts on every launch, and this stays up until
 * that is done, so nobody lands on a half-built screen.
 */
@Composable
fun SplashScreen(
    /** False while the ledger is still being read. */
    appReady: Boolean,
    /** True once Android's own splash has begun to fade. Nothing moves before that. */
    systemSplashLeaving: Boolean,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val animated = remember { animationsEnabled(context) }
    val motion = remember { SplashMotion(SPLASH_NAME.length) }
    val leaving = remember { Animatable(0f) }
    val welcome = LocalLogoHandover.current
    var moving by remember { mutableStateOf(false) }
    var entered by remember { mutableStateOf(false) }

    // ⚠ On a slow start the animation used to run underneath Android's splash, so by the time that
    // faded the portal had been and gone (recorded 2026-12-23). The time limit is for a launch
    // where Android shows no splash and so never says it is leaving; without it Sika would sit on
    // an empty screen for good.
    LaunchedEffect(systemSplashLeaving) {
        if (!systemSplashLeaving) delay(HANDOVER_LIMIT)
        moving = true
    }
    // Its own effect, so that Android's splash leaving late can't start the opening again halfway.
    LaunchedEffect(moving) {
        if (!moving) return@LaunchedEffect
        // This is the biggest movement in the app, so with animations switched off in Android's
        // settings none of it plays.
        if (!animated) return@LaunchedEffect onFinished()
        motion.enter()
        entered = true
    }
    LaunchedEffect(appReady, entered) {
        if (!appReady || !entered) return@LaunchedEffect
        delay(REST)
        welcome.carried = welcome.place != null
        leaving.animateTo(1f, tween(if (welcome.carried) GLIDE else FADE))
        welcome.carried = false
        onFinished()
    }

    // ⚠ Android picks its splash's colour from the PHONE's light or dark setting, before any of
    // Sika's code runs, so it can't know Sika itself is set to the other one. Starting on the same
    // colour and turning into the app's makes that look intended instead of a flash.
    val systemGround = remember { Color(ContextCompat.getColor(context, R.color.bg)) }
    val appGround = Bg

    Box(
        modifier
            .fillMaxSize()
            .pointerInput(Unit) {} // or a tap would press a button of the screen underneath
            .graphicsLayer { alpha = if (welcome.carried) 1f else 1f - leaving.value }
            .drawBehind {
                drawRect(lerp(systemGround, appGround, motion.ground.value), alpha = if (welcome.carried) 1f - leaving.value else 1f)
            }
            // The logo on its way up to where Welcome has it.
            .graphicsLayer {
                val way = welcome.place?.takeIf { welcome.carried }?.minus(size.center) ?: Offset.Zero
                translationX = way.x * leaving.value
                translationY = way.y * leaving.value
            },
        contentAlignment = Alignment.Center,
    ) {
        // The mark comes up in the exact middle. It moves over only by being drawn elsewhere, so the
        // name can't push it around.
        var nameWidth by remember { mutableIntStateOf(0) }
        Box(
            Modifier.graphicsLayer {
                translationX = -motion.slide.value * (NAME_GAP.toPx() + nameWidth) / 2
                scaleX = 1f - (1f - MARK_BESIDE_NAME / MARK_DISC) * motion.slide.value
                scaleY = scaleX
            },
        ) {
            SplashMark(
                drop = { motion.markDrop.value },
                scale = { motion.markScale.value },
                portalOpen = { motion.portalOpen.value },
            )
        }
        SplashName(
            landed = { motion.letters[it].value },
            modifier = Modifier
                .offset(x = (MARK_BESIDE_NAME + NAME_GAP) / 2)
                .onSizeChanged { nameWidth = it.width },
        )
    }
}

/** How long to wait for Android's splash to say it is leaving before starting anyway. */
private const val HANDOVER_LIMIT = 1000L

/** A moment to read the finished picture before it goes. */
private const val REST = 250L

/** Up to Welcome's logo, with the rest of Welcome appearing around it. */
private const val GLIDE = 460

/** Into any other screen. */
private const val FADE = 260
