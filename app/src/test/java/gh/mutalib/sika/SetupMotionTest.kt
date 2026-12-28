package gh.mutalib.sika

import gh.mutalib.sika.ui.onboarding.BOUNCE
import gh.mutalib.sika.ui.onboarding.SMALL_BOUNCE
import gh.mutalib.sika.ui.onboarding.SetupClock
import gh.mutalib.sika.ui.onboarding.notificationsNeeded
import gh.mutalib.sika.ui.onboarding.through
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The movement of the setup screens, and what the last one waits for. */
class SetupMotionTest {

    @Test
    fun `a part is not there before its time and finished after it`() {
        fun at(ms: Float) = SetupClock(animated = true, elapsed = { ms }).part(at = 200, lasts = 400, BOUNCE)
        assertEquals(0f, at(0f), 0f)
        assertEquals(0f, at(200f), 0f)
        assertEquals(1f, at(600f), 0f)
        assertEquals(1f, at(5000f), 0f)
    }

    /** Animations switched off in Android's settings, or a phone that was turned. */
    @Test
    fun `without movement every part is in its place at once`() {
        val clock = SetupClock()
        assertFalse(clock.animated)
        assertEquals(1f, clock.part(at = 1450, lasts = 1800), 0f) // the bell, the last thing to stop
        assertEquals(0f, clock.leaving(), 0f)
    }

    @Test
    fun `a bounce goes past its place and comes back`() {
        listOf(BOUNCE, SMALL_BOUNCE).forEach { bounce ->
            val way = (0..100).map { bounce.transform(it / 100f) }
            assertTrue("never goes past", way.max() > 1.01f)
            assertTrue("goes much too far: ${way.max()}", way.max() < 1.25f)
            assertEquals(1f, way.last(), 0f)
        }
    }

    @Test
    fun `passing through values starts on the first and stays on the last`() {
        assertEquals(0f, through(0f, 0f, 18f, -15f, 0f), 0f)
        assertEquals(18f, through(1 / 3f, 0f, 18f, -15f, 0f), 0.01f)
        assertEquals(1.5f, through(0.5f, 0f, 18f, -15f, 0f), 0.01f)
        assertEquals(7f, through(1f, 0f, 18f, 7f), 0f)
        assertEquals(7f, through(2f, 0f, 18f, 7f), 0f)
    }

    @Test
    fun `the last screen holds him until notifications are on`() {
        assertTrue(notificationsNeeded(smsOff = false, on = false))
        assertFalse(notificationsNeeded(smsOff = false, on = true))
    }

    /** There would be no payments to ask about. */
    @Test
    fun `without his texts nobody is held`() {
        assertFalse(notificationsNeeded(smsOff = true, on = false))
        assertFalse(notificationsNeeded(smsOff = true, on = true))
    }

    /** `WelcomeScene` moves the first path (the card) and each shape of the last one (the bars). */
    @Test
    fun `the launcher icon draws its card first and its three bars last`() {
        val icon = File("src/main/res/drawable/ic_launcher_foreground.xml").readText()
        val paths = Regex("""android:pathData="([^"]+)"""").findAll(icon).map { it.groupValues[1] }.toList()
        assertTrue(paths.size > 2)
        assertEquals("the card has two straight sides and one round corner", 1, paths.first().count { it == 'a' })
        assertEquals("three bars", 3, paths.last().count { it == 'M' })
    }
}
