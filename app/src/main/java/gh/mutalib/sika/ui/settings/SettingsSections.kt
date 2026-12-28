/*
 * The three groups of rows on the Settings screen: you, reading your messages, and your data.
 */
package gh.mutalib.sika.ui.settings

import android.content.Context
import gh.mutalib.sika.data.Terms
import gh.mutalib.sika.data.TermEntity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import gh.mutalib.sika.R
import gh.mutalib.sika.notify.NotificationPrefs
import androidx.compose.ui.graphics.Color
import gh.mutalib.sika.ui.count
import gh.mutalib.sika.ui.home.ACCRA
import gh.mutalib.sika.ui.onboarding.OnboardingPrefs
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.Danger
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import gh.mutalib.sika.ui.theme.Warn

@Composable
internal fun YouSection(terms: List<TermEntity>, onRoute: (SettingsRoute) -> Unit) {
    val context = LocalContext.current
    // Held here rather than read straight from the prefs, so changing it updates the row under
    // your thumb instead of on the next visit.
    var ownerName by remember { mutableStateOf(OnboardingPrefs.name(context)) }
    var renaming by remember { mutableStateOf(false) }
    val offered = Terms.offered(remember { OnboardingPrefs.isStudent(context) }, terms)
    val today = LocalDate.now(ACCRA)
    val term = remember(terms) { Terms.currentOrLast(terms, today) }
    val last = terms.maxByOrNull { it.endExclusiveDay }?.takeIf { !today.isBefore(it.endExclusive) }

    SectionLabel("YOU")
    SettingsCard {
        SettingsRow(
            icon = R.drawable.ic_message,
            title = "Your name",
            subtitle = ownerName ?: "Not set — the greeting says the time of day",
            onClick = { renaming = true },
        ) { Chevron() }
        RowDivider()
        SettingsRow(
            icon = R.drawable.ic_calendar,
            title = "Semester",
            subtitle = termSubtitle(offered, term, terms.size),
            tint = if (last != null) Warn else TextMuted,
            onClick = { onRoute(SettingsRoute.SEMESTERS) },
        ) { Chevron() }
    }
    if (last != null) {
        Spacer(Modifier.height(10.dp))
        SemesterOver(last)
    }

    if (renaming) {
        NameDialog(
            initial = ownerName,
            onSave = {
                OnboardingPrefs.setName(context, it)
                ownerName = it
                renaming = false
            },
            onDismiss = { renaming = false },
        )
    }
}

/**
 * ⚠ A semester that has finished keeps reporting on itself. Every figure in that view stays correct
 * about the wrong stretch of time, which is the kind of wrong nobody spots.
 */
@Composable
private fun SemesterOver(last: TermEntity) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Warn.copy(alpha = 0.10f))
            .padding(12.dp),
    ) {
        Icon(painterResource(R.drawable.ic_warning), contentDescription = null, tint = Warn, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(9.dp))
        Column {
            Text(
                "Your last semester ended on " + last.endExclusive.minusDays(1).format(SHORT_DATE) + ".",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                "Add the next one under Semester when you know its dates.",
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
            )
        }
    }
}

/**
 * What Sika tells him, and whether it may read at all.
 *
 * ⚠ Each title is a promise, so it is named for what the code really does: "Ask what a cash-out was
 * for" became "a payment", and "Semester ending" became "Semester summary", after Mutalib read them
 * and expected something else (2026-09-04 and 2026-09-06).
 *
 * @param onTestNudge ⚠ tapping the end-of-day row sends tonight's reminder now. The reminder had never
 *   once arrived, and a 9pm alarm takes a day per attempt to test. If a notification appears,
 *   everything after the alarm works; if nothing does, the count or the channel is the suspect.
 */
@Composable
internal fun ReadingSection(smsGranted: Boolean, onSmsAccess: () -> Unit, onTestNudge: () -> Unit) {
    SectionLabel("READING YOUR MESSAGES")
    SettingsCard {
        SwitchRow(
            R.drawable.ic_wallet, "Ask what a payment was for", "The moment it lands, when nothing could name it",
            NotificationPrefs::categoryPrompt, NotificationPrefs::setCategoryPrompt,
        )
        RowDivider()
        SwitchRow(
            R.drawable.ic_clock, "Remind me at the end of the day", "Only when something is still unlabelled",
            NotificationPrefs::endOfDay, NotificationPrefs::setEndOfDay,
            hint = "Tap to send tonight's reminder now",
            onClick = onTestNudge,
        )
        RowDivider()
        SwitchRow(
            R.drawable.ic_calendar, "Monthly summary", "On the 1st, for the month just gone",
            NotificationPrefs::monthly, NotificationPrefs::setMonthly,
        )
        RowDivider()
        SwitchRow(
            R.drawable.ic_calendar, "Semester summary", "A week before one ends, and the total when it does",
            NotificationPrefs::termEnd, NotificationPrefs::setTermEnd,
        )
        RowDivider()
        SwitchRow(
            R.drawable.ic_warning, "Tell me when a balance doesn't tally", "The moment money moves with no message to explain it",
            NotificationPrefs::gapAlert, NotificationPrefs::setGapAlert,
        )
        RowDivider()
        SwitchRow(
            R.drawable.ic_wallet, "Tell me when I near a limit", "At 80% of a category's monthly limit, and at 100%",
            NotificationPrefs::budget, NotificationPrefs::setBudget,
        )
        RowDivider()
        // ⚠ Always tappable: granted, it once did nothing while looking like every row around it, and
        // Mutalib reported "SMS access is not working". Last, because it is status, not a setting. No
        // switch, and there cannot be one: only Android can turn it on or off.
        SettingsRow(
            icon = R.drawable.ic_message,
            title = "SMS access",
            subtitle = if (smsGranted) "Finotra reads the senders in Your accounts, no others" else "Without it Finotra only has what you type",
            hint = "Tap to check in Android settings".takeIf { smsGranted },
            tint = if (smsGranted) TextMuted else Danger,
            onClick = onSmsAccess,
        ) { StatusPill(if (smsGranted) "Allowed" else "Turn on", if (smsGranted) Accent else Danger) }
    }
}

