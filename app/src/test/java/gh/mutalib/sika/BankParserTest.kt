package gh.mutalib.sika

import gh.mutalib.sika.parser.CALBANK_SENDER
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.GCB_SENDER
import gh.mutalib.sika.parser.MTN_SENDER
import gh.mutalib.sika.parser.MomoParser
import gh.mutalib.sika.parser.ParseResult
import gh.mutalib.sika.parser.ParsedTransaction
import gh.mutalib.sika.parser.Shape
import gh.mutalib.sika.parser.Wallet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **GCB Bank and CalBank's golden suite (PLAN W2-3). It only ever grows.**
 *
 * The shapes are the ones in the `GCB Bank` (209 texts, 146 alerts) and `CalBank` (2 alerts)
 * texts on Mutalib's phone on 2026-12-18, read with his permission. Wording, line breaks,
 * spacing and punctuation are exact; **names, account digits, phone numbers, amounts and
 * balances are replaced** (PROFILE § 12).
 *
 * Neither bank writes a transaction id, so the dedupe key is a fingerprint (Sacred Rule 4) and
 * several tests below pin exactly what goes into it.
 */
class BankParserTest {

    // ---------------------------------------------------------------------- GCB

    private val gcbCharge =
        "Hi Aaa\nYour A/C No:XXXX1234\nhas been debited GHS12.00\nDesc: ESERVICE BUNDLE CHARGE\n" +
            "Date: 2026-12-17 21:39\nBal: GHS 31.52"

    @Test
    fun `GCB debit - one multi-line shape`() {
        val t = gcb(gcbCharge)
        assertEquals(Wallet.GCB, t.wallet)
        assertEquals(Shape.GCB_DEBITED, t.shape)
        assertEquals(Direction.OUT, t.direction)
        assertEquals(1_200L, t.amount)
        // ⚠ `GHS12.00` for the amount but `GHS 31.52` for the balance: the space differs
        // inside one text, as it does in MTN's.
        assertEquals(3_152L, t.balanceAfter)
        assertEquals(0L, t.fee)
        assertNull(t.tax)
        assertEquals("ESERVICE BUNDLE CHARGE", t.counterparty)
        assertNull(t.reference)
        // Masked by GCB itself. Kept because he has two GCB accounts and each has its own balance.
        assertEquals("XXXX1234", t.account)
    }

    @Test
    fun `GCB fingerprint - exactly what Sacred Rule 4 lists, plus direction and Desc`() {
        // No id anywhere in a GCB text. The key is account | date-and-time IN THE TEXT |
        // which way | amount | balance after | description. The text's date is used here and
        // nowhere else: the row's date is still Android's timestamp (Sacred Rule 5).
        assertEquals(
            "XXXX1234|2026-12-17 21:39|debited|1200|3152|ESERVICE BUNDLE CHARGE",
            gcb(gcbCharge).txId,
        )
    }

    @Test
    fun `GCB fingerprint - the same text twice is the same key, so a re-read adds nothing`() {
        assertEquals(gcb(gcbCharge).txId, gcb(gcbCharge).txId)
    }

    @Test
    fun `GCB fingerprint - a charge on another day is a different key even at the same balance`() {
        // ⚠ Real: GCB sent this same GHS 12 charge on many days while the stated balance did
        // not move. Each is its own text, so each is its own row; whether money moved is the
        // balance chain's question (PLAN W2-4), not the key's.
        val nextDay = gcbCharge.replace("2026-12-17 21:39", "2026-12-18 21:40")
        assertNotEquals(gcb(gcbCharge).txId, gcb(nextDay).txId)
    }

    @Test
    fun `GCB fingerprint - Desc is in the key, or two different charges would merge`() {
        // ⚠ Real, measured 2026-12-18: two DIFFERENT card charges in the same minute, on the
        // same account, for the same amount, leaving the same balance. A key of account + time
        // + amount + balance (Sacred Rule 4's list alone) gives both one key, and the second
        // would be thrown away as a duplicate. The description tells them apart.
        val a = gcbCharge.replace("ESERVICE BUNDLE CHARGE", "SAMPLE CO*ABCDEFG     +10000000000")
        val b = gcbCharge.replace("ESERVICE BUNDLE CHARGE", "OTHER PLATFORM INC. San Franci")
        assertNotEquals(gcb(a).txId, gcb(b).txId)
        // Runs of spaces are squeezed in the key (never in the counterparty), so a re-send with
        // different padding is still the same text.
        assertEquals("XXXX1234|2026-12-17 21:39|debited|1200|3152|SAMPLE CO*ABCDEFG +10000000000", gcb(a).txId)
        assertEquals("SAMPLE CO*ABCDEFG     +10000000000", gcb(a).counterparty)
    }

