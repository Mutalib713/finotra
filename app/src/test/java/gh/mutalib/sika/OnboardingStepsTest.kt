package gh.mutalib.sika

import gh.mutalib.sika.accounts.FindFlow
import gh.mutalib.sika.ui.onboarding.OnboardingStep
import gh.mutalib.sika.ui.onboarding.OnboardingStep.ABOUT
import gh.mutalib.sika.ui.onboarding.OnboardingStep.ALL_SET
import gh.mutalib.sika.ui.onboarding.OnboardingStep.FEATURES
import gh.mutalib.sika.ui.onboarding.OnboardingStep.FIND
import gh.mutalib.sika.ui.onboarding.OnboardingStep.FOUND
import gh.mutalib.sika.ui.onboarding.OnboardingStep.SCANNING
import gh.mutalib.sika.ui.onboarding.OnboardingStep.WELCOME
import gh.mutalib.sika.ui.onboarding.OnboardingSteps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which of the seven setup screens follows which. */
class OnboardingStepsTest {

    @Test
    fun thereAreSevenAndOneWhoLeftHalfwaySkipsTheFirstTwo() {
        assertEquals(7, OnboardingStep.entries.size)
        assertEquals(WELCOME, OnboardingSteps.first(tourSeen = false))
        assertEquals(FIND, OnboardingSteps.first(tourSeen = true))
    }

    @Test
    fun backGoesOneScreenBackAndNeverRunsTheScanAgain() {
        fun back(s: OnboardingStep) = OnboardingSteps.back(s, byHand = false)
        assertNull("back on the first screen leaves the app", back(WELCOME))
        assertEquals(WELCOME, back(FEATURES))
        assertEquals(FEATURES, back(FIND))
        assertEquals(FIND, back(SCANNING))
        assertEquals("not to the scan", FIND, back(FOUND))
        assertEquals(FOUND, back(ABOUT))
        assertNull("everything is saved by the last screen", back(ALL_SET))
    }

    @Test
    fun withoutAScanBackSkipsTheScanScreens() = assertEquals(FIND, OnboardingSteps.back(ABOUT, byHand = true))

    @Test
    fun theScanLeadsToWhatItFound() {
        fun follow(scan: FindFlow.Step) = OnboardingSteps.follow(SCANNING, scan, byHand = false)
        assertEquals(SCANNING, follow(FindFlow.Step.INTRO))
        assertEquals(SCANNING, follow(FindFlow.Step.SCANNING))
        listOf(FindFlow.Step.RESULTS, FindFlow.Step.NOTHING, FindFlow.Step.FAILED).forEach {
            assertEquals("$it", FOUND, follow(it))
        }
        assertEquals("access was taken away meanwhile", FIND, follow(FindFlow.Step.NO_ACCESS))
    }

    @Test
    fun aScanLostWhileSikaWasClosedRunsAgain() {
        assertEquals(SCANNING, OnboardingSteps.follow(FOUND, FindFlow.Step.INTRO, byHand = false))
        assertEquals(SCANNING, OnboardingSteps.follow(ABOUT, FindFlow.Step.INTRO, byHand = false))
        assertEquals(ABOUT, OnboardingSteps.follow(ABOUT, FindFlow.Step.RESULTS, byHand = false))
        assertEquals("he never wanted a scan", ABOUT, OnboardingSteps.follow(ABOUT, FindFlow.Step.INTRO, byHand = true))
        assertEquals("already saved", ALL_SET, OnboardingSteps.follow(ALL_SET, FindFlow.Step.INTRO, byHand = false))
    }
}
