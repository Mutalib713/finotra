package gh.mutalib.sika

import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.MTN_SENDER
import gh.mutalib.sika.parser.MomoParser
import gh.mutalib.sika.parser.ParseResult
import gh.mutalib.sika.parser.ParsedTransaction
import gh.mutalib.sika.parser.Shape
import gh.mutalib.sika.parser.TELECEL_SENDER
import gh.mutalib.sika.parser.Wallet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **Telecel Cash's golden suite (PLAN W2-2). Like `ParserTest`, it only ever grows.**
 *
 * Every message below is one of the real shapes found in the `T-CASH` texts on Mutalib's
 * phone on 2026-12-18 (171 texts, read with his permission). The wording, spacing, line
 * breaks and punctuation are copied exactly — double spaces, `..`, a missing final full stop
 * and all — because those are what a parser trips on. **Names, phone numbers, amounts,
 * balances and transaction ids are replaced** (PROFILE § 12): none of them is his.
 *
 * Written BEFORE the Telecel parser existed, per the rule in PROFILE § 12.
 */
class TelecelParserTest {

    // ------------------------------------------------------------------ money out

    @Test
    fun `bundle purchase request - money out, id at the start`() {
        // ×74, his commonest Telecel text. Telecel takes the money at once ("Your new …
        // balance") and sends a separate refund text if the bundle fails (see reversal below).
        val t = parsed(
            "0000010000000001 confirmed. Your bundle purchase request of GHS3.00 on 2026-12-17 " +
                "has been received at 18:21:57. Kindly wait for confirmation. Your new Telecel " +
                "Cash balance is GHS7.15.",
        )
        assertEquals(Wallet.TELECEL, t.wallet)
        assertEquals(Shape.TELECEL_BUNDLE, t.shape)
        assertEquals(Direction.OUT, t.direction)
        assertEquals(300L, t.amount)
        assertEquals(715L, t.balanceAfter)
        // ⚠ 16 digits WITH its leading zeros. Read as a number it would lose them.
        assertEquals("0000010000000001", t.txId)
        assertEquals(0L, t.fee)
        assertNull("no E-levy is written in this text: unknown, not zero", t.tax)
        // "bundle" is what the keyword guess files under Data.
        assertEquals("Telecel bundle", t.counterparty)
        assertNull(t.reference)
        assertNull(t.account)
    }

    @Test
    fun `voice bundle purchase request`() {
        val t = parsed(
            "0000010000000013 confirmed. Your voice bundle purchase request of GHS5.00 to " +
                "0200000013 on 2026-01-27 has been received at 17:03:46. Kindly wait for " +
                "confirmation. Your Telecel Cash balance is GHS8.50.",
        )
        assertEquals(Shape.TELECEL_VOICE_BUNDLE, t.shape)
        assertEquals(Direction.OUT, t.direction)
        assertEquals(500L, t.amount)
        assertEquals(850L, t.balanceAfter)
        assertEquals("0000010000000013", t.txId)
        assertEquals("Voice bundle for 0200000013", t.counterparty)
    }

    private val sentToTelecel =
        "0000010000000004 Confirmed. GHS100.00 sent to 0200000004 - YAW BOATENG on 2026-10-25 " +
            "at 13:21:44. Your Telecel Cash balance is GHS3.18. You were charged GHS0.00. Your " +
            "E-levy charge is GHS0.00. Do more with Telecel Cash! Reference: 1.\nSending money " +
            "from Telecel Cash to Telecel Cash remains FREE on the Telecel Play App. Download the " +
            "App https://telecel.me/TelecelPlayApp and continue to enjoy the convenience.\nSendi k3k3!"

    @Test
    fun `sent to a Telecel number - fee and E-levy`() {
        val t = parsed(sentToTelecel)
        assertEquals(Shape.TELECEL_SENT, t.shape)
        assertEquals(Direction.OUT, t.direction)
        assertEquals(10_000L, t.amount)
        assertEquals(318L, t.balanceAfter)
        assertEquals(0L, t.fee)
        // ⚠ The E-levy is stored as TAX, always. It is the government's levy, the same thing
        // MTN writes as "Tax charged", and the balance check subtracts tax the same way.
        assertEquals(0L, t.tax)
        assertEquals("0200000004 - YAW BOATENG", t.counterparty)
        assertEquals("1", t.reference)
    }

