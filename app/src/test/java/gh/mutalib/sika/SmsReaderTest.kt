package gh.mutalib.sika

import gh.mutalib.sika.data.TemplateEntity
import gh.mutalib.sika.parser.Correction
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.GCB_SENDER
import gh.mutalib.sika.parser.ParseResult
import gh.mutalib.sika.parser.Shape
import gh.mutalib.sika.parser.TemplateLearner
import gh.mutalib.sika.sms.ReadGate
import gh.mutalib.sika.sms.SmsReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PLAN W2-8 — which reader reads a text: hand-written readers, then learned wordings, then the
 * automatic reader; and Sacred Rule 2 before all of them. Placeholder values only.
 */
class SmsReaderTest {

    private val at = 1_766_000_000_000L
    private val bank = "Your A/C No:XXXX1234 has been debited GHS 19.87\nDesc: SMS ALERT\nDate: 2026-12-05 09:10\nBal: GHS 77.59"

    private fun template(sender: String, body: String, c: Correction, enabled: Boolean = true): TemplateEntity {
        val spec = (TemplateLearner.learn(body, c) as TemplateLearner.Learned.Ok).spec
        return TemplateEntity(
            uid = "u-$sender", senderKey = SmsReader.senderKey(sender), pattern = spec.pattern, direction = spec.direction,
            fixedWho = spec.fixedWho, fixedFee = spec.fixedFee, fixedTax = spec.fixedTax, enabled = enabled, createdAt = 1L,
        )
    }

    @Test
    fun anUntickedSenderIsNeverRead() {
        val r = SmsReader.read(bank, "SampleBank", at, ReadGate.BUILT_IN_ONLY)
        assertTrue("$r", r is ParseResult.NotATransaction)
    }

    @Test
    fun aTickedSenderIsReadAutomatically() {
        val r = SmsReader.read(bank, "SampleBank", at, ReadGate(ticked = listOf("SampleBank")))
        assertEquals(Shape.AUTO_READ, (r as ParseResult.Parsed).transaction.shape)
    }

    @Test
    fun aLearnedWordingBeatsTheAutomaticReader() {
        // He says these alerts are money IN (a made-up sender that writes "debited" on refunds).
        val t = template("SampleBank", bank, Correction(1987L, Direction.IN, 7759L, counterparty = "SMS ALERT"))
        val r = SmsReader.read(bank, "samplebank ", at, ReadGate(listOf("SampleBank"), listOf(t)))
        val tx = (r as ParseResult.Parsed).transaction
        assertEquals(Shape.AUTO_TEMPLATE, tx.shape)
        assertEquals(Direction.IN, tx.direction)
        // The same key as the automatic reader would give: re-reading never makes a second row.
        val auto = (SmsReader.read(bank, "SampleBank", at, ReadGate(listOf("SampleBank"))) as ParseResult.Parsed).transaction
        assertEquals(auto.txId, tx.txId)
    }

    @Test
    fun aSwitchedOffWordingIsNotUsed() {
        val t = template("SampleBank", bank, Correction(1987L, Direction.IN, 7759L), enabled = false)
        val r = SmsReader.read(bank, "SampleBank", at, ReadGate(listOf("SampleBank"), listOf(t)))
        assertEquals(Shape.AUTO_READ, (r as ParseResult.Parsed).transaction.shape)
    }

    @Test
    fun aWordingNeverAppliesToAnotherSender() {
        val t = template("SampleBank", bank, Correction(1987L, Direction.IN, 7759L))
        val r = SmsReader.read(bank, "OtherBank", at, ReadGate(listOf("SampleBank", "OtherBank"), listOf(t)))
        assertEquals(Shape.AUTO_READ, (r as ParseResult.Parsed).transaction.shape)
    }

    @Test
    fun aHandWrittenReaderAlwaysWins() {
        val gcb = "Hi Kofi\nYour A/C No:XXXX0001\nhas been debited GHS19.87\nDesc: SAMPLE SHOP\nDate: 2026-12-05 12:20\nBal: GHS 77.59"
        // Even a wording stored against GCB's own sender is ignored.
        val t = template(GCB_SENDER, gcb, Correction(1987L, Direction.IN, 7759L))
        val r = SmsReader.read(gcb, GCB_SENDER, at, ReadGate(templates = listOf(t)))
        val tx = (r as ParseResult.Parsed).transaction
        assertEquals(Shape.GCB_DEBITED, tx.shape)
        assertEquals(Direction.OUT, tx.direction)
    }

    @Test
    fun aBuiltInSenderHeSwitchedOffIsNotRead() {
        val gate = ReadGate(ticked = listOf("SampleBank"), off = listOf(GCB_SENDER))
        assertTrue(ReadGate().approves(GCB_SENDER))
        assertFalse(gate.approves(GCB_SENDER))
        assertFalse("however it is spelled", gate.approves(" gcb bank "))
        assertTrue("the others are untouched", gate.approves("MobileMoney"))
        assertTrue(gate.approves("SampleBank"))
        assertTrue(SmsReader.read("anything", GCB_SENDER, at, gate) is ParseResult.NotATransaction)
    }
}
