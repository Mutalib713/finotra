/*
 * What stands between opening Sika and the app itself: setup on the first run, the SMS permission,
 * and reading the texts. Past those, MainScreens takes over.
 */
package gh.mutalib.sika.ui.app

import android.util.Log
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.TAG
import gh.mutalib.sika.data.BackupIo
import gh.mutalib.sika.notify.DailyNudge
import gh.mutalib.sika.notify.MonthlyReport
import gh.mutalib.sika.notify.TermAlert
import gh.mutalib.sika.sms.Sweeper
import gh.mutalib.sika.ui.animationsEnabled
import gh.mutalib.sika.ui.home.ACCRA
import gh.mutalib.sika.ui.home.LoadingState
import gh.mutalib.sika.ui.onboarding.AfterSetup
import gh.mutalib.sika.ui.onboarding.OnboardingFlow
import gh.mutalib.sika.ui.onboarding.OnboardingPrefs
import gh.mutalib.sika.ui.onboarding.SmsAccessScreen
import gh.mutalib.sika.ui.onboarding.hasSmsAccess
import gh.mutalib.sika.ui.settings.SettingsToast
import gh.mutalib.sika.ui.settings.Toast
import java.time.YearMonth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class Gate {
    /** First run: the seven setup screens. See ui/onboarding/OnboardingFlow.kt. */
    ONBOARDING,
    /** Set up, but SMS access is off and he has not said to go on without it. */
    NEEDS_PERMISSION,
    SWEEPING,
    READY,
}

/**
 * @param openRow the payment a notification asked for, cleared once it is open.
 * @param openMonth the month a monthly summary asked for, the same way.
 * @param alreadySwept true when this is a rebuild (a rotation, a theme change) of a screen that has
 *   already read the inbox. Review C10: every rotation used to re-read the whole inbox.
 * @param opening the app's opening is still playing on top of this.
 * @param onShown the screen behind the splash is worth showing.
 */
@Composable
internal fun SikaApp(
    openRow: MutableState<Long?>,
    openMonth: MutableState<YearMonth?>,
    alreadySwept: Boolean,
    opening: Boolean,
    onShown: () -> Unit,
) {
    val context = LocalContext.current
    val animated = remember { animationsEnabled(context) }

    // ⚠ Saved, because setup counts as finished once its last screen is up, and turning the phone
    // on that screen must not throw him out to Home.
    var settingUp by rememberSaveable { mutableStateOf(!OnboardingPrefs.done(context)) }
    // What the last setup screen was left by: Home, or one of the things it offers.
    var afterSetup by rememberSaveable { mutableStateOf(AfterSetup.HOME) }
    // He uses Sika without its texts: chosen in setup, or "Not now" on the access screen, which
    // only holds until Sika is next opened.
    var goWithoutSms by rememberSaveable { mutableStateOf(OnboardingPrefs.withoutSms(context)) }

    // ⚠ Onboarding outranks the permission gate, and it has to: the flow ASKS for the
    // permission itself, at a point where there is a reason to say yes. Letting the other gate
    // win would show the bare system dialog first and make the first screens pointless.
    var gate by remember {
        mutableStateOf(
            when {
                settingUp -> Gate.ONBOARDING
                !hasSmsAccess(context) && !goWithoutSms -> Gate.NEEDS_PERMISSION
                alreadySwept -> Gate.READY
                else -> Gate.SWEEPING
            },
        )
    }
    // Access just arrived. Setup moves on by itself; anywhere else his texts are read now.
    val sms = rememberSmsAccess {
        OnboardingPrefs.setWithoutSms(context, false)
        goWithoutSms = false
        if (gate != Gate.ONBOARDING) gate = Gate.SWEEPING
    }

    LaunchedEffect(gate) {
        if (gate != Gate.SWEEPING) return@LaunchedEffect
        // ⚠ Never the reason the app won't open. What is already in the ledger still shows,
        // and the next opening (or pulling down on Home) reads the texts again.
        try {
            Sweeper.sweep(context)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "opening: reading the texts failed", e)
        }
        gate = Gate.READY
    }
    // Setup and the permission screen are finished the moment they are drawn. READY is not: it says
    // so itself, once the ledger has been read out of the database as well as the inbox.
    LaunchedEffect(gate) { if (gate == Gate.ONBOARDING || gate == Gate.NEEDS_PERMISSION) onShown() }
    BookAlarms()

    when (gate) {
        Gate.ONBOARDING -> Setup(sms, opening) {
            afterSetup = it
            goWithoutSms = !sms.granted
            settingUp = false
            gate = Gate.SWEEPING
        }

        Gate.NEEDS_PERMISSION -> SmsAccessScreen(
            animated = animated,
            refused = sms.refused,
            onAllow = sms.askOrOpenSettings,
            onNotNow = {
                goWithoutSms = true
                gate = Gate.SWEEPING
            },
        )

        // A skeleton of the screen that is coming, not a spinner. See LoadingState.
        Gate.SWEEPING -> LoadingState(animated = animated)

        Gate.READY -> {
            MainScreens(sms, afterSetup, animated, openRow, openMonth, onShown)
            LaunchedEffect(Unit) { afterSetup = AfterSetup.HOME } // used once, just above
        }
    }
}

/** The setup screens, and restoring a backup from the first of them. */
@Composable
private fun Setup(sms: SmsAccess, opening: Boolean, onFinished: (AfterSetup) -> Unit) {
    val context = LocalContext.current
    val notifications = rememberNotificationAccess()
    val scope = rememberCoroutineScope()
    var restored by remember { mutableStateOf<String?>(null) }
    // Restoring is the whole reason someone reinstalling is here. Sending them through the rest of
    // the flow first would mean re-labelling by hand before finding the file that had it all.
    val restore = rememberRestorePicker { file ->
        scope.launch {
            val r = BackupIo.import(context, file)
            restored = r.error ?: when {
                r.changedNothing -> "That file held nothing new."
                else -> "Restored ${r.added} transactions and ${r.labels} labels."
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        OnboardingFlow(
            smsGranted = sms.granted,
            smsRefused = sms.refused,
            notificationsOn = notifications.on,
            opening = opening,
            onRequestSms = sms.ask,
            onNotifications = notifications.change,
            onRestore = restore,
            onFinished = onFinished,
        )
        // ⚠ Drawn OVER the flow rather than replacing it: importing is a detour, and someone who
        // restored still has the rest of the first run to finish.
        restored?.let { message ->
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 26.dp, vertical = 100.dp),
            ) {
                SettingsToast(Toast(message)) { restored = null }
            }
        }
    }
}

/**
 * Re-booked on every launch rather than once ever. Alarms do not survive a reinstall, a "force stop",
 * or Android reclaiming them, and re-setting one that already exists is free — the PendingIntent
 * matches and simply replaces it.
 */
@Composable
private fun BookAlarms() {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        DailyNudge.schedule(context, ACCRA)
        MonthlyReport.schedule(context, ACCRA)
        TermAlert.schedule(context, ACCRA)
        // ⚠ A 1st that passed while the phone was off or Sika was force-stopped: the line
        // above has booked NEXT month, so this is the only thing that still owes the summary.
        withContext(Dispatchers.IO) { MonthlyReport.catchUp(context, ACCRA) }
    }
}