    @Test
    fun `GCB debit with a Fees line`() {
        val t = gcb(
            "Hi Aaa\nYour A/C No:XXXX5678\nhas been debited GHS100.00\nFees: GHS 1.00\n" +
                "Desc: Bank to Wallet 0200000000 1 T260816\nDate: 2026-08-16 15:34\nBal: GHS 18.64",
        )
        assertEquals(10_000L, t.amount)
        assertEquals(100L, t.fee)
        assertEquals(1_864L, t.balanceAfter)
        assertEquals("XXXX5678", t.account)
        // His own bank-to-MoMo move. W2-5 matches it with the MoMo half; here it is a debit.
        assertEquals("Bank to Wallet 0200000000 1 T260816", t.counterparty)
    }

    @Test
    fun `GCB credit - thousands commas`() {
        val t = gcb(
            "Hi Aaa\nYour A/C No:XXXX1234\nhas been credited GHS1,000.00\n" +
                "Desc: Transfer to 1000000001234 1 T260727\nDate: 2026-07-27 12:17\nBal: GHS 1,284.37",
        )
        assertEquals(Shape.GCB_CREDITED, t.shape)
        assertEquals(Direction.IN, t.direction)
        assertEquals(100_000L, t.amount)
        assertEquals(128_437L, t.balanceAfter)
    }

    @Test
    fun `GCB interest is a credit`() {
        val t = gcb(
            "Hi Aaa\nYour A/C No:XXXX1234\nhas been credited GHS0.37\nDesc: Interest Capitalization\n" +
                "Date: 2026-09-30 22:13\nBal: GHS 1,312.80",
        )
        assertEquals(Direction.IN, t.direction)
        assertEquals(37L, t.amount)
        assertEquals("Interest Capitalization", t.counterparty)
    }

    @Test
    fun `GCB overdrawn - a balance below zero`() {
        val t = gcb(
            "Hi Aaa\nYour A/C No:XXXX1234\nhas been debited GHS1,465.20\n" +
                "Desc: SAMPLE CO*ABCDEFG     +10000000000\nDate: 2026-08-15 00:26\nBal: GHS -512.30",
        )
        assertEquals(146_520L, t.amount)
        // ⚠ Negative. Read as zero or as unreadable, the next balance check would be wrong.
        assertEquals(-51_230L, t.balanceAfter)
        assertEquals("XXXX1234|2026-08-15 00:26|debited|146520|-51230|SAMPLE CO*ABCDEFG +10000000000", t.txId)
    }

    @Test
    fun `GCB debited a NEGATIVE amount - a debit reversed, so money came back`() {
        // ⚠ Real: "debited GHS-…" five minutes after a debit of the same amount with the same Desc,
        // and the balance went UP. Money in, never money out. (GCB also returned that debit's
        // fee without saying so; the balance check will show that difference, PLAN W2-4.)
        val t = gcb(
            "Hi Aaa\nYour A/C No:XXXX1234\nhas been debited GHS-760.00\n" +
                "Desc: B2W MTN 233200000000 1 200000000000\nDate: 2026-07-27 13:20\nBal: GHS 1,284.37",
        )
        assertEquals(Shape.GCB_DEBIT_REVERSED, t.shape)
        assertEquals(Direction.IN, t.direction)
        assertEquals(76_000L, t.amount)
        assertEquals(128_437L, t.balanceAfter)
        assertEquals("XXXX1234|2026-07-27 13:20|debited-|76000|128437|B2W MTN 233200000000 1 200000000000", t.txId)
    }

    @Test
    fun `GCB credited a negative amount has never been seen, so it is held for review`() {
        val r = MomoParser.parse(gcbCharge.replace("debited GHS12.00", "credited GHS-12.00"), GCB_SENDER)
        assertTrue("expected Unrecognised, got $r", r is ParseResult.Unrecognised)
    }

    @Test
    fun `S3 - a description cannot fake the balance`() {
        // Desc can carry a payer's narration. It is one line, and GCB's own Bal line is the
        // last line of the text, so a balance typed into Desc is never the one read.
        val t = gcb(gcbCharge.replace("ESERVICE BUNDLE CHARGE", "rent Bal: GHS 999.00 Date: 2026-01-01 00:00"))
        assertEquals(3_152L, t.balanceAfter)
        assertTrue(t.txId.contains("|2026-12-17 21:39|"))
    }

    @Test
    fun `GCB prepaid VISA card texts are out of scope, not money`() {
        // PROFILE § 6 Rule 8: GCB's prepaid VISA card texts are OUT. Both carry a balance, so
        // without naming them they would land in the review queue every sweep.
        assertNotMoney(
            "Dear AAA BBB. Your Prepaid Card VISA VPREPAID CLASSIC has been debited with  amount of " +
                ": 0.00 GHANA CEDIS. Your balance is 5.00 GHANA CEDIS. Please call 0800000000 for assistance",
            GCB_SENDER,
        )
        assertNotMoney(
            "Dear AAA BBB. Your Prepaid Card  has been credited with an amount of : 5 GHS. Your " +
                "balance is 5 GHS. Please call 0800000000 for assistance",
            GCB_SENDER,
        )
    }

