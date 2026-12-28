package gh.mutalib.sika.ui.settings

import gh.mutalib.sika.data.TermEntity
import androidx.compose.foundation.layout.size
import java.time.format.DateTimeFormatter
import gh.mutalib.sika.R
import gh.mutalib.sika.ui.count
import gh.mutalib.sika.ui.theme.ThemeMode

// The small grey line under each row of Settings.

internal fun categoriesSubtitle(state: SettingsState): String {
    val away = state.putAway.size
    val inUse = state.inUse.size
    return if (away == 0) "$inUse in use" else "$inUse in use, $away put away"
}

/**
 * ⚠ **Says what the screen DOES, not only how many rows are in it.** Mutalib's instruction
 * with the rename, 2026-09-02: describe it underneath. The old subtitle counted a thing whose
 * name did not explain itself, which left both lines relying on the reader already knowing.
 *
 * "Places" rather than "shops", because several of his are people.
 */
internal fun rulesSubtitle(count: Int): String = when (count) {
    0 -> "Tick \"always label this way\" on a transaction and it lands here"
    1 -> "1 place Finotra now labels on its own"
    else -> "$count places Finotra now labels on its own"
}

internal val SHORT_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMMM")

internal fun termSubtitle(offered: Boolean, term: TermEntity?, count: Int): String = when {
    !offered -> "None. Add one to see your report by semester"
    term == null -> "None added, so Finotra is still guessing"
    else -> {
        // The list stores the day AFTER the term; the last day is one back.
        val last = term.endExclusive.minusDays(1)
        val dates = term.start.format(SHORT_DATE) + " – " + last.format(SHORT_DATE) + " " + last.year
        if (count > 1) "${term.name}, $dates" else dates
    }
}

/**
 * ⚠ **Rewritten because the title took its words.** The row is now called "Messages Sika
 * couldn't read", so a subtitle reading "3 messages Sika could not read" said the same thing
 * twice and told you nothing new. It now says what happens to them — which is the reassuring
 * part, and the one Sacred Rule 7 is about: unparsed is kept, never guessed at.
 */
internal fun reviewSubtitle(count: Int): String = when (count) {
    0 -> "None — every message was readable"
    1 -> "1, kept in case Finotra learns to read it"
    else -> "$count, kept in case Finotra learns to read them"
}

internal fun themeIcon(mode: ThemeMode): Int = when (mode) {
    ThemeMode.SYSTEM -> R.drawable.ic_theme_auto
    ThemeMode.LIGHT -> R.drawable.ic_theme_light
    ThemeMode.DARK -> R.drawable.ic_theme_dark
}
