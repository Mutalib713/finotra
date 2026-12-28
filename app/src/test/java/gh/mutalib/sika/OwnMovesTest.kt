package gh.mutalib.sika

import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.data.toEntity
import gh.mutalib.sika.ledger.Me
import gh.mutalib.sika.ledger.OwnMoves
import gh.mutalib.sika.ledger.Reconciler
import gh.mutalib.sika.parser.CALBANK_SENDER
import gh.mutalib.sika.parser.GCB_SENDER
import gh.mutalib.sika.parser.MTN_SENDER
import gh.mutalib.sika.parser.MomoParser
import gh.mutalib.sika.parser.ParseResult
import gh.mutalib.sika.parser.TELECEL_SENDER
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PLAN W2-5 — "Moved between my wallets".
 *
 * Every text below keeps the exact wording, spacing and punctuation of a real one, with every
 * value replaced: the names, numbers, accounts, amounts and ids are placeholders.
 */
class OwnMovesTest {

    private val minute = 60_000L
    private val t0 = 1_766_000_000_000L

    /** Through the real parser and the real row mapper, as SmsIngest stores it. */
    private fun row(id: Long, sender: String, body: String, at: Long): TransactionEntity {
        val parsed = MomoParser.parse(body, sender)
        assertTrue("placeholder text must parse: $body", parsed is ParseResult.Parsed)
        return (parsed as ParseResult.Parsed).transaction.toEntity(at, body, sender).copy(id = id)
    }

    // ---- the texts ---------------------------------------------------------------------------

    private fun mtnOut(amount: String, to: String, txId: String, fee: String = "0.20") =
        "Payment made for GHS $amount to $to Current Balance: GHS 90.00 . " +
            "Available Balance: GHS 90.00. Reference: 1. Transaction ID: $txId. " +
            "Fee charged: GHS$fee Tax charged: 0. Download the MoMo App for a Faster & Easier " +
            "Experience. Click here: https://mtnmymomo.onelink.me/XJOt/MoMo"

    private fun mtnIn(amount: String, from: String, txId: String) =
        "Payment received for GHS $amount from $from  Current Balance: GHS 64.10 . " +
            "Available Balance: GHS 64.10. Reference: 1. Transaction ID: $txId. " +
            "TRANSACTION FEE: 0.00"

    private fun telecelIn(amount: String, from: String, txId: String) =
        "$txId Confirmed. You have received GHS$amount from MTN MOBILE MONEY with " +
            "transaction reference: Transfer From: $from  on 2026-12-17 at " +
            "18:21:25. Your Telecel Cash balance is GHS15.82.\nRef: 1.\nStay alert. Never share " +
            "your PIN or OTP with anyone or click unknown links. Protect your personal information."

    private fun gcb(account: String, verb: String, amount: String, desc: String, bal: String, name: String = "Kofi") =
        "Hi $name\nYour A/C No:$account\nhas been $verb GHS$amount\n" +
            "Desc: $desc\nDate: 2026-12-17 12:20\nBal: GHS $bal"

    // Placeholders: his name KOFI MENSAH, his number 0200000001 / 233200000001.
    private val me = Me(names = listOf(listOf("KOFI", "MENSAH")), numbers = setOf("200000001"))

    private val mtnToTelecelOut = row(1, MTN_SENDER, mtnOut("28.00", "TELECEL PUSH", "90000000101"), t0)
    private val mtnToTelecelIn =
        row(2, TELECEL_SENDER, telecelIn("28.00", "233200000001-KOFI MENSAH", "0000010000000101"), t0 + 30_000)

    // ---- matching ----------------------------------------------------------------------------

    @Test
    fun `MTN to his own Telecel - the in side names him, so the two are one move`() {
        val pairs = OwnMoves.match(listOf(mtnToTelecelOut, mtnToTelecelIn), me)
        assertEquals(listOf(1L to 2L), pairs.map { it.first.id to it.second.id })
    }