    @Test
    fun `sent to another network - two spaces, the network in the name, a real fee and levy`() {
        // Real texts all carried an E-levy of GHS0.00; the levy here is changed to 0.50 so the
        // test proves it is read at all. The wording is untouched.
        val t = parsed(
            "0000010000000005 Confirmed. GHS64.00 sent to  0240000005 KWAME ASANTE on MTN MOBILE " +
                "MONEY on 2026-09-01 at 10:27:35. Your Telecel Cash balance is GHS52.73. You were " +
                "charged GHS0.38. Your E-levy charge is GHS0.50. Sending money from Telecel Cash to " +
                "Telecel Cash remains FREE on the Telecel Play App. Download the App " +
                "https://telecel.me/TelecelPlayApp and continue to enjoy the convenience.\n" +
                "Reference: 1. \nSendi k3k3!",
        )
        assertEquals(Shape.TELECEL_SENT, t.shape)
        assertEquals(6_400L, t.amount)
        assertEquals(38L, t.fee)
        assertEquals(50L, t.tax)
        assertEquals(5_273L, t.balanceAfter)
        // ⚠ "to  0240…" has TWO spaces, and the network stays in the name: W2-5 needs to see
        // that this money went to MTN to match it with its other half.
        assertEquals("0240000005 KWAME ASANTE on MTN MOBILE MONEY", t.counterparty)
        assertEquals("1", t.reference)
    }

    @Test
    fun `bought airtime`() {
        val t = parsed(
            "0000010000000006 Confirmed. You bought GHS2.00 of airtime for 233200000006 on " +
                "2026-10-01 at 10:27:25. Your Telecel Cash balance is GHS2.91.",
        )
        assertEquals(Shape.TELECEL_AIRTIME, t.shape)
        assertEquals(Direction.OUT, t.direction)
        assertEquals(200L, t.amount)
        assertEquals(291L, t.balanceAfter)
        assertEquals("0000010000000006", t.txId)
        // "airtime" is what the keyword guess files under Airtime.
        assertEquals("Airtime for 233200000006", t.counterparty)
    }

    @Test
    fun `paid to a merchant - reference with Telecel's double full stop`() {
        val t = parsed(
            "0000010000000008 Confirmed. GHS17.25 paid to 700000 - Inv.Debit on 2026-09-05 at " +
                "07:32:13. Your new Telecel Cash balance is GHS6.12. You were charged GHS0.00. " +
                "Your E-levy charge is GHS0.00. Reference: Sample Express.. \nSendi k3k3!",
        )
        assertEquals(Shape.TELECEL_PAID, t.shape)
        assertEquals(Direction.OUT, t.direction)
        assertEquals(1_725L, t.amount)
        assertEquals(612L, t.balanceAfter)
        // ⚠ The merchant's own name has a full stop in it: "Inv.Debit".
        assertEquals("700000 - Inv.Debit", t.counterparty)
        // `..` is Telecel cutting a long reference short. Both dots go.
        assertEquals("Sample Express", t.reference)
        assertEquals(0L, t.tax)
    }

    @Test
    fun `paid to a merchant - thousands comma and two spaces inside the name`() {
        val t = parsed(
            "0000010000000009 Confirmed. GHS3,742.65 paid to 100000 - PAYSTACK  II on 2026-09-11 " +
                "at 11:05:48. Your new Telecel Cash balance is GHS211.90. You were charged GHS0.00. " +
                "Your E-levy charge is GHS0.00. Reference: Sample University of Sc.. \nSendi k3k3!",
        )
        assertEquals(374_265L, t.amount)
        assertEquals(21_190L, t.balanceAfter)
        assertEquals("100000 - PAYSTACK  II", t.counterparty)
        assertEquals("Sample University of Sc", t.reference)
    }

