/*
 * Where the user is in the app: which tab, which screen is open over it, and which sheet over that.
 * Nothing here draws anything.
 */
package gh.mutalib.sika.ui.app

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import gh.mutalib.sika.data.DebtKind
import gh.mutalib.sika.ui.Tab
import gh.mutalib.sika.ui.onboarding.AfterSetup
import gh.mutalib.sika.ui.settings.SettingsRoute

/** The goal sheet is open on a new goal rather than on an existing one (ids start at 1). */
internal const val NEW_GOAL = -1L

/** @param start what the last setup screen was left by: Home, or one of the things it offers. */
@Stable
internal class Nav(start: AfterSetup = AfterSetup.HOME) {

    /**
     * Every value below, in order, so all of them survive a rotation (review C10: one used to send
     * you back to Home and close whatever was open). Made by [kept], so a new one can't be forgotten.
     */
    private val all = mutableListOf<MutableState<Any?>>()

    @Suppress("UNCHECKED_CAST") // each value goes back into the state it came out of
    private fun <T> kept(first: T): MutableState<T> =
        mutableStateOf(first).also { all += it as MutableState<Any?> }

    var tab by kept(if (start == AfterSetup.LIMIT) Tab.Settings else Tab.Home)
    var settingsRoute by kept(if (start == AfterSetup.LIMIT) SettingsRoute.CATEGORIES else SettingsRoute.ROOT)

    // Screens that open over a tab, and what each is open on.
    var finding by kept(false)
    var fixing by kept<Long?>(null)
    var pastReportsOpen by kept(false)
    var cashOpen by kept(start == AfterSetup.CASH)
    var goalsOpen by kept(start == AfterSetup.GOAL)
    var openGoal by kept<Long?>(null)
    var peopleOpen by kept(false)
    var openPerson by kept<String?>(null)

    // Sheets. The ids are row ids; null means closed.
    var switcherOpen by kept(false)
    var payment by kept<Long?>(null)
    var cashEntry by kept<Long?>(null)
    /** A new cash entry: true starts it on money spent. */
    var cashNewOut by kept<Boolean?>(null)
    var goalSheet by kept(if (start == AfterSetup.GOAL) NEW_GOAL else null)
    var goalMove by kept<Long?>(null)
    var goalMoveOut by kept(false)
    var debtSheet by kept(false)
    var debtSheetKind by kept<DebtKind?>(null)
    var debtSheetPerson by kept<String?>(null)
    var debtLink by kept<Long?>(null)
    /** The sender whose accounts are being named (PLAN A2). */
    var naming by kept<String?>(null)

    /**
     * Goes to a tab and closes everything over it. A sheet belongs to a row on the screen just left,
     * and a screen left open over the tabs made the dock look dead: the highlight moved, nothing else.
     */
    fun go(to: Tab) {
        tab = to
        settingsRoute = SettingsRoute.ROOT
        finding = false
        fixing = null
        pastReportsOpen = false
        cashOpen = false
        goalsOpen = false
        openGoal = null
        peopleOpen = false
        openPerson = null
        switcherOpen = false
        payment = null
        closeCashSheet()
        goalSheet = null
        goalMove = null
        debtSheet = false
        debtLink = null
        naming = null
    }

    fun closeCashSheet() {
        cashEntry = null
        cashNewOut = null
    }

    /**
     * ⚠ Without this the phone's back button LEAVES THE APP from any of these screens: they are
     * values, and Android has no idea they mean "somewhere else". Found by Mutalib on 2026-09-01.
     * From another tab it goes to Home first, the way tabbed apps do, and leaves from there.
     */
    val canGoBack: Boolean
        get() = tab != Tab.Home || peopleOpen || goalsOpen || cashOpen || pastReportsOpen

    fun back() {
        when {
            peopleOpen && openPerson != null -> openPerson = null
            peopleOpen -> peopleOpen = false
            goalsOpen && openGoal != null -> openGoal = null
            goalsOpen -> goalsOpen = false
            cashOpen -> cashOpen = false
            pastReportsOpen -> pastReportsOpen = false
            settingsRoute != SettingsRoute.ROOT -> settingsRoute = SettingsRoute.ROOT
            else -> tab = Tab.Home
        }
    }

    companion object {
        val Saver: Saver<Nav, Any> = listSaver(
            save = { nav -> nav.all.map { it.value } },
            restore = { values -> Nav().apply { all.zip(values).forEach { (state, value) -> state.value = value } } },
        )
    }
}
