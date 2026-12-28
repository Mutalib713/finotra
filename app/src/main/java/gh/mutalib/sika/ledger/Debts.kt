package gh.mutalib.sika.ledger

import gh.mutalib.sika.data.DebtEntity
import gh.mutalib.sika.data.DebtKind
import gh.mutalib.sika.data.NAME_LIMIT
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.parser.asCedis

/**
 * Who owes whom — the arithmetic (PLAN D1, 2026-12-15).
 *
 * Pure, like [summarise], [CashBook] and the goal arithmetic: every rule here is checked on the
 * JVM in `DebtsTest`.
 *
 * The model in one sentence: **every line is one thing that happened with one person, and what
 * they owe is worked out from their lines.** "Lent Ama GHS 40" and "Ama paid back GHS 20" are two
 * lines; Ama owes GHS 20. Two balances per person, never netted against each other:
 *  * **owed to him** = everything he lent them − everything they paid back;
 *  * **he owes** = everything he borrowed from them − everything he paid back.
 *
 * ⚠ **A repayment is matched to the PERSON, not to one loan.** If Kofi owes from two loans
 * (GHS 40 and GHS 50) and sends GHS 60, Kofi owes GHS 30 — Sika does not ask which loan the GHS 60
 * was for. Real repayments arrive like that: a 2021 Hacker News comment describes one transfer
 * "that was only partially for the $50 owed on groceries"
 * (https://news.ycombinator.com/item?id=25686766). A per-loan match would make him answer a
 * question the money never answered.
 *
 * ⚠ **Paying back more than is owed is refused**, never stored and never flipped into a debt the
 * other way. From a MoMo payment in, he marks only the part that is a repayment; the rest stays
 * money in. Neither balance can go below zero ([balanced]), and the database checks it again.
 */
object Debts {


    /** "  kofi   mensah " → "kofi mensah". Case is kept: it is his spelling. */
    fun cleanName(typed: String): String = typed.trim().replace(SPACES, " ").take(NAME_LIMIT)

    /** Two names are one person when they differ only in case and spacing — the payee rule. */
    fun key(name: String): String = payeeKey(name)

    /**
     * How [typed] should be stored and shown: the spelling already in the book for that person
     * (newest line first), so "ama" typed today joins "Ama" and reads as "Ama"; [typed], tidied,
     * for someone new.
     */
    fun spelling(typed: String, book: List<DebtEntity>): String =
        book.filter { key(it.person) == key(typed) }
            .maxWithOrNull(compareBy<DebtEntity> { it.occurredAt }.thenBy { it.id })
            ?.person ?: cleanName(typed)

    /** What [lines] (one person's) say they owe him: lent − paid back to him. */
    fun owedToMe(lines: List<DebtEntity>): Long =
        lines.filter { it.kind == DebtKind.LENT }.sumOf { it.amount } -
            lines.filter { it.kind == DebtKind.REPAID_TO_ME }.sumOf { it.amount }

    /** What [lines] (one person's) say he owes them: borrowed − paid back by him. */
    fun iOwe(lines: List<DebtEntity>): Long =
        lines.filter { it.kind == DebtKind.BORROWED }.sumOf { it.amount } -
            lines.filter { it.kind == DebtKind.REPAID_BY_ME }.sumOf { it.amount }

    /**
     * True when, by these lines, nobody has been paid back more than was lent or borrowed, in
     * either direction. The one rule every save, delete and restore must keep.
     */
    fun balanced(lines: List<DebtEntity>): Boolean =
        lines.groupBy { key(it.person) }.values.all { owedToMe(it) >= 0L && iOwe(it) >= 0L }

    /** Everyone in [lines], biggest open amount first, then anyone settled, newest first. */
    fun people(lines: List<DebtEntity>): List<Person> = lines
        .groupBy { key(it.person) }
        .map { (key, own) ->
            val newest = own.sortedWith(compareByDescending<DebtEntity> { it.occurredAt }.thenByDescending { it.id })
            Person(
                name = newest.first().person,
                key = key,
                owedToMe = owedToMe(own),
                iOwe = iOwe(own),
                lines = newest,
            )
        }
        .sortedWith(
            compareByDescending<Person> { it.owedToMe + it.iOwe > 0L }
                .thenByDescending { it.owedToMe + it.iOwe }
                .thenByDescending { it.lastAt },
        )