    @Test
    fun `withdrawn at an agent is a cash-out`() {
        val t = parsed(
            "0000010000000010 Confirmed. You have withdrawn GHS100.00 from A00000 - SAMPLE KUSI " +
                "ENT on 2026-02-01 at 10:04:35. Your Telecel Cash balance is GHS9.40.",
        )
        assertEquals(Shape.TELECEL_WITHDRAWN, t.shape)
        assertEquals(Direction.OUT, t.direction)
        assertEquals(10_000L, t.amount)
        assertEquals(940L, t.balanceAfter)
        assertEquals("A00000 - SAMPLE KUSI ENT", t.counterparty)
        // Treated like MTN's Cash Out everywhere a cash-out matters (never auto-named, the
        // "what was it for?" question).
        assertTrue(t.shape.isCashOut)
    }

    @Test
    fun `withdrawn - apostrophes and a thousands comma`() {
        val t = parsed(
            "0000010000000016 Confirmed. You have withdrawn GHS3,000.00 from 100000 - SAMPLE'S " +
                "DAY'S END ENTERPRISE 2 on 2025-12-01 at 10:33:16. Your Telecel Cash balance is " +
                "GHS118.07.",
        )
        assertEquals(300_000L, t.amount)
        assertEquals(11_807L, t.balanceAfter)
        assertEquals("100000 - SAMPLE'S DAY'S END ENTERPRISE 2", t.counterparty)
    }

    // ------------------------------------------------------------------- money in

    private val receivedFromMtn =
        "0000010000000002 Confirmed. You have received GHS10.00 from MTN MOBILE MONEY with " +
            "transaction reference: Transfer From: 233200000001-KOFI MENSAH  on 2026-12-17 at " +
            "18:21:25. Your Telecel Cash balance is GHS15.82.\nRef: 1.\nStay alert. Never share " +
            "your PIN or OTP with anyone or click unknown links. Protect your personal information."

    @Test
    fun `received from MTN MoMo - the payer is the Transfer From part`() {
        // ×22 on his phone, most of them his OWN MTN-to-Telecel moves. PLAN W2-5 matches those
        // with their MTN half, so the payer's number and name must survive the parse.
        val t = parsed(receivedFromMtn)
        assertEquals(Shape.TELECEL_RECEIVED, t.shape)
        assertEquals(Direction.IN, t.direction)
        assertEquals(1_000L, t.amount)
        assertEquals(1_582L, t.balanceAfter)
        assertEquals("0000010000000002", t.txId)
        assertEquals("233200000001-KOFI MENSAH", t.counterparty)
        // `Ref:` (not `Reference:`) is what the payer typed on the MTN side.
        assertEquals("1", t.reference)
    }

    @Test
    fun `received from MTN MoMo - text cut off straight after the reference`() {
        // Six real texts end at "Ref: 1" with no full stop and nothing after it.
        val t = parsed(
            "0000010000000017 Confirmed. You have received GHS10.00 from MTN MOBILE MONEY with " +
                "transaction reference: Transfer From: 233200000001-KOFI MENSAH  on 2026-11-23 at " +
                "19:15:35. Your Telecel Cash balance is GHS15.81.\nRef: 1",
        )
        assertEquals(1_581L, t.balanceAfter)
        assertEquals("1", t.reference)
    }

    @Test
    fun `received from AirtelTigo Money - an empty reference line`() {
        val t = parsed(
            "0000010000000018 Confirmed. You have received GHS45.00 from ATMoney with transaction " +
                "reference: Transfer From: 233260000003-AMA OWUSU  on 2026-08-01 at 10:00:00. Your " +
                "Telecel Cash balance is GHS64.20.\n.\nStay alert. Never share your PIN or OTP with " +
                "anyone or click unknown links. Protect your personal information.",
        )
        assertEquals(4_500L, t.amount)
        assertEquals("233260000003-AMA OWUSU", t.counterparty)
        assertNull("a lone full stop is not a reference", t.reference)
    }

