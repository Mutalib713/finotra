package gh.mutalib.sika.ui.onboarding

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import gh.mutalib.sika.accounts.FindFlow
import gh.mutalib.sika.ui.Aura
import gh.mutalib.sika.ui.accounts.FindViewModel
import gh.mutalib.sika.ui.settings.openAppSettings

/**
 * First run, start to finish: the seven screens of board E, which Mutalib agreed on 2026-12-23.
 * Which screen follows which is in [OnboardingSteps]; each screen is its own file.
 *
 * ⚠ **Nothing about his accounts is stored until "About you" is answered.** Only then are his
 * ticks saved and his texts read. So he can go back and untick an account without its payments
 * already sitting in the ledger, and his name is known in time to spot money he sent himself.
 *
 * @param smsRefused he answered Android's SMS question with a no.
 * @param opening the app's opening is still playing over the first screen.
 * @param onFinished called once, with what to open first.
 */
@Composable
fun OnboardingFlow(
    smsGranted: Boolean,
    smsRefused: Boolean,
    notificationsOn: Boolean,
    opening: Boolean,
    onRequestSms: () -> Unit,
    onNotifications: () -> Unit,
    onRestore: () -> Unit,
    onFinished: (AfterSetup) -> Unit,
) {
    val context = LocalContext.current
    val finder: FindViewModel = viewModel()
    val latest by finder.state.collectAsStateWithLifecycle()
    // Saved, so a rotation, or a call that makes Android close Sika, doesn't start setup again.
    var step by rememberSaveable { mutableStateOf(OnboardingSteps.first(OnboardingPrefs.tourSeen(context))) }
    var byHand by rememberSaveable { mutableStateOf(false) }
    var about by rememberSaveable {
        mutableStateOf(
            AboutYou(
                name = OnboardingPrefs.name(context).orEmpty(),
                student = true.takeIf { OnboardingPrefs.isStudent(context) },
                start = OnboardingPrefs.termStart(context),
                end = OnboardingPrefs.termEnd(context),
            ),
        )
    }
    // He tapped "Allow SMS access" and Android is asking.
    var waiting by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(smsGranted, waiting) {
        if (smsGranted && waiting) {
            waiting = false
            if (step == OnboardingStep.FIND) step = OnboardingStep.SCANNING
        }
    }
    LaunchedEffect(step, latest.step) {
        val next = OnboardingSteps.follow(step, latest.step, byHand)
        when {
            next != step -> step = next
            step == OnboardingStep.SCANNING && latest.step == FindFlow.Step.INTRO -> finder.scan(setup = true)
        }
    }

    fun toFind() {
        OnboardingPrefs.setTourSeen(context, true)
        step = OnboardingStep.FIND
    }

    fun scanAgain() {
        finder.toIntro()
        step = OnboardingStep.SCANNING
    }

    fun finishQuestions(keep: Boolean) {
        if (keep) about.save(context)
        finder.save(setup = true)
        OnboardingPrefs.setWithoutSms(context, byHand)
        // From here on every answer is stored, so closing Sika on the last screen counts as finished.
        OnboardingPrefs.setDone(context, true)
        step = OnboardingStep.ALL_SET
    }

    val behind = OnboardingSteps.back(step, byHand)
    BackHandler(enabled = behind != null) {
        if (behind == OnboardingStep.FIND) finder.toIntro()
        if (behind != null) step = behind
    }

    val screen: @Composable (OnboardingStep) -> Unit = { shown ->
        val find = lastWhile(shown == step, latest)
        when (shown) {
            OnboardingStep.WELCOME -> WelcomeScreen(onNext = { step = OnboardingStep.FEATURES }, onRestore = onRestore)
            OnboardingStep.FEATURES -> FeaturesScreen(onNext = ::toFind)
            OnboardingStep.FIND -> FindScreen(
                granted = smsGranted,
                refused = smsRefused,
                onAllow = {
                    byHand = false
                    waiting = true
                    if (!smsGranted) onRequestSms()
                },
                onOpenSettings = { openAppSettings(context) },
                onByHand = {
                    byHand = true
                    waiting = false
                    step = OnboardingStep.ABOUT
                },
            )
            OnboardingStep.SCANNING -> ScanningScreen(find.progress, onStop = finder::stopScan)
            OnboardingStep.FOUND -> FoundScreen(
                find,
                onTick = finder::tick,
                onRename = finder::rename,
                onIdentify = finder::identify,
                onScanAgain = ::scanAgain,
                onNext = { step = OnboardingStep.ABOUT },
            )
            OnboardingStep.ABOUT -> AboutScreen(
                about,
                onChange = { about = it },
                onNext = { finishQuestions(keep = true) },
                onSkip = { finishQuestions(keep = false) },
            )
            OnboardingStep.ALL_SET -> {
                val accounts by finder.accounts.collectAsStateWithLifecycle()
                AllSetScreen(
                    scan = find.step,
                    connected = accounts.connected,
                    imported = accounts.imported,
                    smsOff = !smsGranted,
                    notificationsOn = notificationsOn,
                    onNotifications = onNotifications,
                    onFinished = {
                        finder.leave()
                        onFinished(it)
                    },
                )
            }
        }
    }

    val change = updateTransition(step, label = "setup")
    Box(Modifier.fillMaxSize()) {
        Aura(animated = true)
        change.AnimatedContent(
            // While one screen makes way for the next, taps do nothing: the second tap of a double
            // tap would land on a button he hasn't seen yet.
            modifier = if (change.isRunning) Modifier.ignoresTaps() else Modifier,
            // Nothing for Compose to do here. Each screen moves its own parts (SetupMotion.kt).
            transitionSpec = { EnterTransition.None togetherWith ExitTransition.None using null },
        ) { shown ->
            val side = if (change.targetState < shown) 1f else -1f // back goes the other way
            val leaving = transition.animateFloat({ tween(200, easing = SMOOTH) }, label = "leaving") { if (it == EnterExitState.PostExit) side else 0f }
            CompositionLocalProvider(LocalSetupClock provides rememberSetupClock(run = !opening, leaving)) {
                screen(shown)
            }
        }
    }
}

/**
 * [value] while [here], and the last one it had after that. Going back throws the scan away, and
 * the results would say "The scan didn't finish" while they slide off the screen.
 */
@Composable
private fun <T> lastWhile(here: Boolean, value: T): T {
    val kept = remember { mutableStateOf(value) }
    if (here) kept.value = value
    return kept.value
}

private fun Modifier.ignoresTaps() = pointerInput(Unit) {
    awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
}

/** Kept only on Continue. The dates belong to a Yes, so a No also clears them. */
private fun AboutYou.save(context: Context) {
    OnboardingPrefs.setName(context, name)
    OnboardingPrefs.setStudent(context, student == true)
    OnboardingPrefs.setTerm(context, start.takeIf { student == true }, end.takeIf { student == true })
}
