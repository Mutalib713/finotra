package gh.mutalib.sika.ui.settings

import gh.mutalib.sika.data.TermEntity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import gh.mutalib.sika.ui.Aura
import gh.mutalib.sika.ui.count
import gh.mutalib.sika.sms.LastRead
import gh.mutalib.sika.ui.theme.LocalSetThemeMode
import gh.mutalib.sika.ui.theme.LocalThemeMode
import gh.mutalib.sika.ui.theme.TextPrimary

/** Where Settings can send you. Kept here so MainActivity has one thing to switch on. */
enum class SettingsRoute { ROOT, CATEGORIES, MONEY_IN_LABELS, RULES, REVIEW, SEMESTERS, PAST_REPORTS, ACCOUNTS, READING_RULES }

/**
 * Settings.
 *
 * ⚠ **The state line at the top is one line, on Mutalib's instruction** — he asked for a
 * state "but not too big" after seeing a variant that opened with a full card. It earns its
 * place because Settings is where you go when you are not sure the app is working, and that
 * question deserves an answer above the fold rather than three taps in.
 *
 * ⚠ **No entrance animation here, unlike Home.** That one plays on a cold start, on the
 * screen you land on. Replaying it on a tab you chose deliberately turns a pleasure into a
 * wait — the same reasoning that made Home's play once per process.
 */
@Composable
fun SettingsScreen(
    state: SettingsState,
    /** The semester list, which the Semester row and its warning read (review S8). */
    terms: List<TermEntity>,
    smsGranted: Boolean,
    /** Asks for SMS access, or opens Android's page once it is on or was refused. */
    onSmsAccess: () -> Unit,
    /** PLAN T2: the newest money text Sika has seen, so a silent stall is visible. */
    lastRead: LastRead.Snapshot,
    busy: Boolean,
    animated: Boolean,
    onRoute: (SettingsRoute) -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
    /** Fires tonight's reminder now, with today's real count. See [ReadingSection]. */
    onTestNudge: () -> Unit,
    /** PLAN I1: the money-in switch, off by default, and what flipping it does. */
    labelMoneyIn: Boolean,
    onLabelMoneyIn: (Boolean) -> Unit,
    /** How many senders are read. */
    accountsRead: Int,
    /** How many wordings he has taught, on "Fix this reading". */
    readingRules: Int,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize()) {
        Aura(animated = animated)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 50.dp, bottom = 150.dp),
        ) {
            item {
                Text("Settings", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
                Spacer(Modifier.height(12.dp))
                StateLine(state, smsGranted)
                if (smsGranted) {
                    Spacer(Modifier.height(4.dp))
                    NewestLine(lastRead)
                }
                Spacer(Modifier.height(14.dp))
            }
            item { AppearanceCard() }
            item { YouSection(terms, onRoute) }
            item { ReadingSection(smsGranted, onSmsAccess, onTestNudge) }
            item {
                DataSection(state, accountsRead, readingRules, labelMoneyIn, onLabelMoneyIn, busy, onRoute, onExport, onImport)
            }
            item { About() }
        }
    }
}

@Composable
private fun AppearanceCard() {
    val mode = LocalThemeMode.current
    val setMode = LocalSetThemeMode.current
    var choosing by remember { mutableStateOf(false) }
    // ⚠ The ripple starts at this ROW, not at the dialog that opens from it. A dialog is a separate
    // window, so it is not in the snapshot the effect is drawn from, and by the time the animation
    // runs it has already closed. The row is where the eye was before and after.
    var centre by remember { mutableStateOf<Offset?>(null) }
    SettingsCard {
        SettingsRow(
            icon = themeIcon(mode),
            title = "Appearance",
            modifier = Modifier.onGloballyPositioned { centre = it.boundsInWindow().center },
            onClick = { choosing = true },
        ) { ValueAndChevron(mode.label) }
    }
    if (choosing) {
        AppearanceDialog(
            current = mode,
            onPick = {
                setMode(it, centre)
                choosing = false
            },
            onDismiss = { choosing = false },
        )
    }
}
