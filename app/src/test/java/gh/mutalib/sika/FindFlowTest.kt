package gh.mutalib.sika

import gh.mutalib.sika.accounts.FindAccounts
import gh.mutalib.sika.accounts.FindAccounts.Kind
import gh.mutalib.sika.accounts.FindAccounts.Status
import gh.mutalib.sika.accounts.FindFlow
import gh.mutalib.sika.accounts.FindFlow.Step
import gh.mutalib.sika.data.SenderEntity
import gh.mutalib.sika.ledger.AccountChoice
import gh.mutalib.sika.ledger.AccountGroup
import gh.mutalib.sika.ledger.AccountNames
import gh.mutalib.sika.ledger.Accounts
import gh.mutalib.sika.parser.GCB_SENDER
import gh.mutalib.sika.parser.Wallet
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** PLAN W2-7 — what the "Find my accounts" screens show and save. Made-up senders and texts. */
class FindFlowTest {

    private val now = 1_766_000_000_000L
    private val send = "You have sent GHS 23.47 to KOFI MENSAH. Fee: GHS 0.37. Your new balance is GHS 61.83. Trans ID: 4400000001."
    private val gcb = "Hi Kofi\nYour A/C No:XXXX0001\nhas been debited GHS19.87\nDesc: SAMPLE SHOP\nDate: 2026-12-05 12:20\nBal: GHS 77.59"
    private val advert = "Enjoy 50% extra when you buy a GHS 37 bundle! Dial *500# now. T&Cs apply."

    private val texts = List(4) { "PAYAPPGH" to send } + listOf("SAMPLEPAY" to send, GCB_SENDER to gcb) +
        List(3) { "SHOPNEWS" to advert }

    private fun scan(known: Map<String, SenderEntity> = emptyMap(), t: List<Pair<String, String>> = texts) =
        FindAccounts.scan(t.asSequence(), known)

    @After
    fun forgetNames() = AccountNames.set(emptyList(), emptyList())

    @Test
    fun aFirstScanShowsEverythingInThreeGroupsInOrder() {
        val r = scan()
        assertEquals(Step.RESULTS, FindFlow.afterScan(r))
        assertFalse(FindFlow.isRescan(r))
        assertEquals(listOf(Status.READY, Status.AUTO_READ, Status.IDENTIFY), FindFlow.groups(r).map { it.status })
        assertEquals(listOf("Ready", "Auto-read", "Identify"), FindFlow.groups(r).map { FindFlow.title(it.status) })
        assertEquals("each name is explained in its own words", 3, FindFlow.groups(r).map { FindFlow.note(it.status) }.toSet().size)
    }

    @Test
    fun aBuiltInSenderStartsTickedAndCanBeSwitchedOff() {
        val r = scan()
        val gcbRow = r.found.first { it.status == Status.READY }
        val off = mapOf(gcbRow.key to false)
        assertTrue(FindFlow.ticked(gcbRow, emptyMap()))
        assertFalse(FindFlow.ticked(gcbRow, off))
        assertFalse(FindAccounts.save(r, emptyMap(), now, off).first { it.key == gcbRow.key }.ticked)
    }

    @Test
    fun setupConnectsTheBuiltInOnesToo() {
        val r = scan()
        assertEquals(setOf("gcb bank", "payappgh"), FindFlow.chosen(r, emptyMap()).map { it.key }.toSet())
        assertEquals(listOf("payappgh"), FindFlow.chosen(r, mapOf("gcb bank" to false)).map { it.key })
    }

    @Test
    fun setupListsAccountsARestoredBackupAlreadyKnew() {
        val known = FindAccounts.save(scan(), emptyMap(), now).associateBy { it.key }
        val again = scan(known)
        assertEquals(emptyList<String>(), FindFlow.shown(again).map { it.key })
        assertEquals(3, FindFlow.shown(FindFlow.allNew(again)).size)
    }

