package gh.mutalib.sika.parser

import java.util.Locale

/**
 * **Money is a Long of pesewas. Never a Double.**
 *
 * GHS 10.00 is `1000`. GHS 0.50 is `50`.
 *
 * This corrects PROFILE.md § 8, which originally said `Double`, and it matters more here
 * than in most apps. Sacred Rule 3 has the ledger check its own arithmetic —
 * `previous − amount − fee == new` — and in binary floating point that comparison is not
 * reliably true even when the numbers are right. `0.1 + 0.2` is `0.30000000000000004`.
 *
 * With Doubles the check would need a tolerance, and a tolerance is exactly the thing that
 * lets a real discrepancy hide. With Longs the comparison is exact, so a flagged gap is
 * always a real gap and a clean row is always genuinely clean.
 *
 * 100 pesewas to the cedi, and a Long holds more pesewas than anyone will ever transact.
 */

/** The cedi in pesewas. */
const val PESEWAS_PER_CEDI = 100L

/** The most cedis that still fit a Long once they are pesewas. */
private const val MOST_CEDIS = Long.MAX_VALUE / PESEWAS_PER_CEDI - 1

private val MONEY = Regex("""^(\d+)(?:\.(\d{1,2}))?$""")

/**
 * Turns the digits captured from an SMS into pesewas, or null if they are not a number.
 *
 * Handles the shapes MTN actually sends: `10.00`, `20`, `1,000.00`, `0.50`. Returns null
 * for anything else — including the literal `-` that appears where a tax figure should be
 * in shape 1 — because a value the parser cannot read must never become a silent zero.
 */
fun parseMoney(raw: String?): Long? {
    val cleaned = raw?.replace(",", "")?.trim() ?: return null
    val m = MONEY.matchEntire(cleaned) ?: return null

    // A number too long to be money (an id read as an amount) would wrap round to a wrong figure.
    val cedis = m.groupValues[1].toLongOrNull()?.takeIf { it <= MOST_CEDIS } ?: return null
    val fraction = m.groupValues[2]

    // "10.5" is fifty pesewas, not five. One digit means tenths.
    val pesewas = when (fraction.length) {
        0 -> 0L
        1 -> fraction.toLong() * 10
        else -> fraction.toLong()
    }
    return cedis * PESEWAS_PER_CEDI + pesewas
}

/** Renders pesewas the way MoMo writes them, so the app and the SMS agree: `GHS 10.00`. */
fun Long.asCedis(): String = if (this < 0) "-GHS " + (-this).asPlainCedis() else "GHS " + asPlainCedis()

/** Money that left: `−GHS 5.00`. Nothing gone is `GHS 0.00`, because a minus in front of zero reads as a fault. */
fun Long.asMoneyOut(): String = if (this == 0L) asCedis() else "−" + asCedis()

/**
 * The bare figure, for a text box or a spreadsheet: 1250 → `12.50`, -50 → `-0.50`.
 *
 * `Locale.ROOT`, not the phone's language: Arabic and others print `%d` in their own digits, which
 * [parseMoney] and a spreadsheet could not read back.
 */
fun Long.asPlainCedis(): String {
    val abs = kotlin.math.abs(this)
    return "%s%d.%02d".format(Locale.ROOT, if (this < 0) "-" else "", abs / PESEWAS_PER_CEDI, abs % PESEWAS_PER_CEDI)
}
