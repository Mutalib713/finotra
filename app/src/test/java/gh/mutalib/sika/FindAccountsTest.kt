package gh.mutalib.sika

import gh.mutalib.sika.accounts.FindAccounts
import gh.mutalib.sika.accounts.FindAccounts.Status
import gh.mutalib.sika.parser.GCB_SENDER
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** PLAN W2-7 — "Find my accounts", the engine. Made-up senders and texts, placeholder values. */
class FindAccountsTest {

    private val now = 1_766_000_000_000L

    private val bankDebit = "Your A/C No:XXXX1234 has been debited GHS 19.87\nDesc: SMS ALERT\nDate: 2026-12-05 09:10\nBal: GHS 77.59"
    private val walletSend = "You have sent GHS 23.47 to KOFI MENSAH. Fee: GHS 0.37. Your new balance is GHS 61.83. Trans ID: 4400000001."
    private val walletIn = "You have received GHS 14.29 from SAMPLE PERSON. Your balance is GHS 47.17. Trans ID: 4400000002."
    private val advert = "Enjoy 50% extra when you buy a GHS 37 bundle! Dial *500# now. T&Cs apply."
    private val otp = "Your OTP for payment of GHS 47.17 is 482913. Do not share it with anyone."
    private val chat = "See you at 6, bring the GHS 23 you owe me lol"

    private val gcbText = "Hi Kofi\nYour A/C No:XXXX0001\nhas been debited GHS19.87\nDesc: SAMPLE SHOP\nDate: 2026-12-05 12:20\nBal: GHS 77.59"

    private fun inbox(vararg texts: Pair<String, String>) = texts.asSequence()

    private fun scan(vararg texts: Pair<String, String>) = FindAccounts.scan(inbox(*texts))

    @Test
    fun aWalletThatSendsMoneyTextsIsAutoRead() {
        val r = scan("SampleWallet" to walletSend, "SampleWallet" to walletIn, "SampleWallet" to walletSend, "SampleWallet" to advert)
        val f = r.found.single()
        assertEquals(Status.AUTO_READ, f.status)
        assertEquals(4, f.total)
        assertEquals(3, f.possible)
        assertTrue(f.isNew)
        assertTrue("an Auto-read sender starts ticked", f.ticked)
    }

    @Test
    fun aBuiltInSenderIsReady() {
        val f = scan(GCB_SENDER to gcbText).found.single()
        assertEquals(Status.READY, f.status)
        assertTrue(f.ticked)
    }

    @Test
    fun theRunningCountsEndOnWhatTheReportSays() {
        val heard = mutableListOf<FindAccounts.Counts>()
        val texts = inbox(
            "SampleWallet" to walletSend, "SampleWallet" to advert, "SampleWallet" to walletIn,
            GCB_SENDER to gcbText, "ShopNews" to advert, "+233200000000" to walletSend,
        )
        val r = FindAccounts.scan(texts) { heard += it }
        // The person's text is skipped unread, so it is not counted as checked either.
        assertEquals(FindAccounts.Counts(checked = 5, money = 3, accounts = 2), heard.last())
        assertEquals(r.found.size, heard.last().accounts)
        assertEquals(r.found.sumOf { it.possible }, heard.last().money)
        assertTrue("never goes down", heard.zipWithNext().all { (a, b) -> b.checked > a.checked && b.accounts >= a.accounts })
    }

    @Test
    fun tooFewMoneyTextsIsIdentify() {
        val f = scan("SampleBank" to bankDebit, "SampleBank" to bankDebit.replace("19.87", "42.93")).found.single()
        assertEquals(Status.IDENTIFY, f.status)
        assertFalse("an Identify sender starts unticked", f.ticked)
    }

    @Test
    fun aNameThatCouldBeAnyoneIsIdentify() {
        val f = scan("INFO" to walletSend, "INFO" to walletIn, "INFO" to walletSend).found.single()
        assertEquals(Status.IDENTIFY, f.status)
    }