    @Test
    fun aNameTypedOnARowIsStoredAndABlankOneIsNot() {
        val r = scan()
        val said = mapOf("samplepay" to FindFlow.Said(Kind.BANK, "Susu"))
        val names = mapOf("gcb bank" to " School fees ", "payappgh" to "  ", "samplepay" to "Family susu")
        val saved = FindAccounts.save(r, emptyMap(), now, identified = FindFlow.identified(said, names)).associateBy { it.key }
        assertEquals("School fees", saved.getValue("gcb bank").displayName)
        assertNull(saved.getValue("payappgh").displayName)
        assertEquals("the later name wins", "Family susu", saved.getValue("samplepay").displayName)
        assertEquals(Kind.BANK.name, saved.getValue("samplepay").kind)
        assertNull("naming it says nothing about what it is", saved.getValue("gcb bank").kind)
    }

    @Test
    fun aRowIsCalledByHisNameThenTheWalletsThenTheSenders() {
        val gcbRow = scan().found.first { it.status == Status.READY }
        val other = scan().found.first { it.key == "payappgh" }
        assertEquals("GCB Bank", FindFlow.name(gcbRow, typed = null, said = null))
        assertEquals("School fees", FindFlow.name(gcbRow, typed = "School fees", said = null))
        assertEquals("GCB Bank", FindFlow.name(gcbRow, typed = " ", said = null))
        assertEquals("PAYAPPGH", FindFlow.name(other, typed = null, said = null))
    }

    @Test
    fun aRenamedBuiltInAccountIsCalledThatEverywhere() {
        val mtn = AccountChoice.One(Wallet.MTN)
        assertEquals("MTN MoMo", Accounts.name(mtn))
        AccountNames.set(listOf(FindAccounts.builtIn(Wallet.MTN.sender!!).copy(displayName = "Main line")), emptyList())
        assertEquals("Main line", Accounts.name(mtn))
        assertEquals("GCB Bank", Accounts.name(AccountChoice.One(Wallet.GCB)))
    }

    @Test
    fun onlyTickedSendersThatAreNotBuiltInAreAdded() {
        val r = scan()
        assertEquals(listOf("payappgh"), FindFlow.toAdd(r, emptyMap()).map { it.key })
        assertEquals(emptyList<String>(), FindFlow.toAdd(r, mapOf("payappgh" to false)).map { it.key })
        assertEquals(setOf("payappgh", "samplepay"), FindFlow.toAdd(r, mapOf("samplepay" to true)).map { it.key }.toSet())
    }

    @Test
    fun aSecondScanShowsOnlyWhatIsNew() {
        val known = FindAccounts.save(scan(), emptyMap(), now).associateBy { it.key }
        assertEquals(Step.NOTHING_NEW, FindFlow.afterScan(scan(known)))

        val withNew = scan(known, texts + List(3) { "NEWWALLET" to send })
        assertEquals(Step.RESULTS, FindFlow.afterScan(withNew))
        assertEquals(listOf("newwallet"), FindFlow.shown(withNew).map { it.key })
        // And a sender he was not shown again is not "added" again.
        assertEquals(listOf("newwallet"), FindFlow.toAdd(withNew, emptyMap()).map { it.key })
    }

    @Test
    fun nothingMoneyLikeIsNothingFound() {
        val r = scan(t = List(3) { "SHOPNEWS" to advert })
        assertEquals(Step.NOTHING, FindFlow.afterScan(r))
        assertEquals("kept aside for adding by hand", listOf("shopnews"), r.others.map { it.key })
    }

    @Test
    fun identifyTakesAKindOrJustAName() {
        assertNull(FindFlow.said(null, "  "))
        assertEquals(FindFlow.Said(Kind.BANK, null), FindFlow.said(Kind.BANK, ""))
        assertEquals(FindFlow.Said(Kind.OTHER, "My Susu"), FindFlow.said(null, " My Susu "))
    }

