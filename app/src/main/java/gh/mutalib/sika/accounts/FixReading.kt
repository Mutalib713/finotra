package gh.mutalib.sika.accounts

import gh.mutalib.sika.data.TemplateEntity
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.CashEntries
import gh.mutalib.sika.parser.Correction
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.parser.TemplateLearner
import gh.mutalib.sika.parser.asPlainCedis

/**
 * The boxes on "Fix this reading", as he has typed them (PLAN W2-8). Pure, so what a box means is
 * tested without a phone: an empty fee is no fee, an empty balance is "the text has none", and
 * anything that isn't an amount is refused in words rather than read as zero.
 */
data class FixForm(
    val direction: Direction,
    val amount: String,
    val fee: String,
    val balance: String,
    val who: String,
) {
    /** Why it can't be checked yet, or null. */
    fun problem(): String? = when {
        CashEntries.amountOf(amount) == null -> "Type the amount"
        fee.isNotBlank() && CashEntries.countOf(fee) == null -> "That fee isn't an amount"
        balance.isNotBlank() && signed(balance) == null -> "That balance isn't an amount"
        else -> null
    }

    /**
     * What the learner is told. The tax and the reference are not on the screen, so they stay as
     * Sika read them.
     */
    fun correction(row: TransactionEntity): Correction? {
        if (problem() != null) return null
        return Correction(
            amount = CashEntries.amountOf(amount) ?: return null,
            direction = direction,
            balanceAfter = if (balance.isBlank()) null else signed(balance),
            fee = if (fee.isBlank()) 0L else CashEntries.countOf(fee) ?: return null,
            tax = row.tax,
            counterparty = who.trim().takeIf { it.isNotEmpty() },
            reference = row.reference,
        )
    }

    /** He agrees with every figure Sika read. */
    fun unchanged(row: TransactionEntity): Boolean {
        val c = correction(row) ?: return false
        return c.amount == row.amount && c.direction == row.direction && c.balanceAfter == row.balanceAfter &&
            c.fee == row.fee && c.counterparty.orEmpty() == row.counterparty.trim()
    }

    companion object {
        fun of(row: TransactionEntity) = FixForm(
            direction = row.direction,
            amount = row.amount.asPlainCedis(),
            fee = if (row.fee == 0L) "" else row.fee.asPlainCedis(),
            balance = row.balanceAfter?.asPlainCedis().orEmpty(),
            who = row.counterparty.trim(),
        )

        /**
         * A balance may be below zero: some bank texts print an overdraft as "-95.27". Unlike an
         * amount he types it may also run past 999,999 cedis, so the limit on those is not used.
         */
        private fun signed(typed: String): Long? {
            val t = typed.trim()
            val v = CashEntries.figureOf(t.removePrefix("-")) ?: return null
            return if (t.startsWith("-")) -v else v
        }
    }
}

/** What Settings shows about each wording he taught Sika (PLAN W2-8). Pure. */
object ReadingRules {

    data class Line(
        val rule: TemplateEntity,
        /** The sender, by his name for it or its own. */
        val sender: String,
        /** The learned sentence with its slots in words. */
        val wording: String,
        /** Stored texts this rule reads now. Zero when it is off. */
        val texts: Int,
    )

    /**
     * How many of a sender's stored texts each rule reads. ⚠ The newest rule that fits a text
     * reads it, exactly as [gh.mutalib.sika.sms.SmsReader] picks, so two rules over one wording
     * never both claim the same text.
     */
    fun counts(rules: List<TemplateEntity>, rows: List<TransactionEntity>): Map<Long, Int> {
        val out = mutableMapOf<Long, Int>()
        val bySender = rows.groupBy { FindAccounts.keyOf(it.sender.orEmpty()) }
        rules.filter { it.enabled }.groupBy { it.senderKey }.forEach { (key, mine) ->
            val newest = mine.sortedByDescending { it.createdAt }
            bySender[key].orEmpty().forEach { row ->
                newest.firstOrNull { TemplateLearner.read(it.spec(), row.rawBody) != null }
                    ?.let { out[it.id] = (out[it.id] ?: 0) + 1 }
            }
        }
        return out
    }

    /** `⟦amount⟧` → "[amount]". What the rule looks for, in words he can compare with a text. */
    fun wording(pattern: String): String = pattern
        .replace(TemplateLearner.AMOUNT, "[amount]")
        .replace(TemplateLearner.BALANCE, "[balance]")
        .replace(TemplateLearner.FEE, "[fee]")
        .replace(TemplateLearner.TAX, "[tax]")
        .replace(TemplateLearner.WHO, "[name]")
        .replace(TemplateLearner.REF, "[reference]")
        .replace(TemplateLearner.MONEY, "[other amount]")
        .replace(TemplateLearner.DIGITS, "[number]")
        .replace(Regex("""\s+"""), " ")
        .trim()
}