    @Test
    fun `received from a Telecel number - Reference spelled out, no final full stop`() {
        val t = parsed(
            "0000010000000003 Confirmed. You have received GHS30.00 from 0200000002 - AMA OWUSU on " +
                "2026-10-02 at 09:11:12. Your Telecel Cash balance is GHS34.10. Reference: 1.\n" +
                "Stay alert. Never share your PIN or OTP with anyone or click unknown links. " +
                "Protect your personal information",
        )
        assertEquals(Shape.TELECEL_RECEIVED, t.shape)
        assertEquals(3_000L, t.amount)
        assertEquals(3_410L, t.balanceAfter)
        assertEquals("0200000002 - AMA OWUSU", t.counterparty)
        assertEquals("1", t.reference)
    }

    @Test
    fun `received - thousands commas in amount and balance`() {
        val t = parsed(
            "0000010000000019 Confirmed. You have received GHS6,200.00 from MTN MOBILE MONEY with " +
                "transaction reference: Transfer From: 233200000009-ABENA SAMPLE  on 2026-09-11 at " +
                "11:02:22. Your Telecel Cash balance is GHS6,200.43.\nRef: 1.\nStay alert. Never " +
                "share your PIN or OTP with anyone or click unknown links. Protect your personal " +
                "information.",
        )
        assertEquals(620_000L, t.amount)
        assertEquals(620_043L, t.balanceAfter)
    }

    @Test
    fun `Quick Pay payment received`() {
        val t = parsed(
            "0000010000000014 confirmed. You have received GHS40.00 as payment from Quick Pay on " +
                "2025-12-02 at 10:11:07. Your new Telecel Cash balance is GHS187.64.",
        )
        assertEquals(Shape.TELECEL_QUICK_PAY, t.shape)
        assertEquals(Direction.IN, t.direction)
        assertEquals(4_000L, t.amount)
        assertEquals(18_764L, t.balanceAfter)
        assertEquals("Quick Pay", t.counterparty)
    }

    @Test
    fun `deposit - the date comes FIRST in this one`() {
        val t = parsed(
            "0000010000000007 Confirmed. On 2026-10-02 at 10:56:22, a deposit of GHS35.00 was made " +
                "to your account from SAMPLE VENTURES. Your balance is GHS41.59.\nStay alert. Never " +
                "share your PIN or OTP with anyone or click unknown links. Protect your personal " +
                "information.",
        )
        assertEquals(Shape.TELECEL_DEPOSIT, t.shape)
        assertEquals(Direction.IN, t.direction)
        assertEquals(3_500L, t.amount)
        // ⚠ "Your balance is" — a FOURTH wording of Telecel's balance.
        assertEquals(4_159L, t.balanceAfter)
        assertEquals("SAMPLE VENTURES", t.counterparty)
        assertTrue("a deposit at an agent is treated like MTN's Cash In", t.shape.isCashIn)
    }

    @Test
    fun `deposit - a name with two spaces and a trailing letter`() {
        val t = parsed(
            "0000010000000020 Confirmed. On 2026-10-03 at 10:40:26, a deposit of GHS28.00 was made " +
                "to your account from SAMPLE COMPANY LTD  I. Your balance is GHS30.47.\nStay alert. " +
                "Never share your PIN or OTP with anyone or click unknown links. Protect your " +
                "personal information.",
        )
        assertEquals("SAMPLE COMPANY LTD  I", t.counterparty)
        assertEquals(3_047L, t.balanceAfter)
    }

    @Test
    fun `interest - no transaction id, so the key is built from the period`() {
        val t = parsed(
            "Dear customer, you have received GHS0.01 from Telecel Cash as interest earned on your " +
                "mobile money wallet for the period July 2026 to September 2026. Your new balance " +
                "is GHS9.64.",
        )
        assertEquals(Shape.TELECEL_INTEREST, t.shape)
        assertEquals(Direction.IN, t.direction)
        assertEquals(1L, t.amount)
        assertEquals(964L, t.balanceAfter)
        assertEquals("Telecel Cash interest", t.counterparty)
        // ⚠ No id anywhere in the text. One interest text per quarter, so the period names it;
        // amount and balance make it certain. The period's words are used for the KEY only,
        // never as the row's date (Sacred Rule 5).
        assertEquals("interest|July 2026 to September 2026|1|964", t.txId)
    }

