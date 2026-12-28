package gh.mutalib.sika

import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import gh.mutalib.sika.notify.CategoryPrompt
import gh.mutalib.sika.notify.MonthlyReport
import gh.mutalib.sika.ui.app.SikaApp
import gh.mutalib.sika.ui.splash.LocalLogoHandover
import gh.mutalib.sika.ui.splash.LogoHandover
import gh.mutalib.sika.ui.splash.SplashScreen
import gh.mutalib.sika.ui.theme.LocalSikaColors
import gh.mutalib.sika.ui.theme.LocalThemeRevealing
import gh.mutalib.sika.ui.theme.SikaTheme
import gh.mutalib.sika.ui.theme.ThemePreference
import gh.mutalib.sika.ui.theme.ThemeRevealHost
import java.time.YearMonth

/** One tag for the whole app, so `adb logcat -s Sika` shows everything and nothing else. */
const val TAG = "Sika"

class MainActivity : ComponentActivity() {

    /**
     * The row a cash-out notification asked us to open, or null.
     *
     * Held on the activity rather than inside the composable because it arrives on an
     * Intent, which is an activity-level event — and it must survive the case where Sika is
     * already running, where [onNewIntent] delivers it instead of [onCreate].
     */
    private val openRow = mutableStateOf<Long?>(null)

    /** The month a monthly-summary notification asked the report to open on, or null. */
    private val openMonth = mutableStateOf<YearMonth?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        // ⚠ **Before super.onCreate, always.** installSplashScreen() swaps the activity's
        // theme from Theme.Sika.Splash to Theme.Sika, and it has to do that before the window
        // is created or the app spends its whole life in the splash theme.
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        Log.i(TAG, "MainActivity started")
        openRow.value = rowIdFrom(intent)
        openMonth.value = monthFrom(intent)
        enableEdgeToEdge()

        // Holds Android's splash on screen until Compose has drawn its first frame, so the
        // handover lands on a picture rather than on an empty window.
        var composeDrawn = false
        val splashRemovals = mutableIntStateOf(0)
        val splashLeaving = mutableStateOf(false) // Sika's own splash starts moving on this
        splash.setKeepOnScreenCondition { !composeDrawn }

        // ⚠ **The seam is here, and this is what hides it.** Android's splash is blank, on the same
        // ground Sika's own opening starts from, so a short fade between them reads as one empty
        // screen that a portal then opens on.
        splash.setOnExitAnimationListener { provider ->
            splashLeaving.value = true
            provider.view.animate()
                .alpha(0f)
                .setDuration(180L)
                .withEndAction {
                    provider.remove()
                    // ⚠ **The splash library resets both system bars on its way out.** It repaints
                    // them from Theme.Sika and clears the icon flags set below, so in light mode the
                    // clock was white on white, and in dark mode the bars turned white whenever the
                    // phone itself was in light mode. Seen in screenshots 2026-12-22. It does this
                    // again inside remove(), so the repair has to come after that call.
                    enableEdgeToEdge()
                    splashRemovals.intValue++
                }
                .start()
        }

        setContent {
            // Loaded once, then held in composition. Saved on every change so the choice
            // survives a relaunch.
            var mode by rememberSaveable { mutableStateOf(ThemePreference.load(this)) }

            // ⚠ rememberSaveable, so a rotation does not replay the opening. The splash is for
            // arriving at Sika, not for every time the activity is rebuilt.
            var splashDone by rememberSaveable { mutableStateOf(false) }
            var swept by rememberSaveable { mutableStateOf(false) }

            ThemeRevealHost(
                mode = mode,
                onModeChange = { mode = it; ThemePreference.save(this, it) },
            ) { setMode ->
                SikaTheme(mode = mode, onModeChange = setMode) {
                    // ⚠ The status bar is drawn by Android, not by Sika, so the theme does not
                    // reach it on its own. Caught on the device 2026-09-01: in light mode the
                    // clock and the notification icons stayed white on a near-white page and
                    // were all but invisible. `isAppearanceLightStatusBars` asks the system for
                    // DARK glyphs — the flag is named for the background, not the icons, which
                    // is the easiest thing in this API to get backwards.
                    val darkIcons = !LocalSikaColors.current.isDark
                    val removals = splashRemovals.intValue
                    val revealing = LocalThemeRevealing.current
                    val view = LocalView.current
                    // ⚠ Held still while the ripple runs. Flipping the glyphs the instant the
                    // mode changes turns them dark over a screen that is still three-quarters
                    // light, which reads as a glitch in the middle of the effect.
                    LaunchedEffect(darkIcons, revealing, removals) {
                        if (revealing) return@LaunchedEffect
                        WindowCompat.getInsetsController(window, view).apply {
                            isAppearanceLightStatusBars = darkIcons
                            isAppearanceLightNavigationBars = darkIcons
                        }
                    }
                    LaunchedEffect(Unit) { composeDrawn = true }

                    val handover = remember { LogoHandover() }
                    CompositionLocalProvider(LocalLogoHandover provides handover) {
                        Box(Modifier.fillMaxSize()) {
                            SikaApp(openRow, openMonth, alreadySwept = swept, opening = !splashDone, onShown = { swept = true })
                            if (!splashDone) {
                                SplashScreen(
                                    appReady = swept,
                                    systemSplashLeaving = splashLeaving.value,
                                    onFinished = { splashDone = true },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Without setIntent the activity keeps reporting the Intent it was created with,
        // so a second notification tap would silently reopen the first row.
        setIntent(intent)
        openRow.value = rowIdFrom(intent)
        openMonth.value = monthFrom(intent)
    }

    private fun monthFrom(intent: Intent?): YearMonth? =
        intent?.getStringExtra(MonthlyReport.EXTRA_MONTH)
            ?.let { runCatching { YearMonth.parse(it) }.getOrNull() }

    private fun rowIdFrom(intent: Intent?): Long? =
        intent?.getLongExtra(CategoryPrompt.EXTRA_ROW_ID, -1L)?.takeIf { it > 0L }
}