    @Test
    fun theHandFormOffersEverySenderNotReadYet() {
        val offered = FindFlow.candidates(scan()).map { it.key }
        assertEquals(listOf("payappgh", "samplepay", "shopnews"), offered)
        // Once he reads PAYAPPGH, it is not offered again; the built-in ones never are.
        val known = FindAccounts.save(scan(), emptyMap(), now).associateBy { it.key }
        assertFalse("payappgh" in FindFlow.candidates(scan(known)).map { it.key })
    }

    @Test
    fun theHandFormSaysWhatIsMissing() {
        val sender = scan().found.first { it.key == "samplepay" }
        assertEquals("Pick what kind of account it is", FindFlow.manualProblem(null, "", "", null))
        assertEquals("Give it a name", FindFlow.manualProblem(Kind.BANK, " ", "", sender))
        assertEquals("Type 3 or 4 digits, or none", FindFlow.manualProblem(Kind.BANK, "Savings", "12", sender))
        assertEquals("Pick who sends its texts", FindFlow.manualProblem(Kind.BANK, "Savings", "", null))
        assertNull(FindFlow.manualProblem(Kind.BANK, "Savings", "1234", sender))
    }

    @Test
    fun addingByHandStoresOnlyThatSenderTicked() {
        val sender = scan().others.single()
        val row = FindAccounts.saveByHand(sender, Kind.BANK, FindFlow.manualName("Savings", "1234"), null, now)
        assertTrue(row.ticked)
        assertEquals("Savings ending 1234", row.displayName)
        assertEquals("BANK", row.kind)
        assertEquals("shopnews", row.key)
    }

    @Test
    fun countsReadAsPlainWords() {
        fun f(possible: Int, total: Int) = scan().found.first().copy(possible = possible, total = total)
        assertEquals("12 of 40 texts look like money", FindFlow.counts(f(12, 40)))
        assertEquals("1 of 9 texts looks like money", FindFlow.counts(f(1, 9)))
        assertEquals("4 texts, all look like money", FindFlow.counts(f(4, 4)))
        assertEquals("1 text, looks like money", FindFlow.counts(f(1, 1)))
        assertEquals("3 texts, none look like money", FindFlow.counts(f(0, 3)))
    }

    // ---- his names, everywhere an account is named ---------------------------------------------

    private fun sender(name: String?, kind: Kind?) =
        SenderEntity("payappgh", "PAYAPPGH", "AUTO_READ", 4, 4, true, kind?.name, name, now, now)

    @Test
    fun aSenderHeNamedIsCalledThatAndListedWhereHeSaid() {
        val plain = AccountChoice.One(Wallet.OTHER, null, "PAYAPPGH")
        assertEquals("PAYAPPGH", Accounts.name(plain))
        assertEquals(AccountGroup.OTHER, Accounts.group(plain))

        AccountNames.set(listOf(sender("Pay App", Kind.MOBILE_MONEY)), emptyList())
        assertEquals("Pay App", Accounts.name(plain))
        assertEquals(AccountGroup.MOBILE_MONEY, Accounts.group(plain))
        AccountNames.set(listOf(sender("Pay App", Kind.PAYMENT_APP)), emptyList())
        assertEquals(AccountGroup.PAYMENT_APPS, Accounts.group(plain))
        // Another sender is not touched.
        assertEquals("SAMPLEPAY", Accounts.name(AccountChoice.One(Wallet.OTHER, null, "SAMPLEPAY")))
    }

    @Test
    fun typedDigitsAreDroppedWhenTheTextsPrintTheAccount() {
        AccountNames.set(listOf(sender("Savings ending 1234", Kind.BANK)), emptyList())
        assertEquals("Savings ending 1234", Accounts.label(AccountChoice.One(Wallet.OTHER, null, "PAYAPPGH")))
        assertEquals("Savings ending 1234", Accounts.label(AccountChoice.One(Wallet.OTHER, "XXXX1234", "PAYAPPGH")))
    }
}