    @Test
    fun aShortCodeIsIdentify() {
        val f = scan("4040" to walletSend, "4040" to walletIn, "4040" to walletSend).found.single()
        assertEquals(Status.IDENTIFY, f.status)
    }

    @Test
    fun moneyTextsDrownedInAdvertsIsIdentify() {
        val texts = List(3) { "SampleTel" to walletSend } + List(10) { "SampleTel" to advert }
        val f = FindAccounts.scan(texts.asSequence()).found.single()
        assertEquals(3, f.possible)
        assertEquals(Status.IDENTIFY, f.status)
    }

    @Test
    fun advertsAndCodesAloneAreNotOffered() {
        val r = scan("PromoTel" to advert, "PromoTel" to advert, "SampleAuth" to otp)
        assertTrue(r.found.isEmpty())
        assertEquals(2, r.skippedSenders)
    }

    @Test
    fun aPersonIsSkippedWithoutBeingRead() {
        val r = scan("+233200000001" to chat, "0200000001" to walletSend)
        assertTrue(r.found.isEmpty())
        assertEquals(2, r.skippedPeople)
    }

    @Test
    fun savingStoresNamesAndCountsAndHisChoices() {
        val r = scan(
            "SampleWallet" to walletSend, "SampleWallet" to walletIn, "SampleWallet" to walletSend,
            "SampleBank" to bankDebit,
        )
        val saved = FindAccounts.save(
            r, emptyMap(), now,
            ticks = mapOf("samplewallet" to false, "samplebank" to true),
            identified = mapOf("samplebank" to (FindAccounts.Kind.BANK to "My bank")),
        ).associateBy { it.key }
        assertFalse(saved.getValue("samplewallet").ticked)
        val bank = saved.getValue("samplebank")
        assertTrue(bank.ticked)
        assertEquals("BANK", bank.kind)
        assertEquals("My bank", bank.displayName)
        assertEquals(now, bank.firstSeenAt)
        // Sacred Rule 2: nothing of a text is kept — the stored row has no field that could hold one.
        assertEquals(
            setOf("key", "address", "status", "possible", "total", "ticked", "kind", "displayName", "firstSeenAt", "lastScanAt"),
            gh.mutalib.sika.data.SenderEntity::class.java.declaredFields.map { it.name }.filterNot { it.contains("$") }.toSet(),
        )
    }

    @Test
    fun aSecondScanAddsNoDuplicateAndSaysWhatIsNew() {
        val first = scan("SampleWallet" to walletSend, "SampleWallet" to walletIn, "SampleWallet" to walletSend)
        val stored = FindAccounts.save(first, emptyMap(), now, ticks = mapOf("samplewallet" to false))
            .associateBy { it.key }

        val second = FindAccounts.scan(
            inbox(
                // The same sender, with different capitals and one more money text…
                "SAMPLEWALLET" to walletSend, "SampleWallet" to walletIn, "SampleWallet" to walletSend,
                "SampleWallet" to walletIn,
                // …and a sender never seen before.
                "PayApp" to "You paid GHS 47.17 to SAMPLE FOODS via PayApp. Txn Ref: PA00001234.",
                "PayApp" to "You paid GHS 11.37 to SAMPLE MART via PayApp. Txn Ref: PA00001235.",
                "PayApp" to "You received GHS 28.53 from AMA SERWAA via PayApp. Txn Ref: PA00001236.",
            ),
            stored,
        )
        val wallet = second.found.single { it.key == "samplewallet" }
        assertFalse(wallet.isNew)
        assertEquals(1, wallet.newPossible)
        assertFalse("his earlier untick is kept", wallet.ticked)
        assertEquals(listOf("payapp"), second.newSenders.map { it.key })

        val resaved = FindAccounts.save(second, stored, now + 1)
        assertEquals(2, resaved.size)
        assertEquals(now, resaved.single { it.key == "samplewallet" }.firstSeenAt)
        assertNull(resaved.single { it.key == "payapp" }.kind)
    }
}