    @Test
    fun `two interest texts for different quarters get different keys`() {
        val a = parsed(
            "Dear customer, you have received GHS0.01 from Telecel Cash as interest earned on your " +
                "mobile money wallet for the period April 2026 to June 2026. Your new balance is GHS2.85.",
        )
        val b = parsed(
            "Dear customer, you have received GHS0.01 from Telecel Cash as interest earned on your " +
                "mobile money wallet for the period July 2026 to September 2026. Your new balance is GHS2.85.",
        )
        assertTrue(a.txId != b.txId)
    }

    @Test
    fun `data bundle reversal - money back in, naming the purchase it reverses`() {
        val t = parsed(
            "0000010000000011 confirmed. Sorry, your data bundle purchase was unsuccessful. Reversal " +
                "of transaction 0000010000000012 has been successful  on 2026-10-24  at 10:45:53. " +
                "GHS5.00 has been refunded. Your Telecel Cash balance is GHS9.63",
        )
        assertEquals(Shape.TELECEL_REVERSAL, t.shape)
        assertEquals(Direction.IN, t.direction)
        assertEquals(500L, t.amount)
        // No final full stop on this one.
        assertEquals(963L, t.balanceAfter)
        // The reversal's OWN id, not the one it reverses.
        assertEquals("0000010000000011", t.txId)
        assertEquals("Telecel bundle refund", t.counterparty)
        // The reversed purchase is kept where search finds it.
        assertEquals("Reversal of transaction 0000010000000012", t.reference)
    }

    // ----------------------------------------------------------- not money at all

    @Test
    fun `received airtime - the SAME id as the purchase, and not money`() {
        // ⚠ Buying airtime for yourself sends two texts with one id. The purchase above is the
        // money; this one only says the airtime arrived. Counting it would add GHS 2 of income
        // that never happened — and its id would be refused as a duplicate anyway, by luck.
        assertNotMoney(
            "Transaction ID: 0000010000000006 confirmed from 555. You have received airtime of " +
                "GHS2.00 from 233200000006 - AAA BBB on 2026-10-01 at 10:27:25.",
        )
    }

    @Test
    fun `failed transactions moved no money`() {
        assertNotMoney(
            "Transaction failed. \nYou do not have enough money in your Telecel Cash account to " +
                "perform this transaction. \nYour Telecel Cash balance is \nGHS3.05.",
        )
        assertNotMoney(
            "Failed. Your Transfer of GHS10.00 sent to 0500000000 - AAA BBB on MTN MOBILE MONEY on " +
                "2026-04-24 at 21:35:24 was unsuccessful. Your Telecel Cash balance is ##missing " +
                "'Transaction.Debit.IdentityAccountBalance'##. Please try again.",
        )
        assertNotMoney(
            "Failed. Telecel Cash cannot authorise the transaction. For more information call  " +
                "Customer Service on 100.",
        )
    }

    @Test
    fun `a balance check carries an id and a balance but moved nothing`() {
        assertNotMoney(
            "0000010000000015 Confirmed. Your Telecel Cash wallet balance is  GHS6.12 . Stay alert. " +
                "Never share your PIN or OTP with anyone or click unknown links. Protect your " +
                "personal information.",
        )
    }

    @Test
    fun `wrong PIN, welcome and activation texts`() {
        assertNotMoney("You entered the wrong PIN. Please try again.")
        assertNotMoney(
            "Welcome to Telecel Cash. To activate your account, dial *110# and enter 0. Follow " +
                "prompts to create your own PIN. Call 100 for help. Thank you!",
        )
        assertNotMoney("Your identity in Telecel Cash is activated successfully.")
    }