    @Test
    fun `the same amount from someone else is not his move`() {
        val other = row(2, TELECEL_SENDER, telecelIn("28.00", "233260000003-AMA OWUSU", "0000010000000102"), t0 + 30_000)
        assertEquals(0, OwnMoves.match(listOf(mtnToTelecelOut, other), me).size)
    }

    @Test
    fun `a relative who shares his surname is not him`() {
        // His full name must be there, every word of it, as whole words.
        val sister = row(2, TELECEL_SENDER, telecelIn("28.00", "233200000005-ABENA MENSAH", "0000010000000103"), t0 + 30_000)
        assertEquals(0, OwnMoves.match(listOf(mtnToTelecelOut, sister), me).size)
    }

    @Test
    fun `his number alone is enough, written either way`() {
        val byNumber = row(2, TELECEL_SENDER, telecelIn("28.00", "233200000001-K", "0000010000000104"), t0 + 30_000)
        assertEquals(1, OwnMoves.match(listOf(mtnToTelecelOut, byNumber), me).size)
    }

    @Test
    fun `ten minutes apart still matches, a second more does not`() {
        val atTen = mtnToTelecelIn.copy(occurredAt = t0 + 10 * minute)
        assertEquals(1, OwnMoves.match(listOf(mtnToTelecelOut, atTen), me).size)
        val late = mtnToTelecelIn.copy(occurredAt = t0 + 10 * minute + 1_000)
        assertEquals(0, OwnMoves.match(listOf(mtnToTelecelOut, late), me).size)
    }

    @Test
    fun `one pesewa different is not the same money`() {
        val off = row(2, TELECEL_SENDER, telecelIn("28.01", "233200000001-KOFI MENSAH", "0000010000000105"), t0 + 30_000)
        assertEquals(0, OwnMoves.match(listOf(mtnToTelecelOut, off), me).size)
    }

    @Test
    fun `an out and an in on the same wallet are never a move`() {
        val mtnIn = row(2, MTN_SENDER, mtnIn("28.00", "KOFI MENSAH", "90000000102"), t0 + 30_000)
        assertEquals(0, OwnMoves.match(listOf(mtnToTelecelOut, mtnIn), me).size)
    }

    @Test
    fun `MTN to his GCB account - Wallet to Bank with his number`() {
        val out = row(1, MTN_SENDER, mtnOut("90.00", "GCB Bank ova", "90000000103", fee = "0.00"), t0)
        val into = row(2, GCB_SENDER, gcb("XXXX0001", "credited", "90.00", "Wallet to Bank 0200000001 T261217", "151.40"), t0 + 15_000)
        assertEquals(1, OwnMoves.match(listOf(out, into), me).size)
    }

    @Test
    fun `GCB to his MTN - the MTN side names him`() {
        val out = row(1, GCB_SENDER, gcb("XXXX0001", "debited", "42.00", "Bank to Wallet 0200000001 1 T261217", "88.00"), t0)
        val into = row(2, MTN_SENDER, mtnIn("42.00", "KOFI MENSAH", "90000000104"), t0 + 13_000)
        assertEquals(1, OwnMoves.match(listOf(out, into), me).size)
    }

    @Test
    fun `between his two GCB accounts - both texts name the receiving account in full`() {
        val out = row(1, GCB_SENDER, gcb("XXXX0001", "debited", "26.00", "Transfer to 1000000000002 1 T261217", "95.00"), t0)
        val into = row(2, GCB_SENDER, gcb("XXXX0002", "credited", "26.00", "Transfer to 1000000000002 1 T261217", "61.00"), t0)
        assertTrue(Reconciler.chainOf(out) != Reconciler.chainOf(into))
        // No name anywhere in either description: the account number is the evidence.
        assertEquals(1, OwnMoves.match(listOf(out, into), Me()).size)
    }

    @Test
    fun `a bank greeting him by name is not evidence - only who and reference are`() {
        // Every GCB alert opens "Hi <name>", so the body would make every credit "his".
        val out = row(1, MTN_SENDER, mtnOut("26.00", "SOME SHOP", "90000000105"), t0)
        val into = row(2, GCB_SENDER, gcb("XXXX0001", "credited", "26.00", "SALARY PAYMENT", "61.00", name = "KOFI MENSAH"), t0 + 30_000)
        assertEquals(0, OwnMoves.match(listOf(out, into), me).size)
    }