    /**
     * The part of one MoMo [row] that is lending, borrowing or paying back, from the [lines]
     * linked to it. What every total subtracts.
     *
     * ⚠ **Lines that do not fit the row are ignored, not trusted**, the rule [Split.byCategory]
     * keeps for items: a kind that goes the wrong way for the row (a "lent" on money that came
     * IN), an unreadable row, or lines adding up to more than the payment. The screens and the
     * database never store such a set, but a damaged backup could; counting it would push a
     * category below zero. Ignoring it counts the payment whole, as it was before it was marked.
     */
    fun partOf(row: TransactionEntity, lines: List<DebtEntity>): RowDebt {
        if (!row.parsedOk || lines.isEmpty()) return RowDebt.NONE
        val fitting = lines.filter { it.kind.momoDirection == row.direction && it.amount > 0L }
        if (fitting.isEmpty() || fitting.size != lines.size) return RowDebt.NONE
        if (fitting.sumOf { it.amount } > row.amount) return RowDebt.NONE
        fun sum(kind: DebtKind) = fitting.filter { it.kind == kind }.sumOf { it.amount }
        return RowDebt(
            lent = sum(DebtKind.LENT),
            repaidByMe = sum(DebtKind.REPAID_BY_ME),
            borrowed = sum(DebtKind.BORROWED),
            repaidToMe = sum(DebtKind.REPAID_TO_ME),
        )
    }

    /** One person and an amount, as a form holds them before Save. */
    data class Part(val person: String, val amount: Long?)

    /**
     * Why [parts] can't be saved on MoMo [row] as [kind]; null when they can. [others] is every
     * debt line NOT on this row; [split] is whether the row is split into items (PLAN S1).
     *
     * An empty [parts] means "this wasn't a loan after all" and clears the row's lines.
     *
     * ⚠ **A payment can be split into items OR carry a loan, not both** (chosen 2026-12-15 while
     * he was away). A shared bill needs no split: the payment's own category keeps his part, and
     * the friends' parts leave his spending. Mixing both would mean deciding which item the loan
     * came out of, a question with no answer on the receipt.
     */
    fun linkProblem(
        row: TransactionEntity,
        kind: DebtKind,
        parts: List<Part>,
        others: List<DebtEntity>,
        split: Boolean,
    ): String? {
        if (!row.parsedOk) return "This message couldn't be read, so it can't be marked"
        if (kind.momoDirection != row.direction) return "That doesn't fit money going this way"
        if (parts.isNotEmpty() && split) return "This payment is split into items. Remove the split first."
        if (parts.any { cleanName(it.person).isEmpty() }) return "Type who it was"
        if (parts.any { (it.amount ?: 0L) <= 0L }) {
            return if (parts.size == 1) "Type how much" else "Type an amount for each person"
        }
        parts.groupBy { key(it.person) }.values.firstOrNull { it.size > 1 }?.let {
            return "${cleanName(it.first().person)} is in the list twice"
        }
        val total = parts.sumOf { it.amount ?: 0L }
        if (total > row.amount) return "That comes to more than ${row.amount.asCedis()}"
        val drafted = parts.map { line(it.person, kind, it.amount ?: 0L, txId = row.txId) }
        return balanceProblem(others, drafted)
    }

    /**
     * Why typed line(s) [added] can't join [existing]; null when they can. The rules a MoMo link
     * keeps, minus the payment: a name, an amount, no repayment past what is owed.
     */
    fun typedProblem(person: String, amountTyped: String, kind: DebtKind, existing: List<DebtEntity>): String? {
        val amount = CashEntries.amountOf(amountTyped)
        return when {
            cleanName(person).isEmpty() -> "Type who it was"
            amountTyped.isBlank() -> "Type how much"
            amount == null -> "That isn't an amount Finotra can read"
            else -> balanceProblem(existing, listOf(line(person, kind, amount)))
        }
    }

    /**
     * Why removing [line] from [all] would break the books; null when it wouldn't. Deleting a
     * loan some of which was already paid back would leave a repayment of nothing.
     */
    fun deleteProblem(line: DebtEntity, all: List<DebtEntity>): String? {
        val after = all.filterNot { it.uid == line.uid }
        if (balanced(after)) return null
        return "Some of this was already paid back. Delete the paid-back amount first."
    }

