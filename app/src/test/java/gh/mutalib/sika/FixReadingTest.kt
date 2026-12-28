package gh.mutalib.sika

import gh.mutalib.sika.accounts.Corrections
import gh.mutalib.sika.accounts.FixForm
import gh.mutalib.sika.accounts.ReadingRules
import gh.mutalib.sika.data.ReadCheck
import gh.mutalib.sika.data.TemplateEntity
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.RowFacts
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.Shape
import gh.mutalib.sika.parser.TemplateLearner
import gh.mutalib.sika.parser.TemplateSpec
import gh.mutalib.sika.parser.Wallet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** PLAN W2-8 — the "Fix this reading" form, its check, and the rules list. Placeholder values. */
class FixReadingTest {

    private fun body(amount: String, who: String, bal: String) = "PayApp: GHS $amount moved, $who. Left GHS $bal"

    private fun row(
        id: Long, amount: Long, who: String, bal: Long, text: String,
        dir: Direction = Direction.OUT, ok: Boolean = true, shape: Shape = Shape.AUTO_READ, balance: Long? = bal,
    ) = TransactionEntity(
        id = id, txId = "OTHER:PAYAPPGH:$id", occurredAt = 1_766_000_000_000L + id * 60_000, direction = dir,
        shape = shape, amount = amount, fee = 0, tax = null, counterparty = who, reference = null,
        balanceAfter = balance, rawBody = text, wallet = Wallet.OTHER, sender = "PAYAPPGH", parsedOk = ok,
        readCheck = ReadCheck.GUESSED,
    )

    private val one = row(1, 1987, "SAMPLE SHOP", 7759, body("19.87", "SAMPLE SHOP", "77.59"))
    private val two = row(2, 4293, "SAMPLE FOODS", 3466, body("42.93", "SAMPLE FOODS", "34.66"))
    private val queued = row(3, 0, "", 0, body("11.37", "SAMPLE MART", "23.29"), ok = false, balance = null)
    private val other = row(4, 500, "X", 1, "PayApp notice: monthly charge GHS 5.17 taken.")
    private val rows = listOf(one, two, queued, other)

    private fun learn(form: FixForm, from: TransactionEntity = one): TemplateSpec {
        val l = TemplateLearner.learn(from.rawBody, form.correction(from)!!)
        assertTrue("expected a rule, got $l", l is TemplateLearner.Learned.Ok)
        return (l as TemplateLearner.Learned.Ok).spec
    }

    @Test
    fun theFormOpensOnWhatSikaRead() {
        val f = FixForm.of(one)
        assertEquals("19.87", f.amount)
        assertEquals("", f.fee)
        assertEquals("77.59", f.balance)
        assertTrue(f.unchanged(one))
        assertFalse(f.copy(direction = Direction.IN).unchanged(one))
    }

    @Test
    fun boxesAreRefusedInWordsNeverReadAsZero() {
        val f = FixForm.of(one)
        assertEquals("Type the amount", f.copy(amount = "").problem())
        assertEquals("Type the amount", f.copy(amount = "0.00").problem())
        assertEquals("That fee isn't an amount", f.copy(fee = "1.2.3").problem())
        assertEquals("That balance isn't an amount", f.copy(balance = "-").problem())
        assertNull(f.copy(amount = "").correction(one))
    }

    @Test
    fun anEmptyBalanceMeansTheTextHasNoneAndAMinusIsKept() {
        val f = FixForm.of(one)
        assertNull(f.copy(balance = "").correction(one)!!.balanceAfter)
        val overdrawn = one.copy(balanceAfter = -9527)
        assertEquals("-95.27", FixForm.of(overdrawn).balance)
        assertEquals(-9527L, FixForm.of(overdrawn).correction(overdrawn)!!.balanceAfter)
        assertEquals(0L, f.copy(fee = "0").correction(one)!!.fee)
    }

    @Test
    fun theExamplesAreTheRowsThatWouldChangeNewestFirst() {
        val spec = learn(FixForm.of(one).copy(direction = Direction.IN))
        val p = Corrections.preview(spec, rows)
        assertEquals(Corrections.Preview(reads = 3, changes = 3, newlyRead = 1, outOf = 4), p)
        val e = Corrections.examples(spec, rows)
        assertEquals(p.changes, e.size)
        assertEquals(listOf(3L, 2L, 1L), e.map { it.rowId })
        assertNull("a queued text had no reading before", e[0].before)
        assertEquals(Direction.OUT, e[1].before!!.direction)
        assertEquals(Direction.IN, e[1].after.direction)
        assertEquals(1, Corrections.examples(spec, rows, limit = 1).size)
    }

    @Test
    fun agreeingWithAReadingChangesNoRow() {
        val spec = learn(FixForm.of(one))
        assertEquals(0, Corrections.preview(spec, listOf(one, two)).changes)
        assertEquals(emptyList<Corrections.Example>(), Corrections.examples(spec, listOf(one, two)))
    }

    private fun rule(id: Long, spec: TemplateSpec, at: Long, on: Boolean = true, sender: String = "payappgh") =
        TemplateEntity(id, "uid$id", sender, spec.pattern, spec.direction, spec.fixedWho, spec.fixedFee, spec.fixedTax, on, at)

    @Test
    fun theNewestRuleClaimsATextAndAnOffRuleClaimsNone() {
        val spec = learn(FixForm.of(one))
        assertEquals(mapOf(2L to 3), ReadingRules.counts(listOf(rule(1, spec, 10), rule(2, spec, 20)), rows))
        assertEquals(mapOf(1L to 3), ReadingRules.counts(listOf(rule(1, spec, 10), rule(2, spec, 20, on = false)), rows))
        assertEquals("another sender's rule", emptyMap<Long, Int>(), ReadingRules.counts(listOf(rule(1, spec, 10, sender = "samplepay")), rows))
    }

    @Test
    fun aWordingIsShownWithItsSlotsInWords() {
        assertEquals("PayApp: [amount] moved, [name]. Left [balance]", ReadingRules.wording(learn(FixForm.of(one)).pattern))
        assertFalse(ReadingRules.wording("⟦#⟧ ⟦money⟧ ⟦ref⟧ ⟦tax⟧ ⟦fee⟧").contains('⟦'))
    }

    @Test
    fun aRowReadByHisRuleIsNotCalledAGuessButStaysFlagged() {
        val taught = one.copy(shape = Shape.AUTO_TEMPLATE)
        assertEquals("Guessed — not checked", RowFacts.flag(one))
        assertEquals("Your rule — not checked", RowFacts.flag(taught))
        assertEquals("Read with your rule, but no balance has checked it", RowFacts.checked(taught))
        assertNull(RowFacts.flag(taught.copy(readCheck = ReadCheck.AMOUNT_AND_DIRECTION)))
    }
}
