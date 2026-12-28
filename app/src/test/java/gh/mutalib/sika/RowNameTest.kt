package gh.mutalib.sika

import gh.mutalib.sika.data.SenderEntity
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.AccountNames
import gh.mutalib.sika.ledger.DebtBook
import gh.mutalib.sika.ledger.Period
import gh.mutalib.sika.ledger.ReportCsv
import gh.mutalib.sika.ledger.ReportPdfContent
import gh.mutalib.sika.ledger.RowFacts
import gh.mutalib.sika.ledger.TransactionSearch
import gh.mutalib.sika.ledger.WidgetFigures
import gh.mutalib.sika.ledger.summarise
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.Shape
import gh.mutalib.sika.parser.Wallet
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * What a row is called when its text names nobody. It was read, so it must never be called
 * "Unreadable message" on any screen, in the exports or on the widget. Placeholder values.
 */
class RowNameTest {

    private val accra = ZoneId.of("Africa/Accra")
    private val today = LocalDate.of(2026, 12, 22)
    private val at = LocalDate.of(2026, 12, 19).atTime(18, 0).atZone(accra).toInstant().toEpochMilli()

    private fun row(who: String = "", ok: Boolean = true, wallet: Wallet = Wallet.OTHER) = TransactionEntity(
        id = 1, txId = "OTHER:SUSUBOX:1", occurredAt = at, direction = Direction.IN, shape = Shape.AUTO_READ,
        amount = 943, fee = 0, tax = null, counterparty = who, reference = null, balanceAfter = 8126,
        rawBody = "You saved GHS 9.43 with SusuBox. Your balance is GHS 81.26.", parsedOk = ok,
        wallet = wallet, sender = if (wallet == Wallet.OTHER) "SUSUBOX" else null,
    )

    private fun nameIt(name: String?) =
        AccountNames.set(listOf(SenderEntity("susubox", "SUSUBOX", "IDENTIFY", 2, 3, true, "BANK", name, at, at)), emptyList())

    @After
    fun forgetNames() = AccountNames.set(emptyList(), emptyList())

    @Test
    fun aReadTextThatNamesNobodyTakesTheAccountsName() {
        assertEquals("SUSUBOX", RowFacts.who(row()))
        nameIt("My Susu")
        assertEquals("My Susu", RowFacts.who(row()))
        assertEquals("GCB Bank", RowFacts.who(row(wallet = Wallet.GCB)))
        assertEquals("SAMPLE SHOP", RowFacts.who(row(who = " SAMPLE SHOP ")))
    }

    @Test
    fun aNumberInFrontOfANameIsHiddenButStillFound() {
        listOf("0200000001-KOFI SAMPLE", "233200000001 - KOFI SAMPLE", "+233200000001 KOFI SAMPLE", "123456-KOFI SAMPLE")
            .forEach { assertEquals(it, "KOFI SAMPLE", RowFacts.who(row(who = it))) }
        // Nothing but a number, or a shop whose own name starts with a short one, is left alone.
        assertEquals("0200000001", RowFacts.name("0200000001"))
        assertEquals("24 HOUR SHOP", RowFacts.name("24 HOUR SHOP"))
        assertEquals("Airtime for 0200000001", RowFacts.name("Airtime for 0200000001"))
        val row = row(who = "0200000001-KOFI SAMPLE")
        assertTrue(TransactionSearch.matches(row, "0200000001"))
        assertTrue(TransactionSearch.matches(row, "kofi"))
    }

    @Test
    fun onlyATextThatCouldNotBeReadIsUnreadable() {
        nameIt("My Susu")
        assertEquals("Unreadable message", RowFacts.who(row(ok = false)))
    }

    @Test
    fun theExportsTheWidgetAndTheSearchUseTheSameName() {
        nameIt("My Susu")
        val month = summarise(listOf(row()), Period.monthOf(today), accra, today)
        assertTrue(ReportCsv.build(month, accra, today).contains(",In,My Susu,"))
        assertEquals("My Susu", ReportPdfContent.from(month, accra, today).rows.single().who)

        val newest = WidgetFigures.newest(row(), emptyList(), DebtBook.EMPTY, today, accra, wallet = "My Susu")
        assertEquals("My Susu", newest.name)
        assertFalse("the account is not said twice: ${newest.detail}", newest.detail.contains("My Susu"))

        assertTrue(TransactionSearch.matches(row(), "susu"))
    }
}
