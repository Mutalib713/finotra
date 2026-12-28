package gh.mutalib.sika

import gh.mutalib.sika.parser.AutoReader
import gh.mutalib.sika.parser.Correction
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.TemplateLearner
import gh.mutalib.sika.parser.TemplateSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PLAN W2-8 — "Fix this reading": one corrected text becomes the sender's wording.
 * Made-up wordings, placeholder values only.
 */
class TemplateLearnerTest {

    private fun learn(body: String, c: Correction): TemplateSpec {
        val l = TemplateLearner.learn(body, c)
        assertTrue("expected a rule, got $l", l is TemplateLearner.Learned.Ok)
        return (l as TemplateLearner.Learned.Ok).spec
    }

    private val bankFirst = "Your A/C No:XXXX1234 has been debited GHS 19.87\nDesc: SMS ALERT\nDate: 2026-12-05 09:10\nBal: GHS 77.59"
    private val bankNext = "Your A/C No:XXXX1234 has been debited GHS 1,437.63\nDesc: POS SAMPLE MART\nDate: 2026-12-06 14:02\nBal: GHS 30.85"

    @Test
    fun aLearnedWordingReadsTheNextTextInTheSameWording() {
        val spec = learn(bankFirst, Correction(1987L, Direction.OUT, 7759L, counterparty = "SMS ALERT"))
        val r = TemplateLearner.read(spec, bankNext)
        assertNotNull(r)
        assertEquals(143763L, r!!.amount)
        assertEquals(Direction.OUT, r.direction)
        assertEquals(3085L, r.balanceAfter)
        assertEquals("POS SAMPLE MART", r.counterparty)
        assertEquals("XXXX1234", r.account)
    }

    @Test
    fun anotherWordingIsNotRead() {
        val spec = learn(bankFirst, Correction(1987L, Direction.OUT, 7759L, counterparty = "SMS ALERT"))
        assertNull(TemplateLearner.read(spec, "Your A/C No:XXXX1234 has been credited GHS 42.93\nDesc: SALARY\nBal: GHS 120.80"))
        assertNull(TemplateLearner.read(spec, "You paid GHS 47.17 to SAMPLE FOODS via PayApp. Txn Ref: PA00001234."))
    }

    @Test
    fun itLearnsANumberTheReaderCouldNotLabel() {
        // The automatic reader cannot tell "Avail 77.59" is a balance: no currency, no label it knows.
        val first = "GHS 19.87 withdrawn by CARD at SAMPLE MART. Avail 77.59"
        val auto = (AutoReader.reading(first) as AutoReader.Outcome.Read).reading
        assertNull(auto.balanceAfter)

        val spec = learn(first, Correction(1987L, Direction.OUT, 7759L, counterparty = "SAMPLE MART"))
        val r = TemplateLearner.read(spec, "GHS 42.93 withdrawn by CARD at POS SAMPLE FOODS. Avail 34.66")!!
        assertEquals(4293L, r.amount)
        assertEquals(3466L, r.balanceAfter)
        assertEquals("POS SAMPLE FOODS", r.counterparty)
    }

    @Test
    fun hisDirectionIsKeptEvenWhereTheWordsSayOtherwise() {
        // A sender that writes "debit" on money coming back: he says it is money IN.
        val first = "SampleWallet: debit GHS 23.47 REFUND SAMPLE SHOP. Bal GHS 61.83"
        val spec = learn(first, Correction(2347L, Direction.IN, 6183L, counterparty = "SAMPLE SHOP"))
        val r = TemplateLearner.read(spec, "SampleWallet: debit GHS 11.37 REFUND SAMPLE FOODS. Bal GHS 73.20")!!
        assertEquals(Direction.IN, r.direction)
        assertEquals(1137L, r.amount)
    }

    @Test
    fun aNameNotWrittenInTheTextIsKeptAsAFixedName() {
        val first = "GHS 19.87 SMS ALERT CHARGES. Bal: GHS 88.23"
        val spec = learn(first, Correction(1987L, Direction.OUT, 8823L, counterparty = "Bank SMS charge"))
        assertEquals("Bank SMS charge", spec.fixedWho)
        val r = TemplateLearner.read(spec, "GHS 19.87 SMS ALERT CHARGES. Bal: GHS 68.36")!!
        assertEquals("Bank SMS charge", r.counterparty)
        assertEquals(6836L, r.balanceAfter)
    }

    @Test
    fun aFeeIsLearnedAsItsOwnSlot() {
        val first = "Sent GHS 23.47 to KOFI MENSAH. Fee GHS 0.37. Bal GHS 61.83. ID: 4400000001"
        val spec = learn(first, Correction(2347L, Direction.OUT, 6183L, fee = 37L, counterparty = "KOFI MENSAH"))
        val r = TemplateLearner.read(spec, "Sent GHS 56.71 to AMA SERWAA. Fee GHS 0.61. Bal GHS 4.51. ID: 4400000002")!!
        assertEquals(5671L, r.amount)
        assertEquals(61L, r.fee)
        assertEquals(451L, r.balanceAfter)
        assertEquals("AMA SERWAA", r.counterparty)
        assertEquals("4400000002", r.id)
    }

    @Test
    fun anAmountNotInTheTextIsRefused() {
        val l = TemplateLearner.learn(bankFirst, Correction(2853L, Direction.OUT, 7759L))
        assertTrue(l is TemplateLearner.Learned.Refused)
    }

    @Test
    fun aBalanceNotInTheTextIsRefused() {
        val l = TemplateLearner.learn(bankFirst, Correction(1987L, Direction.OUT, 2853L))
        assertTrue(l is TemplateLearner.Learned.Refused)
    }
}
