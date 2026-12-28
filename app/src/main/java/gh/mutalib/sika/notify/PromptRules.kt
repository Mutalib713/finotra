package gh.mutalib.sika.notify

import gh.mutalib.sika.data.LabelSource
import gh.mutalib.sika.ledger.RowFacts
import gh.mutalib.sika.parser.Shape
import gh.mutalib.sika.parser.asCedis

/** What the "What was it for?" question says and offers. Plain rules with no Android in them, so tests can hold them still. */
internal object PromptRules {

    /**
     * Whether this row's confirm step should offer **Always** instead of the text box.
     *
     * ⚠ **False for a cash-out, and that is the whole reason this is a function.** A rule
     * is keyed on the counterparty; a cash-out's counterparty is the agent who handed over
     * the notes, and the same agent funds a taxi one day and lunch the next. Offering
     * *Always* there would let one tap mislabel every future cash-out from that agent —
     * silently, and while looking like the app had learned something useful.
     *
     * False with no counterparty too: there would be nothing to key the rule on, and a rule
     * stored under the empty string would claim every unparsed row in the review queue.
     *
     * Internal so a test can hold both exclusions still. They are one line of code and the
     * kind that gets "simplified" by someone who has not read the paragraph above.
     */
    internal fun offersAlways(shape: Shape, counterparty: String): Boolean =
        !shape.isCashOut && !shape.isCashIn && counterparty.isNotBlank()

    /** More than this many transactions with one name, and the sheet's "Always" box starts ticked. */
    const val AUTO_TICK_AFTER = 5

    /**
     * Whether the sheet's "Always label … this way" box starts ticked.
     *
     * ⚠ **Mutalib, 2026-12-07: "when its more than 5 transactions to that same account then its
     * automatically ticked".** Earlier the same day he had it start unticked everywhere, because a
     * box ticked by default taught rules he never chose. Past five transactions with one name the
     * pattern is real, so the box starts ticked there and only there. It is still only a starting
     * position: he can untick it, and nothing is written until Save.
     *
     * [timesWithThisName] counts every readable transaction going the same way with this name,
     * the one being labelled included, so the 6th payment to someone is the first one ticked.
     */
    internal fun alwaysStartsTicked(shape: Shape, counterparty: String, timesWithThisName: Int): Boolean =
        offersAlways(shape, counterparty) && timesWithThisName > AUTO_TICK_AFTER

    /**
     * Whether a ticked "Always" box would teach Sika anything new, and so is worth lighting Save.
     *
     * ⚠ **Found on his Pixel, 2026-12-07.** Once the box started ticked past five payments, Save
     * was lit the moment the sheet opened on a name with 13 payments, all filed under Food by a
     * rule, although nothing had been changed. Pressing it would only have
     * written the same rule again. So the tick is news unless this row's label was put there by
     * a rule that already says exactly what is picked.
     */
    internal fun tickTeachesSomething(rowLabel: String?, rowSource: LabelSource, picked: String?): Boolean =
        picked != null && !(rowSource == LabelSource.AUTO_RULE && rowLabel == picked)

    /**
     * The line at the top of the notification: how much, and where it went.
     *
     * ⚠ **A cash-out gets different words, and that is not decoration.** Every other shape
     * names a recipient worth reading — *GHS 12.00 to MELCOM* tells you something. A
     * cash-out's counterparty is the agent who handed over the notes, which tells you nothing
     * about the spending and would read as though the agent were the shop. So the cash-out
     * says what happened and leaves the agent to [subText].
     *
     * `asCedis()` already writes the "GHS " prefix — do not add a second one.
     *
     * Internal rather than private so a unit test can hold the wording still. The strings are
     * the whole feature here: this notification is the only thing many rows will ever be
     * judged from.
     */
    internal fun headline(amount: Long, shape: Shape, counterparty: String): String = when {
        shape.isCashOut -> "${amount.asCedis()} cashed out"
        counterparty.isNotBlank() -> "${amount.asCedis()} to ${RowFacts.name(counterparty)}"
        // No recipient in the message at all. Rare, but "GHS 5.00 to " would look broken.
        else -> "${amount.asCedis()} spent"
    }

    /**
     * The small grey line: what kind of transaction this was, in ordinary words.
     *
     * It exists so the question is answerable without opening anything. "GHS 5.00 to MTN"
     * could be airtime, a bundle or a bill; "Airtime or bundle" underneath settles it.
     */
    internal fun subText(shape: Shape, counterparty: String): String = when (shape) {
        // The agent, which the headline deliberately left out. Named here because "who you
        // took it from" is still the one clue to which cash-out this was.
        Shape.CASH_OUT -> RowFacts.name(counterparty).ifEmpty { "Cash taken out" }
        Shape.BILL_AIRTIME -> "Airtime or bundle"
        Shape.MERCHANT_PAY -> "Paid at a till"
        Shape.TRANSFER -> "Transfer"
        // PAYMENT_MADE and PAYMENT_FOR are the same act with two MTN wordings, and the
        // difference between them is not something worth putting in front of anyone.
        else -> "Payment"
    }
}
