/*
 * The Home tab: what its screen is given, and where its taps lead.
 */
package gh.mutalib.sika.ui.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import gh.mutalib.sika.ui.Tab
import gh.mutalib.sika.ui.accounts.ChosenAccount
import gh.mutalib.sika.ui.accounts.SeveralAccountsCard
import gh.mutalib.sika.ui.home.HomeScreen

@Composable
internal fun HomeTab(nav: Nav, models: Models, shown: Shown, sms: SmsAccess, animated: Boolean) {
    val context = LocalContext.current
    val notifications = rememberNotificationAccess()
    HomeScreen(
        state = shown.home,
        animated = animated,
        refreshing = models.home.refreshing.now(),
        onRefresh = { models.home.refresh(context) },
        smsGranted = sms.granted,
        onAllowSms = sms.askOrOpenSettings,
        // Only with SMS access: without it there are no payments to ask about.
        onTurnOnNotifications = notifications.change.takeIf { sms.granted && !notifications.on },
        onSeeAll = { nav.tab = Tab.Activity },
        onOpenReport = { nav.tab = Tab.Report },
        onTransactionClick = { nav.payment = it.id },
        onExplainGap = models.home::explainGap,
        // ⚠ Only categories in use, not every one ever created. The picker sits inside a warning
        // card on the main screen; nine chips there turn an explanation into a filing exercise.
        gapCategories = shown.categories.map { it.name },
        onFileGap = models.home::fileGap,
        onOpenCash = { nav.cashOpen = true },
        onCashClick = { nav.cashEntry = it.id },
        goals = if (shown.goals.offered) shown.goals.active else emptyList(),
        onOpenGoals = { nav.goalsOpen = true; nav.openGoal = null },
        onOpenPeople = { nav.peopleOpen = true; nav.openPerson = null },
        onOpenSwitcher = { nav.switcherOpen = true },
        onPickAccount = { ChosenAccount.choose(context, it) },
        accountsCard = shown.senders.firstOrNull { it.isNew || it.asks }?.let { of ->
            {
                SeveralAccountsCard(
                    of,
                    onOne = { models.lines.join(of.chain) },
                    // Split first when it was only a question; the sheet opens once there are two to name.
                    onSeveral = {
                        if (of.asks) models.lines.split(of.chain)
                        nav.naming = of.chain
                    },
                )
            }
        },
    )
}
