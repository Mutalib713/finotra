package gh.mutalib.sika

import gh.mutalib.sika.accounts.FindAccounts
import gh.mutalib.sika.parser.AutoReader
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.ParseResult
import gh.mutalib.sika.parser.ParsedTransaction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The automatic reader against wordings real Ghanaian senders use, for senders Sika has no reader
 * of its own for: AT Money (AirtelTigo), GhanaPay and Ecobank.
 *
 * The wordings come from the public tests of Trackitt, another Ghanaian SMS tracker
 * (github.com/Ayko-Technologies/Trackitt, Apache-2.0, read 2026-12-23), whose author checked them
 * against real inboxes. Names, numbers, amounts and ids are placeholders.
 *
 * ⚠ Second-hand, and only three AT Money ones: sent, received and paid. Cash-out, cash-in, airtime
 * and failed transfers are still unseen, which is why AT Money has no reader of its own yet.
 */
class PublishedWordingsTest {
    private val at = 1_766_000_000_000L

    private fun read(body: String): ParsedTransaction {
        val r = AutoReader.read(body, at)
        assertTrue("expected a reading, got $r for: $body", r is ParseResult.Parsed)
        return (r as ParseResult.Parsed).transaction
    }

    private fun ignored(body: String) {
        val r = AutoReader.read(body, at)
        assertTrue("expected set aside, got $r for: $body", r is ParseResult.NotATransaction)
    }

    private fun atSent(id: String, balance: String = "100.00") =
        "Dear Customer, you have sent GHS 20.00 to KOFI MENSAH, mobile money wallet 0270000001. Charge: GHS 0.20 " +
            "ELevy:GHS 0.00. Your Curr Bal: GHS $balance, Avail Bal: GHS $balance. Trans ID: $id, GHIPSS ID:400270392806"

    @Test
    fun `AT Money sent`() {
        val t = read(atSent("GM260328.1028.C04014"))
        assertEquals(Direction.OUT, t.direction)
        assertEquals(20_00L, t.amount)
        assertEquals(20L, t.fee)
        assertEquals(100_00L, t.balanceAfter)
        assertEquals("KOFI MENSAH", t.counterparty)
    }

    @Test
    fun `AT Money received`() {
        val t = read(
            "Dear Customer, you have received GH¢ 50.00 from AMA OWUSU 0240000001 in reference to school fees. " +
                "Your Curr Bal:GH¢ 70.00, Avail Bal: GH¢ 70.00 Trans ID: GW230805.1447.A06574, GHIPSS ID:02687891433",
        )
        assertEquals(Direction.IN, t.direction)
        assertEquals(50_00L, t.amount)
        assertEquals(70_00L, t.balanceAfter)
        assertEquals("AMA OWUSU", t.counterparty)
        assertEquals("school fees", t.reference)
    }

    @Test
    fun `AT Money paid`() {
        val t = read(
            "You have paid GHS5.00 to DATA in reference to 111MB. Your new balance is GHS15.00. " +
                "Trans ID: MM260401.1914.D05432 E-Levy:GHS 0.00",
        )
        assertEquals(Direction.OUT, t.direction)
        assertEquals(5_00L, t.amount)
        assertEquals(15_00L, t.balanceAfter)
        assertEquals("DATA", t.counterparty)
        assertEquals("111MB", t.reference)
    }

    /** AT Money ids start with the date, so stopping at the first dot made a whole day one transaction. */
    @Test
    fun `two AT Money transfers on one day are two transactions`() {
        assertNotEquals(read(atSent("GM260328.1028.C04014")).txId, read(atSent("GM260328.1533.C07720")).txId)
        assertNotEquals(
            read(atSent("GM260328.1028.C04014")).txId,
            read(atSent("GM260328.1533.C07720", balance = "79.80")).txId,
        )
    }

    /** GhanaPay names the payment it is undoing, so the refund carries the payment's id. */
    @Test
    fun `a reversal is not mistaken for the payment it undoes`() {
        val paid = read("You have transferred GHS 300.00 to 0240000001 MTN MOBILE MONEY. Ref: Rent. Transaction ID: 624600000001. Balance: GHS 150.00.")
        val undone = read("Hello KOFI MENSAH, transaction with ID 624600000001, GHS 300 at: 03-09-2026 09:00:00 was reversed successfully. Wallet Balance: GHS 450.00")
        assertEquals(Direction.OUT, paid.direction)
        assertEquals(Direction.IN, undone.direction)
        assertEquals(450_00L, undone.balanceAfter)
        assertNotEquals(paid.txId, undone.txId)
    }

