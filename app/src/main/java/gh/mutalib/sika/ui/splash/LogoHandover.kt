package gh.mutalib.sika.ui.splash

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset

/**
 * How the opening and the Welcome screen under it find each other. The opening ends with the logo in
 * the middle of the screen and Welcome has it higher up, so the opening carries it there. Fading
 * from one to the other showed two logos at once.
 */
internal class LogoHandover {
    /** The middle of Welcome's logo, in pixels from the top left. Null on every other screen. */
    var place by mutableStateOf<Offset?>(null)

    /** The opening is on its way there with the logo, so Welcome doesn't draw its own yet. */
    var carried by mutableStateOf(false)
}

internal val LocalLogoHandover = staticCompositionLocalOf { LogoHandover() }
