package gh.mutalib.sika

import gh.mutalib.sika.data.toEntity
import gh.mutalib.sika.parser.CALBANK_SENDER
import gh.mutalib.sika.parser.GCB_SENDER
import gh.mutalib.sika.parser.MTN_SENDER
import gh.mutalib.sika.parser.MomoParser
import gh.mutalib.sika.parser.ParseResult
import gh.mutalib.sika.parser.TELECEL_SENDER
import gh.mutalib.sika.parser.Wallet
import gh.mutalib.sika.sms.SmsIngest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * PLAN W2-1: every row knows its wallet, and the dedupe key is scoped to it (Sacred Rule 4).
 */
class WalletTest {

    @Test
    fun `each wallet is found by its exact sender`() {
        assertEquals(Wallet.MTN, Wallet.forSender(MTN_SENDER))
        assertEquals(Wallet.TELECEL, Wallet.forSender(TELECEL_SENDER))
        assertEquals(Wallet.GCB, Wallet.forSender(GCB_SENDER))
        assertEquals(Wallet.CALBANK, Wallet.forSender(CALBANK_SENDER))
        assertEquals(Wallet.GCB, Wallet.forSender(" gcb bank "))
        // Near misses are strangers, not wallets: MTN's advert senders, Telecel's airtime one.
        for (s in listOf("MTN", "MoMo", "T Cash", "Telecel", "GCB", "GTBank", "", null)) {
            assertNull("$s", Wallet.forSender(s))
        }
    }

    @Test
    fun `an MTN key is MTN's bare id, exactly as before schema 13`() {
        // This is what lets the upgrade leave every existing key, split item and debt line alone.
        assertEquals("90000000104", Wallet.MTN.dedupeKey("90000000104"))
    }

    @Test
    fun `the same digits in two wallets are two different keys`() {
        val keys = Wallet.entries.map { it.dedupeKey("0000010000000099", "Somebank") }
        assertEquals(keys.size, keys.toSet().size)
        assertEquals("TELECEL:0000010000000099", Wallet.TELECEL.dedupeKey("0000010000000099"))
        assertEquals("GCB:x", Wallet.GCB.dedupeKey("x"))
        assertEquals("CALBANK:x", Wallet.CALBANK.dedupeKey("x"))
    }

    @Test
    fun `two unknown senders never share a key`() {
        // Room for PLAN W2-8: the sender is part of an OTHER wallet's key.
        assertNotEquals(Wallet.OTHER.dedupeKey("123", "Ecobank"), Wallet.OTHER.dedupeKey("123", "Fidelity"))
        assertEquals("OTHER:Ecobank:123", Wallet.OTHER.dedupeKey("123", "Ecobank"))
    }

    @Test
    fun `a parsed Telecel text becomes a Telecel row with a scoped key`() {
        val body = "0000010000000001 confirmed. Your bundle purchase request of GHS3.00 on 2026-12-17 " +
            "has been received at 18:21:57. Kindly wait for confirmation. Your new Telecel Cash " +
            "balance is GHS7.15."
        val t = (MomoParser.parse(body, TELECEL_SENDER) as ParseResult.Parsed).transaction
        val row = t.toEntity(occurredAt = 5L, rawBody = body, sender = TELECEL_SENDER)
        assertEquals("TELECEL:0000010000000001", row.txId)
        assertEquals(Wallet.TELECEL, row.wallet)
        assertEquals(TELECEL_SENDER, row.sender)
        assertNull(row.account)
        // Sacred Rule 5: the date is the one passed in (Android's), never the text's.
        assertEquals(5L, row.occurredAt)
    }

    @Test
    fun `a GCB row carries its account and a GCB-scoped fingerprint`() {
        val body = "Hi Aaa\nYour A/C No:XXXX1234\nhas been debited GHS12.00\nDesc: ESERVICE BUNDLE CHARGE\n" +
            "Date: 2026-12-17 21:39\nBal: GHS 31.52"
        val row = (MomoParser.parse(body, GCB_SENDER) as ParseResult.Parsed).transaction.toEntity(9L, body)
        assertEquals("GCB:XXXX1234|2026-12-17 21:39|debited|1200|3152|ESERVICE BUNDLE CHARGE", row.txId)
        assertEquals(Wallet.GCB, row.wallet)
        assertEquals(GCB_SENDER, row.sender)
        assertEquals("XXXX1234", row.account)
        assertEquals(9L, row.occurredAt)
    }

    @Test
    fun `an MTN row is unchanged apart from its new columns`() {
        val body = "Payment made for GHS 5.00 to bbb Current Balance: GHS 202.45 . Available Balance: " +
            "GHS 202.45. Reference: 1. Transaction ID: 90000000104. Fee charged: GHS0.50 Tax charged: 0."
        val row = (MomoParser.parse(body) as ParseResult.Parsed).transaction.toEntity(1L, body)
        assertEquals("90000000104", row.txId)
        assertEquals(Wallet.MTN, row.wallet)
        assertEquals(MTN_SENDER, row.sender)
    }

    @Test
    fun `a queued text keeps its wallet and an MTN one keeps its old key`() {
        val mtn = SmsIngest.unparsedRow("odd text", receivedAt = 2000L, reason = "t")
        assertEquals("unparsed:2000:${"odd text".hashCode()}", mtn.txId)
        assertEquals(Wallet.MTN, mtn.wallet)

        val telecel = SmsIngest.unparsedRow("odd text", receivedAt = 2000L, reason = "t", sender = TELECEL_SENDER)
        assertEquals("unparsed:TELECEL:2000:${"odd text".hashCode()}", telecel.txId)
        assertEquals(Wallet.TELECEL, telecel.wallet)
        // And it is re-read with Telecel's parser, not MTN's.
        assertEquals(TELECEL_SENDER, SmsIngest.senderOf(telecel))
        // A row from before schema 13 has no sender: it was MTN's.
        assertEquals(MTN_SENDER, SmsIngest.senderOf(mtn.copy(sender = null)))
    }
}