    @Test
    fun `GCB codes and notices are not money`() {
        assertNotMoney(
            "If anyone asks for this code, STOP. It's a SCAM. We will NEVER ask for it. Only enter " +
                "it online by yourself. Code is: 123456",
            GCB_SENDER,
        )
        assertNotMoney(
            "Dear Cherished Customer,\nOur banking services have been fully restored.\n\nThank you " +
                "for your patience and understanding during the disruption. We sincerely appreciate " +
                "your continued trust in GCB.\n\nGCB, your bank for life.",
            GCB_SENDER,
        )
    }

    @Test
    fun `an unknown GCB shape that carries money goes to the review queue`() {
        val r = MomoParser.parse(
            "Hi Aaa, GHS 50.00 was moved on your A/C No:XXXX1234. Bal: GHS 81.52",
            GCB_SENDER,
        )
        assertTrue("expected Unrecognised, got $r", r is ParseResult.Unrecognised)
    }

    @Test
    fun `GCB wording from MTN's sender is not read as GCB`() {
        assertTrue(MomoParser.parse(gcbCharge, MTN_SENDER) !is ParseResult.Parsed)
    }

    // ------------------------------------------------------------------ CalBank

    private val calDebit =
        "A/C No.: 100*******123 has been debited with GHS 5.00 on 24 JUN 2026  Sample. Info: Cal " +
            "e-bundle charge. Avail. bal: GHS 13.40. Thank you."

    @Test
    fun `CalBank debit`() {
        val t = cal(calDebit)
        assertEquals(Wallet.CALBANK, t.wallet)
        assertEquals(Shape.CALBANK_DEBITED, t.shape)
        assertEquals(Direction.OUT, t.direction)
        assertEquals(500L, t.amount)
        assertEquals(1_340L, t.balanceAfter)
        assertEquals("Cal e-bundle charge", t.counterparty)
        assertEquals("100*******123", t.account)
        // Day only, no time, in this bank's text; with "which way", amount, balance and Info
        // the key is still unique.
        assertEquals("100*******123|24 JUN 2026|debited|500|1340|Cal e-bundle charge", t.txId)
    }

    @Test
    fun `CalBank credit`() {
        val t = cal(
            "A/C No.: 100*******123 has been credited with GHS 20.00 on 11 FEB 2026  BNK. Info: " +
                "CalPay Bank Online Txn. Avail. bal: GHS 33.40. Thank you.",
        )
        assertEquals(Shape.CALBANK_CREDITED, t.shape)
        assertEquals(Direction.IN, t.direction)
        assertEquals(2_000L, t.amount)
        assertEquals(3_340L, t.balanceAfter)
        assertEquals("CalPay Bank Online Txn", t.counterparty)
    }

    @Test
    fun `S3 - CalBank Info cannot fake the balance`() {
        val t = cal(calDebit.replace("Info: Cal e-bundle charge.", "Info: rent. Avail. bal: GHS 999.00."))
        assertEquals(1_340L, t.balanceAfter)
    }

    @Test
    fun `CalBank adverts, welcome and one-time passwords are not money`() {
        for (body in listOf(
            "3 DAYS TO GO! 5 lucky Abakade customers will each win GHS5,000 on October 15! Keep " +
                "depositing GHS500+ and earn more entries to WIN!",
            "Dear AAA BBB , Welcome to the CalBank Family. We are delighted to be your selected " +
                "banking partner. Your GHS Student Account 1000000000123 is successfully opened with " +
                "the Sample Branch. Call us Toll-free on 0800000000. CalBank, Forward Together!\n- - -\n" +
                "Initial Deposit recieved is GHS 10.00",
            "Your one-Time-password for your transaction is 123456.",
        )) assertNotMoney(body, CALBANK_SENDER)
    }

    // ----------------------------------------------------------------- helpers

    private fun gcb(body: String) = parsed(body, GCB_SENDER)
    private fun cal(body: String) = parsed(body, CALBANK_SENDER)

    private fun parsed(body: String, sender: String): ParsedTransaction {
        val r = MomoParser.parse(body, sender)
        assertTrue("parser refused a known-good message: $r", r is ParseResult.Parsed)
        return (r as ParseResult.Parsed).transaction
    }

    private fun assertNotMoney(body: String, sender: String) {
        val r = MomoParser.parse(body, sender)
        assertTrue("should be NotATransaction, got $r for: ${body.take(60)}", r is ParseResult.NotATransaction)
    }
}
