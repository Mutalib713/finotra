package gh.mutalib.sika

import gh.mutalib.sika.parser.AutoReader
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.ParseResult
import gh.mutalib.sika.parser.ParsedTransaction
import gh.mutalib.sika.parser.Shape
import gh.mutalib.sika.parser.Wallet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * PLAN W2-8 — the automatic reader, golden-tested on MADE-UP wordings.
 *
 * None of these is a real sender's text: each is invented to look like a kind of sender Sika has
 * no hand-written reader for (an AirtelTigo-like wallet, a generic bank, a payment app), plus the
 * traps (two amounts, a fee, a failed transfer, a one-time code, an advert). Every name, number,
 * account, amount, balance and id is a placeholder.
 */
class AutoReaderTest {

    private val at = 1_766_000_000_000L

    private fun read(body: String): ParsedTransaction {
        val r = AutoReader.read(body, at)
        if (r !is ParseResult.Parsed) fail("expected a reading, got $r for: $body")
        return (r as ParseResult.Parsed).transaction
    }

    private fun notMoney(body: String) {
        val r = AutoReader.read(body, at)
        assertTrue("expected set aside, got $r for: $body", r is ParseResult.NotATransaction)
        assertFalse("money-likeness must agree: $body", AutoReader.moneyLike(body))
    }

    // ---- the wordings ------------------------------------------------------------------------

    @Test
    fun anAirtelTigoLikeSendWithFeeTaxIdAndBalance() {
        val body = "You have sent GHS 23.47 to KOFI MENSAH 0270000000. Fee: GHS 0.37. E-Levy: GHS 0.17. " +
            "Your new AT Money balance is GHS 61.83. Trans ID: 4400000001."
        val t = read(body)
        assertEquals(2347L, t.amount)
        assertEquals(Direction.OUT, t.direction)
        assertEquals(37L, t.fee)
        assertEquals(17L, t.tax)
        assertEquals(6183L, t.balanceAfter)
        assertEquals("4400000001", t.txId)
        assertTrue(t.counterparty, t.counterparty.startsWith("KOFI MENSAH"))
        assertEquals(Wallet.OTHER, t.wallet)
        assertEquals(Shape.AUTO_READ, t.shape)
        assertTrue(AutoReader.moneyLike(body))
    }

    @Test
    fun aGenericBankDebitWithNarrationAndMaskedAccount() {
        val body = "Dear Customer, your account XXXXXX1234 has been debited with GHS 81.19 on 05-Dec-2026. " +
            "Narration: POS SAMPLE MART. Available Bal: GHS 1,437.63."
        val t = read(body)
        assertEquals(8119L, t.amount)
        assertEquals(Direction.OUT, t.direction)
        assertEquals(143763L, t.balanceAfter)
        assertEquals("POS SAMPLE MART", t.counterparty)
        assertEquals("XXXXXX1234", t.account)
        // No id: keyed by a fingerprint, as the bank texts are (Sacred Rule 4).
        assertTrue(t.txId, t.txId.startsWith("fp|XXXXXX1234|05-Dec-2026|"))
    }

    @Test
    fun aGenericBankCreditWithALabelledReference() {
        val body = "Credit Alert: GHS 314.29 has been credited to your A/C No: XXXX5678. Desc: SALARY DEC. " +
            "Bal: GHS 1,561.83. Ref No: FT2634000001"
        val t = read(body)
        assertEquals(31429L, t.amount)
        assertEquals(Direction.IN, t.direction)
        assertEquals(156183L, t.balanceAfter)
        assertEquals("FT2634000001", t.txId)
        assertEquals("XXXX5678", t.account)
        assertEquals("SALARY DEC", t.counterparty)
    }

    @Test
    fun aPaymentAppWithNoBalanceIsStillRead() {
        val body = "You paid GHS 47.17 to SAMPLE FOODS via PayApp. Txn Ref: PA00001234. Thank you."
        val t = read(body)
        assertEquals(4717L, t.amount)
        assertEquals(Direction.OUT, t.direction)
        assertNull(t.balanceAfter)
        assertEquals("PA00001234", t.txId)
        assertEquals("SAMPLE FOODS", t.counterparty)
    }

    @Test
    fun aPaymentAppReceiptKeepsTheReferenceAsAHintNotTheId() {
        val body = "You received GHS 28.53 from AMA SERWAA. Wallet balance: GHS 173.39. Ref: lunch"
        val t = read(body)
        assertEquals(2853L, t.amount)
        assertEquals(Direction.IN, t.direction)
        assertEquals(17339L, t.balanceAfter)
        assertEquals("AMA SERWAA", t.counterparty)
        assertEquals("lunch", t.reference)
        assertTrue(t.txId.startsWith("fp|"))
    }

    @Test
    fun twoAmountsPicksTheOneTheSentenceIsAbout() {
        val body = "Payment of GHS 56.71 received from YAW ABOAGYE for invoice total GHS 119.87. " +
            "New balance: GHS 88.23."
        val t = read(body)
        assertEquals(5671L, t.amount)
        assertEquals(Direction.IN, t.direction)
        assertEquals(8823L, t.balanceAfter)
        assertEquals("YAW ABOAGYE", t.counterparty)
    }

    @Test
    fun thePreviousBalanceIsNeverTheBalanceAfter() {
        val body = "Cash out GHS 34.61 at SAMPLE AGENT. Previous balance GHS 66.07. New balance GHS 30.85. Fee GHS 0.61."
        val t = read(body)
        assertEquals(3461L, t.amount)
        assertEquals(Direction.OUT, t.direction)
        assertEquals(3085L, t.balanceAfter)
        assertEquals(61L, t.fee)
        assertEquals("SAMPLE AGENT", t.counterparty)
    }

