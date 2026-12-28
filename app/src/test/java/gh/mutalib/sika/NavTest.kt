package gh.mutalib.sika

import gh.mutalib.sika.ui.Tab
import gh.mutalib.sika.ui.app.Nav
import gh.mutalib.sika.ui.settings.SettingsRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where the phone's back button goes. It must close what is open, then go Home, and only leave from Home. */
class NavTest {

    @Test
    fun `back on another tab goes to Home, and leaves the app only from there`() {
        val nav = Nav()
        assertFalse(nav.canGoBack)
        listOf(Tab.Activity, Tab.Report, Tab.Settings).forEach { tab ->
            nav.go(tab)
            assertTrue("$tab", nav.canGoBack)
            nav.back()
            assertEquals("$tab", Tab.Home, nav.tab)
            assertFalse("$tab", nav.canGoBack)
        }
    }

    @Test
    fun `back closes one thing at a time`() {
        val nav = Nav()
        nav.go(Tab.Settings)
        nav.settingsRoute = SettingsRoute.CATEGORIES
        nav.back()
        assertEquals(SettingsRoute.ROOT, nav.settingsRoute)
        assertEquals("still in Settings", Tab.Settings, nav.tab)

        nav.go(Tab.Report)
        nav.pastReportsOpen = true
        nav.back()
        assertFalse(nav.pastReportsOpen)
        assertEquals("still in the report", Tab.Report, nav.tab)

        nav.go(Tab.Home)
        nav.peopleOpen = true
        nav.openPerson = "ama"
        nav.back()
        assertTrue("the list of people is under the person", nav.peopleOpen)
        nav.back()
        assertFalse(nav.canGoBack)
    }
}
