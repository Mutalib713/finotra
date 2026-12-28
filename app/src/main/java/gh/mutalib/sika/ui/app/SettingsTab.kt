/*
 * The Settings tab: Settings itself, and the screens its rows lead to.
 */
package gh.mutalib.sika.ui.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import gh.mutalib.sika.data.TermEntity
import gh.mutalib.sika.data.Terms
import gh.mutalib.sika.notify.DailyNudge
import gh.mutalib.sika.ui.Tab
import gh.mutalib.sika.ui.accounts.ReadingRulesScreen
import gh.mutalib.sika.ui.accounts.YourAccountsScreen
import gh.mutalib.sika.ui.home.ACCRA
import gh.mutalib.sika.ui.report.PastReportsScreen
import gh.mutalib.sika.ui.settings.CategoriesScreen
import gh.mutalib.sika.ui.settings.LearnedRulesScreen
import gh.mutalib.sika.ui.settings.ReviewQueueScreen
import gh.mutalib.sika.ui.settings.SemestersScreen
import gh.mutalib.sika.ui.settings.SettingsRoute
import gh.mutalib.sika.ui.settings.SettingsScreen
import gh.mutalib.sika.ui.settings.TermEditor
import gh.mutalib.sika.ui.settings.openAppSettings
import kotlinx.coroutines.launch

@Composable
internal fun SettingsTab(nav: Nav, models: Models, shown: Shown, sms: SmsAccess, files: BackupFiles, animated: Boolean) {
    val vm = models.settings
    when (nav.settingsRoute) {
        SettingsRoute.ROOT -> SettingsRoot(nav, models, shown, sms, files, animated)

        SettingsRoute.CATEGORIES -> CategoriesScreen(
            state = shown.settings,
            animated = animated,
            onBack = nav::back,
            onHide = vm::setHidden,
            onDelete = vm::deleteMany,
            onAdd = { vm.add(it) },
            onSetLimit = vm::setLimit,
        )

        // The same screen, over the money-in list.
        SettingsRoute.MONEY_IN_LABELS -> CategoriesScreen(
            state = shown.settings.copy(categories = shown.settings.moneyInCategories),
            animated = animated,
            onBack = nav::back,
            onHide = vm::setHidden,
            onDelete = vm::deleteMany,
            onAdd = { vm.add(it, forMoneyIn = true) },
            moneyIn = true,
        )

        SettingsRoute.REVIEW -> ReviewQueueScreen(
            queue = shown.reviewQueue,
            setAside = vm.setAside.now(),
            onShowSetAside = vm::loadSetAside,
            animated = animated,
            onBack = nav::back,
        )

        SettingsRoute.SEMESTERS -> Semesters(shown.terms, models, animated, onBack = nav::back)

        // ⚠ Opening one LEAVES Settings for the Report tab, and resets the route,
        // so coming back to Settings lands on Settings rather than this list.
        SettingsRoute.PAST_REPORTS -> PastReportsScreen(
            reports = models.report.pastReports.now(),
            animated = animated,
            backLabel = "Back to Settings",
            onBack = nav::back,
            onOpen = {
                models.report.show(it)
                nav.go(Tab.Report)
            },
        )

        SettingsRoute.ACCOUNTS -> YourAccountsScreen(
            accounts = shown.accounts,
            senders = shown.senders,
            lines = models.lines,
            animated = animated,
            onBack = nav::back,
            onDiscover = { nav.finding = true },
            onDescribe = models.find::describe,
            onReading = models.find::setReading,
        )

        SettingsRoute.READING_RULES -> ReadingRulesScreen(
            rules = shown.readingRules,
            busy = models.fix.busy.now(),
            animated = animated,
            onBack = nav::back,
            onEnabled = models.fix::setEnabled,
            onDelete = models.fix::delete,
        )

        SettingsRoute.RULES -> LearnedRulesScreen(
            rules = shown.rules,
            animated = animated,
            onBack = nav::back,
            onForget = vm::forget,
        )
    }
}

@Composable
private fun SettingsRoot(nav: Nav, models: Models, shown: Shown, sms: SmsAccess, files: BackupFiles, animated: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    SettingsScreen(
        state = shown.settings,
        terms = shown.terms,
        smsGranted = sms.granted,
        onSmsAccess = if (sms.granted) ({ openAppSettings(context) }) else sms.askOrOpenSettings,
        lastRead = shown.lastRead,
        busy = models.settings.busy.now(),
        animated = animated,
        onRoute = { nav.settingsRoute = it },
        onExport = files.export,
        onImport = files.import,
        // ⚠ **The real 9pm path, not a stand-in.** `fireNow` is what the alarm's receiver calls, so a
        // notification appearing here means the count, the channel and the permission are all fine
        // and the alarm is the only thing left to suspect. Nothing appearing points the other way.
        onTestNudge = { scope.launch { DailyNudge.fireNow(context, ACCRA) } },
        labelMoneyIn = shown.labelMoneyIn,
        onLabelMoneyIn = models.settings::setLabelMoneyIn,
        accountsRead = shown.accounts.builtIn.size + shown.accounts.added.size,
        readingRules = shown.readingRules.size,
    )
}

/**
 * ⚠ Adding opens the editor on a BLANK draft rather than inserting a row first. A semester that
 * appears in the list the instant you tap "+", already named and dated, is three decisions made on
 * your behalf before you have made one.
 */
@Composable
private fun Semesters(terms: List<TermEntity>, models: Models, animated: Boolean, onBack: () -> Unit) {
    var editing by remember { mutableStateOf<TermEntity?>(null) }
    SemestersScreen(
        terms = terms,
        animated = animated,
        onBack = onBack,
        onAdd = { editing = TermEntity(name = "", startDay = 0, endExclusiveDay = 0) },
        onEdit = { editing = it },
        onDelete = models.terms::delete,
    )
    editing?.let { term ->
        // ⚠ The next in the series first, then the three after it — so setting up a whole year is four
        // taps and no typing. Counted from the row being edited when it already has a place, so
        // editing semester 2 does not offer semester 5.
        val place = terms.indexOfFirst { it.id == term.id }.takeIf { it >= 0 } ?: terms.size
        TermEditor(
            term = term,
            suggestions = (0..3).map { Terms.suggestedName(place + it) },
            onSave = models.terms::save,
            onDismiss = { editing = null },
        )
    }
}