    /**
     * The message for the first person [added] would leave paid back past what they owe, or
     * null. Worded for whoever the form is about, the way a person would say it.
     */
    private fun balanceProblem(before: List<DebtEntity>, added: List<DebtEntity>): String? {
        val after = before + added
        for (key in (added.map { key(it.person) }).distinct()) {
            val theirs = after.filter { key(it.person) == key }
            val earlier = before.filter { key(it.person) == key }
            val name = spelling(added.first { key(it.person) == key }.person, before)
            if (owedToMe(theirs) < 0L) {
                val open = owedToMe(earlier)
                return if (added.any { key(it.person) == key && it.kind == DebtKind.REPAID_TO_ME }) {
                    if (open <= 0L) "$name doesn't owe you anything" else "$name owes you only ${open.asCedis()}"
                } else {
                    "$name has paid back more than that. Change what they paid back first."
                }
            }
            if (iOwe(theirs) < 0L) {
                val open = iOwe(earlier)
                return if (added.any { key(it.person) == key && it.kind == DebtKind.REPAID_BY_ME }) {
                    if (open <= 0L) "You don't owe $name anything" else "You owe $name only ${open.asCedis()}"
                } else {
                    "You've paid $name back more than that. Change what you paid back first."
                }
            }
        }
        // Someone NOT in this form, whose lines on this payment were just taken away.
        if (!balanced(after)) return "Someone has paid back more than that. Change what they paid back first."
        return null
    }

    private fun line(person: String, kind: DebtKind, amount: Long, txId: String? = null) = DebtEntity(
        uid = "draft", person = cleanName(person), kind = kind, amount = amount,
        occurredAt = 0L, txId = txId, createdAt = 0L,
    )

    // ------------------------------------------------------------------ words

    /** What the form calls each kind, his side of it. */
    fun verb(kind: DebtKind): String = when (kind) {
        DebtKind.LENT -> "I lent"
        DebtKind.BORROWED -> "I borrowed"
        DebtKind.REPAID_TO_ME -> "They paid me back"
        DebtKind.REPAID_BY_ME -> "I paid back"
    }

    /** One line in a person's history: "You lent GHS 40.00". */
    fun lineText(line: DebtEntity): String = when (line.kind) {
        DebtKind.LENT -> "You lent ${line.amount.asCedis()}"
        DebtKind.BORROWED -> "You borrowed ${line.amount.asCedis()}"
        DebtKind.REPAID_TO_ME -> "Paid you back ${line.amount.asCedis()}"
        DebtKind.REPAID_BY_ME -> "You paid back ${line.amount.asCedis()}"
    }

    /**
     * What a MoMo row's list line says about its loan: "Lent to Ama + Kofi", "Ama paid you back".
     * Null with no lines.
     */
    fun rowText(lines: List<DebtEntity>): String? {
        if (lines.isEmpty()) return null
        val names = lines.map { cleanName(it.person) }.distinctBy { key(it) }
        val who = if (names.size <= 2) names.joinToString(" + ") else names.first() + " + ${names.size - 1} more"
        return when (lines.first().kind) {
            DebtKind.LENT -> "Lent to $who"
            DebtKind.BORROWED -> "Borrowed from $who"
            DebtKind.REPAID_TO_ME -> "$who paid you back"
            DebtKind.REPAID_BY_ME -> "Paid $who back"
        }
    }

    /** "KOFI  MENSAH" → "Kofi Mensah": how a MoMo name is offered as a person. */
    fun titleCase(name: String): String = cleanName(name).split(' ').joinToString(" ") { w ->
        w.lowercase().replaceFirstChar { it.uppercase() }
    }

    /**
     * Names to offer in a form: people already in the book first (the ones who fit [kind] — who
     * owe him, for "paid me back"), then the MoMo name the payment was with, if it isn't already
     * one of them. Each key once.
     */
    fun suggestions(people: List<Person>, kind: DebtKind?, counterparty: String?): List<String> {
        val fitting = when (kind) {
            DebtKind.REPAID_TO_ME -> people.filter { it.owedToMe > 0L }
            DebtKind.REPAID_BY_ME -> people.filter { it.iOwe > 0L }
            else -> people
        }
        val party = counterparty?.takeIf { it.isNotBlank() }?.let { titleCase(RowFacts.name(it)) }
        val matching = fitting.filter { party != null && key(it.name) == key(party) }
        return (matching.map { it.name } + fitting.map { it.name } + listOfNotNull(party))
            .distinctBy { key(it) }
    }

    /**
     * People to show for a search box: name contains the query, ignoring case. An empty query
     * shows everyone.
     */
    fun search(people: List<Person>, query: String): List<Person> {
        val q = query.trim()
        if (q.isEmpty()) return people
        return people.filter { it.name.contains(q, ignoreCase = true) || it.lines.any { l -> l.person.contains(q, ignoreCase = true) } }
    }

    private val SPACES = Regex("""\s+""")
}
