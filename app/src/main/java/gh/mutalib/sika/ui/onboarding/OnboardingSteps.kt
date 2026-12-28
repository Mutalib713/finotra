package gh.mutalib.sika.ui.onboarding

import gh.mutalib.sika.accounts.FindFlow

/** The seven setup screens, in order. Each is one dash above the button. */
enum class OnboardingStep { WELCOME, FEATURES, FIND, SCANNING, FOUND, ABOUT, ALL_SET }

/** What opens once setup is over: Home, or the thing he tapped on the last screen. */
enum class AfterSetup { HOME, CASH, LIMIT, GOAL }

/** Which setup screen follows which. Kept apart from the drawing so it can be tested without a phone. */
object OnboardingSteps {

    /** Someone who left halfway has read the first two screens already. */
    fun first(tourSeen: Boolean): OnboardingStep = if (tourSeen) OnboardingStep.FIND else OnboardingStep.WELCOME

    /**
     * Where the back button goes, or null when back leaves the app. The last screen is one of
     * those: by then everything is saved, so there is nothing behind it to change.
     */
    fun back(step: OnboardingStep, byHand: Boolean): OnboardingStep? = when (step) {
        OnboardingStep.WELCOME, OnboardingStep.ALL_SET -> null
        OnboardingStep.FEATURES -> OnboardingStep.WELCOME
        OnboardingStep.FIND -> OnboardingStep.FEATURES
        // Not from the results back to the scan: that would only run it again.
        OnboardingStep.SCANNING, OnboardingStep.FOUND -> OnboardingStep.FIND
        OnboardingStep.ABOUT -> if (byHand) OnboardingStep.FIND else OnboardingStep.FOUND
    }

    /**
     * The screen that fits what the scanner is doing: on to the results when it is done, and back
     * to the scan when the results are gone. ⚠ They do go: a scan is only held in memory, so if
     * Android closes Sika in the background halfway through setup, it has to run again.
     */
    fun follow(step: OnboardingStep, scan: FindFlow.Step, byHand: Boolean): OnboardingStep = when (step) {
        OnboardingStep.SCANNING -> when (scan) {
            FindFlow.Step.INTRO, FindFlow.Step.SCANNING -> step
            FindFlow.Step.NO_ACCESS -> OnboardingStep.FIND
            else -> OnboardingStep.FOUND
        }
        OnboardingStep.FOUND, OnboardingStep.ABOUT -> when {
            byHand -> step
            scan == FindFlow.Step.INTRO || scan == FindFlow.Step.SCANNING -> OnboardingStep.SCANNING
            else -> step
        }
        else -> step
    }
}