    @Test
    fun `when two outs fit, the closest in time wins, and no row is used twice`() {
        val far = mtnToTelecelOut.copy(id = 3, txId = "far", occurredAt = t0 + 2 * minute)
        val secondIn = mtnToTelecelIn.copy(id = 4, txId = "TELECEL:second", occurredAt = t0 + 6 * minute)
        val pairs = OwnMoves.match(listOf(far, mtnToTelecelOut, mtnToTelecelIn, secondIn), me)
        assertEquals(setOf(1L to 2L, 3L to 4L), pairs.map { it.first.id to it.second.id }.toSet())
    }

    @Test
    fun `a pair he undid is never matched again`() {
        val undone = listOf(mtnToTelecelOut.copy(moveUndone = true), mtnToTelecelIn.copy(moveUndone = true))
        assertEquals(0, OwnMoves.match(undone, me).size)
        // ...and nor is either half, with anything else.
        assertEquals(0, OwnMoves.match(listOf(mtnToTelecelOut, mtnToTelecelIn.copy(moveUndone = true)), me).size)
    }

    @Test
    fun `rows already in a pair are left alone`() {
        val linked = listOf(
            mtnToTelecelOut.copy(moveWith = mtnToTelecelIn.txId),
            mtnToTelecelIn.copy(moveWith = mtnToTelecelOut.txId),
        )
        assertEquals(0, OwnMoves.match(linked, me).size)
    }

    @Test
    fun `a greyed bank debit is never half of a move`() {
        val out = row(1, GCB_SENDER, gcb("XXXX0001", "debited", "42.00", "Bank to Wallet 0200000001 1 T261217", "88.00"), t0)
            .copy(reconciled = gh.mutalib.sika.data.Reconciled.UNMOVED)
        val into = row(2, MTN_SENDER, mtnIn("42.00", "KOFI MENSAH", "90000000104"), t0 + 13_000)
        assertEquals(0, OwnMoves.match(listOf(out, into), me).size)
    }

    // ---- who he is ---------------------------------------------------------------------------

    @Test
    fun `his number is learned from a text that writes it beside his name`() {
        val learned = OwnMoves.identity(listOf(mtnToTelecelIn), typedName = "Kofi Mensah")
        assertEquals(listOf(listOf("KOFI", "MENSAH")), learned.names)
        assertEquals(setOf("200000001"), learned.numbers)
    }

    @Test
    fun `a number beside someone else's name is not his`() {
        val other = row(2, TELECEL_SENDER, telecelIn("28.00", "233260000003-AMA OWUSU", "0000010000000102"), t0)
        assertEquals(emptySet<String>(), OwnMoves.identity(listOf(other), typedName = "Kofi Mensah").numbers)
    }

    @Test
    fun `the bank's own greeting gives his name when he typed none`() {
        val alert = row(1, GCB_SENDER, gcb("XXXX0001", "debited", "24.00", "ESERVICE BUNDLE CHARGE", "33.00", name = "Kofi"), t0)
        assertEquals(listOf(listOf("KOFI")), OwnMoves.identity(listOf(alert), typedName = null).names)
    }

    @Test
    fun `knowing nothing about him matches nothing by name`() {
        val nobody = OwnMoves.identity(listOf(mtnToTelecelIn), typedName = null)
        assertEquals(Me(), nobody)
        assertEquals(0, OwnMoves.match(listOf(mtnToTelecelOut, mtnToTelecelIn), nobody).size)
    }

    @Test
    fun `CalBank's sender is on the approved list it reads from`() {
        // Not a move test, a guard: the matcher's banks are the wallets the read gate lets in.
        assertTrue(gh.mutalib.sika.sms.ApprovedSenders.isApproved(CALBANK_SENDER))
    }
}
