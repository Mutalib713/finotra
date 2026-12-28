package gh.mutalib.sika.ui.accounts

import gh.mutalib.sika.ledger.SenderAccounts
import gh.mutalib.sika.parser.Wallet
import gh.mutalib.sika.ui.home.ACCRA
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * What [SeveralAccountsCard] says, kept apart from how it looks so it is tested as plain text.
 *
 * ⚠ His words, 2026-12-28, after seeing the first version for a SIM he had changed a year before: ask it the way a
 * person would, "do you have two Telecel SIMs", or did you change your SIM. So the title is a question the two
 * buttons answer, and the date is there because "another SIM" alone told him nothing.
 */
internal data class SeveralAccountsWords(val title: String, val why: String, val one: String, val several: String) {

    companion object {
        fun of(of: SenderAccounts, today: LocalDate): SeveralAccountsWords {
            // A person has "two Telecel SIMs", but "two GCB Bank accounts".
            val network = Wallet.valueOf(of.chain.substringBefore(':')).takeUnless { it.isBank || it == Wallet.OTHER }?.short
            val sims = network?.let { "$it SIMs" }
            val accounts = "${of.sender} accounts"
            if (of.isNew) {
                val many = if (of.accounts.size == 2) "two" else "${of.accounts.size}"
                return SeveralAccountsWords(
                    title = "You have $many ${sims ?: accounts}",
                    why = "Finotra now counts each one on its own. Give them names so you can tell them apart.",
                    one = "It’s one account", several = "Name them",
                )
            }
            val since = of.otherSimSince
            return SeveralAccountsWords(
                title = "Do you have two ${if (since != null) sims ?: accounts else accounts}?",
                why = if (since != null) {
                    "Since ${day(since, today)}, your ${of.sender} texts have come in on a different SIM. If you only changed your SIM, tap “$JUST_ONE”."
                } else {
                    "The balance in your ${of.sender} texts keeps jumping between two amounts. If you have only one account, tap “$JUST_ONE”."
                },
                one = JUST_ONE, several = "Yes, two",
            )
        }

        private const val JUST_ONE = "No, just one"

        /** "9 January", with the year when it isn't this one. */
        private fun day(at: Long, today: LocalDate): String {
            val day = Instant.ofEpochMilli(at).atZone(ACCRA).toLocalDate()
            return day.format(DateTimeFormatter.ofPattern(if (day.year == today.year) "d MMMM" else "d MMMM yyyy"))
        }
    }
}