    @Test
    fun anAirtimeBalanceIsNotTheWalletBalance() {
        val body = "You bought GHS 11.37 airtime for 0240000000. Your airtime balance is GHS 7.59. " +
            "Your wallet balance is GHS 77.59. Transaction ID: 5500000002."
        val t = read(body)
        assertEquals(1137L, t.amount)
        assertEquals(Direction.OUT, t.direction)
        assertEquals(7759L, t.balanceAfter)
    }

    @Test
    fun theBalanceIsNeverTheAmountEvenWhenItComesFirst() {
        val t = read("Bal: GHS 529.13. Your A/C XXXX1234 was debited GHS 42.93 for SMS ALERTS.")
        assertEquals(4293L, t.amount)
        assertEquals(52913L, t.balanceAfter)
    }

    @Test
    fun aMinusAmountTurnsTheDirectionRound() {
        val t = read("Your A/C No:XXXX1234 has been debited GHS-53.89\nDesc: REVERSAL\nBal: GHS 95.27")
        assertEquals(5389L, t.amount)
        assertEquals(Direction.IN, t.direction)
    }

    @Test
    fun noDirectionWordIsAGuessOfMoneyOut() {
        val o = AutoReader.reading("GHS 19.87 SMS ALERT CHARGES. Bal: GHS 88.23")
        val r = (o as AutoReader.Outcome.Read).reading
        assertEquals(1987L, r.amount)
        assertEquals(Direction.OUT, r.direction)
        assertTrue(r.directionGuessed)
        assertEquals(8823L, r.balanceAfter)
    }

    @Test
    fun anIdOpeningTheTextIsTheId() {
        val t = read("QX00001234 Confirmed. You have received GHS 14.29 from SAMPLE PERSON. Your balance is GHS 47.17.")
        assertEquals("QX00001234", t.txId)
        assertEquals(Direction.IN, t.direction)
    }

    // ---- what is not money -------------------------------------------------------------------

    @Test
    fun aFailedTransferIsSetAside() =
        notMoney("Your transfer of GHS 73.39 to KOFI MENSAH failed. Insufficient funds. Balance: GHS 23.47.")

    @Test
    fun aOneTimeCodeIsSetAside() = notMoney("Your OTP for payment of GHS 47.17 is 482913. Do not share it with anyone.")

    @Test
    fun anAdvertIsSetAside() = notMoney("Enjoy 50% extra when you buy a GHS 37 bundle! Dial *500# now. T&Cs apply.")

    @Test
    fun aNegatedDebitIsSetAside() = notMoney("Your account was not debited GHS 28.53 for the declined request.")

    @Test
    fun aBalanceOnlyNoticeIsSetAside() = notMoney("Your account XXXX1234 balance is GHS 56.71 as at 05-Dec-2026.")

    @Test
    fun aPriceInAnOfferIsSetAside() = notMoney("Buy 2GB for GHS 23. Valid for 7 days.")

    @Test
    fun airtimeReceivedIsNotMoneyInTheWallet() =
        notMoney("Transaction ID: 0000000000000001 confirmed. You have received airtime of GHS3.17 from 0240000000 - SAMPLE PERSON.")

    @Test
    fun aZeroAmountIsSetAside() =
        notMoney("Dear Customer. Your Prepaid Card has been debited with amount of : 0.00 GHANA CEDIS. Your balance is 19.87 GHANA CEDIS.")

    @Test
    fun cedisWrittenOutAfterTheNumberAreRead() {
        val t = read("Dear Customer. Your Prepaid Card has been credited with an amount of : 23.47 GHANA CEDIS. Your balance is 61.83 GHANA CEDIS.")
        assertEquals(2347L, t.amount)
        assertEquals(Direction.IN, t.direction)
        assertEquals(6183L, t.balanceAfter)
    }

    @Test
    fun aReversalOfAFailedPaymentIsMoneyBack() {
        val t = read("Your payment of GHS 73.39 failed and has been reversed. Balance: GHS 95.27.")
        assertEquals(7339L, t.amount)
        assertEquals(Direction.IN, t.direction)
    }

    @Test
    fun moneyMovedButNoAmountGoesToTheReviewQueue() {
        val r = AutoReader.read("Your account has been debited. Transaction ID: 7700000001. Balance updated.", at)
        assertTrue("$r", r is ParseResult.Unrecognised)
    }

    // ---- the key (Sacred Rule 4) -------------------------------------------------------------

    @Test
    fun theKeyComesFromTheTextNotFromTheReading() {
        val body = "You received GHS 28.53 from AMA SERWAA. Wallet balance: GHS 173.39. Ref: lunch"
        assertEquals(AutoReader.ownKey(body, at), AutoReader.ownKey(body, at))
        assertEquals(AutoReader.ownKey(body, at), read(body).txId)
        // The same words on another day are another payment.
        assertNotEquals(AutoReader.ownKey(body, at), AutoReader.ownKey(body, at + 86_400_000L))
    }

    @Test
    fun aTextWithItsOwnDateIsKeyedOnThatDateNotOnWhenItArrived() {
        val body = "Your A/C No:XXXX1234 has been debited GHS 19.87\nDesc: SMS ALERT\nDate: 2026-12-05 09:10\nBal: GHS 77.59"
        assertEquals(AutoReader.ownKey(body, at), AutoReader.ownKey(body, at + 7_013L))
    }
}