/** A row whose switch is kept in [NotificationPrefs]. */
@Composable
private fun SwitchRow(
    icon: Int,
    title: String,
    subtitle: String,
    read: (Context) -> Boolean,
    write: (Context, Boolean) -> Unit,
    hint: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    var on by remember { mutableStateOf(read(context)) }
    fun change(now: Boolean) {
        on = now
        write(context, now)
    }
    // Tapping the words does the same as the switch, unless the row has something of its own to do.
    SettingsRow(icon = icon, title = title, subtitle = subtitle, hint = hint, onClick = onClick ?: { change(!on) }) {
        SettingsSwitch(on, onChange = ::change)
    }
}

@Composable
internal fun DataSection(
    state: SettingsState,
    accountsRead: Int,
    readingRules: Int,
    labelMoneyIn: Boolean,
    onLabelMoneyIn: (Boolean) -> Unit,
    busy: Boolean,
    onRoute: (SettingsRoute) -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
) {
    SectionLabel("YOUR DATA")
    SettingsCard {
        // Whose texts are read comes first, because everything below comes from it.
        DoorRow(
            R.drawable.ic_wallet, "Your accounts",
            when (accountsRead) {
                0 -> "None are read. Switch one on"
                1 -> "Reading 1. Find more, rename or switch it off"
                else -> "Reading $accountsRead. Find more, rename or switch one off"
            },
        ) { onRoute(SettingsRoute.ACCOUNTS) }
        RowDivider()
        DoorRow(R.drawable.ic_report, "Past reports", "Every year, semester and month on record") {
            onRoute(SettingsRoute.PAST_REPORTS)
        }
        RowDivider()
        DoorRow(R.drawable.ic_tag, "Categories", categoriesSubtitle(state)) { onRoute(SettingsRoute.CATEGORIES) }
        RowDivider()
        // Off, money arriving is just "money in". On, it gets its own short list, which never mixes
        // with the spending categories.
        SettingsRow(
            icon = R.drawable.ic_cat_money_in,
            title = "Label money in",
            subtitle = "Allowance, family, refunds: a list of its own",
            onClick = { onLabelMoneyIn(!labelMoneyIn) },
        ) { SettingsSwitch(labelMoneyIn) { onLabelMoneyIn(it) } }
        if (labelMoneyIn) {
            RowDivider()
            DoorRow(R.drawable.ic_tag, "Money-in labels", categoriesSubtitle(state.copy(categories = state.moneyInCategories))) {
                onRoute(SettingsRoute.MONEY_IN_LABELS)
            }
        }
        RowDivider()
        // ⚠ These two are not the same: the first fills in a CATEGORY for a shop, the second reads a
        // sender's TEXT. "Learned rules" was the first one's name, and it was named for the code.
        DoorRow(R.drawable.ic_stamp, "Automatic labels", rulesSubtitle(state.rulesCount)) { onRoute(SettingsRoute.RULES) }
        RowDivider()
        DoorRow(
            R.drawable.ic_message, "Reading rules",
            when (readingRules) {
                0 -> "How to read a sender's texts, once you fix one"
                1 -> "1 wording you taught Finotra to read"
                else -> "$readingRules wordings you taught Finotra to read"
            },
        ) { onRoute(SettingsRoute.READING_RULES) }
        RowDivider()
        // Always shown: when the queue is empty the screen behind it is the good news.
        DoorRow(
            R.drawable.ic_inbox, "Messages Finotra couldn't read", reviewSubtitle(state.needsReview),
            tint = if (state.needsReview > 0) Warn else TextMuted,
        ) { onRoute(SettingsRoute.REVIEW) }
        RowDivider()
        DoorRow(
            R.drawable.ic_download, "Export everything",
            if (busy) "Working…" else count(state.transactions, "transaction") + " and every label, as CSV",
            onClick = if (busy) null else onExport,
        )
        RowDivider()
        DoorRow(
            R.drawable.ic_upload, "Restore from a file", "Puts your labels back after a reinstall",
            onClick = if (busy) null else onImport,
        )
    }
}

/** A row that opens something. */
@Composable
private fun DoorRow(icon: Int, title: String, subtitle: String, tint: Color = TextMuted, onClick: (() -> Unit)?) {
    SettingsRow(icon = icon, title = title, subtitle = subtitle, tint = tint, onClick = onClick) { Chevron() }
}