    @Test
    fun `GhanaPay received`() {
        val t = read("You have received GHS 2500.00 from 0240000002, KOFI MENSAH. Reference: upkeep . Transaction ID: 621300000002. Transaction Date: 01-AUG-2026. Balance: GHS 2500.00")
        assertEquals(Direction.IN, t.direction)
        assertEquals(2500_00L, t.amount)
        assertEquals("upkeep", t.reference)
    }

    @Test
    fun `Ecobank writes eleven pesewas as a bare point eleven`() {
        val t = read("GHS .11 Debited from ac 144******001 REF:H28TEST00000001 CHARGE REF:500000001  VODAFONE_CASH MOBILE NO 233200000001 on 13-MAR-23. Your Available Balance is GHS 100.00. Do not respond to unsolicited SMS and emails.")
        assertEquals(Direction.OUT, t.direction)
        assertEquals(11L, t.amount)
        assertEquals(100_00L, t.balanceAfter)
    }

    @Test
    fun `an old Ecobank card payment`() {
        val t = read("GHS 5.00 debited from ac xxxx0001 POS PURCHASE (ON-US)-ExpressPay Gh          Accra          GH on 31-Mar-20. Your Available Balance is GHS 400.00")
        assertEquals(Direction.OUT, t.direction)
        assertEquals(5_00L, t.amount)
        assertEquals(400_00L, t.balanceAfter)
    }

    @Test
    fun `a bank alert that marks credit and debit with two letters`() {
        val credit = read("Alert\nAmount:GHS100.00Cr\nAcc No: 043******0001\nDate: 04-08-2026,15:59\nDesc: CASHDEP ACME LTD ,ACCRA BR - 043\nAvail Bal:GHS100.00")
        assertEquals(Direction.IN, credit.direction)
        val debit = read("Acct: ****1234 Amt: GHS 45.50 DR Desc: POS SHOPRITE ACCRA MALL Avail Bal: GHS 1,204.10")
        assertEquals(Direction.OUT, debit.direction)
        assertEquals(1204_10L, debit.balanceAfter)
        val first = read("Debit\nAmt:GHS50.00\nAcc:003******915\nDesc:STAMP DUTY FOR 1 TXNS\nDate:25/07/2026\nAvail Bal:GHS1,546.86")
        assertEquals(Direction.OUT, first.direction)
    }

    @Test
    fun `money that has not moved yet is not a transaction`() {
        ignored("QWIKLOAN: GHS 21.38 will be deducted from your account today to repay your loan.")
        ignored("Valued customer, the transfer of GHS 100.00 to 233550000001 has been withheld and is pending reversal within 15 days.")
        ignored("Enter code 155867 to pay GHS 100.00 to ACME Ltd. DO NOT SHARE with anyone.")
    }

    @Test
    fun `adverts with amounts in them are set aside`() {
        ignored("Get 1.45GB at GHs4.5 only on Telecel Cash. Dial *110# now and select options 3,3 to enjoy.")
        ignored("Your balance is low! Get SOS Credit of GHs 5.00 and pay back on your next recharge. Reply \"A\" to this SMS.")
        ignored("Congrats! you have purchased a Mashup of Ghc5 to be used for all networks. Dial *550# to check balance.")
        ignored("We have 20,000 GHC to give you!! Reply SUB for a chance to win!")
    }

    /**
     * A shop that texts "you paid GHS 150" is repeating what MTN or the bank already said. Ticked,
     * every payment there would count twice, so Sika must not tick it by itself.
     */
    @Test
    fun `a sender whose texts never show a balance is not ticked for him`() {
        val receipts = (1..5).map { "SHELLPAY" to "You have successfully paid GHS 15$it.00 to Shell Ring Road, in reference to 12. Ref #: 550000000000$it" }
        val found = FindAccounts.scan(receipts.asSequence()).found.single()
        assertEquals(FindAccounts.Status.IDENTIFY, found.status)
        assertEquals(false, found.ticked)
    }

    @Test
    fun `AT Money is offered and ticked`() {
        val texts = (1..4).map { "ATMoney" to atSent("GM26032$it.1028.C04014") }
        val found = FindAccounts.scan(texts.asSequence()).found.single()
        assertEquals(FindAccounts.Status.AUTO_READ, found.status)
        assertEquals(true, found.ticked)
    }
}
