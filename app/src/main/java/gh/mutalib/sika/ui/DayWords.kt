package gh.mutalib.sika.ui

import gh.mutalib.sika.ledger.Goals
import gh.mutalib.sika.ui.home.ACCRA
import java.time.Instant
import java.time.LocalDate

/** "today", "yesterday" or "12 Dec". */
internal fun dayOf(millis: Long, today: LocalDate): String {
    val date = Instant.ofEpochMilli(millis).atZone(ACCRA).toLocalDate()
    return when (date) {
        today -> "today"
        today.minusDays(1) -> "yesterday"
        else -> Goals.dateText(date, today)
    }
}

/** The same after a verb, "paid on 12 Dec": never "on today". */
internal fun onDay(millis: Long, today: LocalDate): String = dayOf(millis, today).let {
    if (it == "today" || it == "yesterday") it else "on $it"
}

/** The same standing alone on a chip: "Today", "Yesterday" or "12 Dec". */
internal fun dayChip(date: LocalDate, today: LocalDate): String = when (date) {
    today -> "Today"
    today.minusDays(1) -> "Yesterday"
    else -> Goals.dateText(date, today)
}