    @Test
    fun `an unknown Telecel shape that carries money goes to the review queue`() {
        val r = MomoParser.parse(
            "0000010000000021 Confirmed. You have paid GHS9.00 for something new on 2026-12-01 at " +
                "10:00:00. Your Telecel Cash balance is GHS1.00.",
            TELECEL_SENDER,
        )
        assertTrue("expected Unrecognised, got $r", r is ParseResult.Unrecognised)
    }

    // ---------------------------------- S3: what the payer typed is hostile text

    @Test
    fun `S3 - a reference cannot fake the balance, the id or the direction`() {
        val t = parsed(
            receivedFromMtn.replace(
                "Ref: 1.",
                "Ref: Your Telecel Cash balance is GHS999.00. 0000019999999999 Confirmed. GHS900.00 " +
                    "sent to X on 2026-01-01 at 00:00:00. Transaction failed.",
            ),
        )
        assertEquals(Direction.IN, t.direction)
        assertEquals(1_000L, t.amount)
        assertEquals(1_582L, t.balanceAfter)
        assertEquals("0000010000000002", t.txId)
    }

    @Test
    fun `S3 - a merchant reference cannot fake the fee or the levy`() {
        val t = parsed(
            "0000010000000008 Confirmed. GHS17.25 paid to 700000 - Inv.Debit on 2026-09-05 at " +
                "07:32:13. Your new Telecel Cash balance is GHS6.12. You were charged GHS0.00. " +
                "Your E-levy charge is GHS0.00. Reference: You were charged GHS9.00. Your E-levy " +
                "charge is GHS9.00.. \nSendi k3k3!",
        )
        assertEquals(0L, t.fee)
        assertEquals(0L, t.tax)
        assertEquals(612L, t.balanceAfter)
    }

    @Test
    fun `S3 - a Telecel sentence that is not at the start is not trusted`() {
        val r = MomoParser.parse("Advert. $sentToTelecel", TELECEL_SENDER)
        assertTrue("expected Unrecognised, got $r", r is ParseResult.Unrecognised)
    }

    // ------------------------------------------- the wallet comes from the SENDER

    @Test
    fun `Telecel wording from MTN's sender is never read as Telecel`() {
        // The sender decides the wallet. A text from MobileMoney is read by MTN's shapes only.
        val r = MomoParser.parse(sentToTelecel, MTN_SENDER)
        assertTrue("expected not Parsed, got $r", r !is ParseResult.Parsed)
    }

    @Test
    fun `MTN wording from Telecel's sender is never read as MTN`() {
        val r = MomoParser.parse(
            "Payment made for GHS 5.00 to bbb Current Balance: GHS 202.45 . Available Balance: " +
                "GHS 202.45. Reference: 1. Transaction ID: 90000000104. Fee charged: GHS0.50 " +
                "Tax charged: 0.",
            TELECEL_SENDER,
        )
        assertTrue("expected not Parsed, got $r", r !is ParseResult.Parsed)
    }

    @Test
    fun `the sender is matched exactly, ignoring case`() {
        assertEquals(Wallet.TELECEL, parsed(sentToTelecel, "t-cash").wallet)
        // `T Cash` (the advert sender, 98 texts) and `Telecel` (airtime, 475) are not T-CASH.
        for (sender in listOf("T Cash", "T_Cash", "Telecel")) {
            assertTrue(sender, MomoParser.parse(sentToTelecel, sender) is ParseResult.NotATransaction)
        }
    }

    private fun parsed(body: String, sender: String = TELECEL_SENDER): ParsedTransaction {
        val r = MomoParser.parse(body, sender)
        assertTrue("parser refused a known-good message: $r", r is ParseResult.Parsed)
        return (r as ParseResult.Parsed).transaction
    }

    private fun assertNotMoney(body: String) {
        val r = MomoParser.parse(body, TELECEL_SENDER)
        assertTrue("should be NotATransaction, got $r for: ${body.take(60)}", r is ParseResult.NotATransaction)
    }
}
