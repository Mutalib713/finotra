/*
 * The sheets that slide up over any screen: which one is open, and what it is open on.
 *
 * A sheet whose row is gone (just deleted) closes rather than showing a ghost, which is why each one
 * looks its row up again every time.
 */
package gh.mutalib.sika.ui.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import gh.mutalib.sika.data.CategoryEntity
import gh.mutalib.sika.data.DemoMode
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.Debts
import gh.mutalib.sika.ledger.SenderAccounts
import gh.mutalib.sika.ledger.Split
import gh.mutalib.sika.notify.CategoryPrompt
import gh.mutalib.sika.notify.GapAlert
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.ui.SikaSheet
import gh.mutalib.sika.ui.accounts.AccountSheet
import gh.mutalib.sika.ui.accounts.ChosenAccount
import gh.mutalib.sika.ui.accounts.NameAccountsSheet
import gh.mutalib.sika.ui.cash.CashEntrySheet
import gh.mutalib.sika.ui.debts.DebtLinkSheet
import gh.mutalib.sika.ui.debts.DebtSheet
import gh.mutalib.sika.ui.goals.GoalMoveSheet
import gh.mutalib.sika.ui.goals.GoalSheet
import gh.mutalib.sika.ui.home.TransactionSheet
import gh.mutalib.sika.ui.settings.ImportReportDialog

@Composable
internal fun Sheets(nav: Nav, models: Models, shown: Shown) {
    if (nav.switcherOpen) Switcher(nav, shown)
    models.settings.importReport.now()?.let { ImportReportDialog(it, onDismiss = models.settings::clearImportReport) }
    Cash(nav, models, shown)
    Goal(nav, models, shown)
    GoalMove(nav, models, shown)
    if (nav.debtSheet) Debt(nav, models, shown)
    shown.payment(nav.debtLink)?.let { DebtLink(it, nav, models, shown) }
    shown.payment(nav.payment)?.let { Payment(it, nav, models, shown) }
    shown.senders.firstOrNull { it.chain == nav.naming && it.several }?.let { NameAccounts(it, nav, models) }
}

/** PLAN A2-4: the names of a sender's accounts, or "It's one account". */
@Composable
private fun NameAccounts(of: SenderAccounts, nav: Nav, models: Models) {
    val close = { nav.naming = null }
    SikaSheet(close) {
        NameAccountsSheet(
            of,
            onSave = { models.lines.name(of.chain, it); close() },
            onOne = { models.lines.join(of.chain); close() },
        )
    }
}

/** Mutalib's pick (A): it slides up from the tapped heading. Home, Activity and Report all follow. */
@Composable
private fun Switcher(nav: Nav, shown: Shown) {
    val context = LocalContext.current
    val close = { nav.switcherOpen = false }
    SikaSheet(close) {
        AccountSheet(
            cards = shown.home.cards,
            chosen = shown.home.choice,
            senders = shown.senders,
            onPick = {
                ChosenAccount.choose(context, it)
                close()
            },
            onDiscover = {
                close()
                nav.finding = true
            },
        )
    }
}

@Composable
private fun Cash(nav: Nav, models: Models, shown: Shown) {
    val entry = nav.cashEntry?.let { id -> shown.cash.entries.firstOrNull { it.id == id } }
    if (entry == null && nav.cashNewOut == null) return
    SikaSheet(nav::closeCashSheet) {
        CashEntrySheet(
            entry = entry,
            startOut = nav.cashNewOut ?: true,
            spendCategories = shown.categories,
            moneyInCategories = shown.moneyInCategories,
            labelMoneyIn = shown.labelMoneyIn,
            onSave = { at, direction, amount, label, note ->
                models.cash.save(entry?.id, at, direction, amount, label, note)
            },
            onDelete = { entry?.let { models.cash.delete(it.id) } },
            onDismiss = nav::closeCashSheet,
        )
    }
}

@Composable
private fun Goal(nav: Nav, models: Models, shown: Shown) {
    val goal = nav.goalSheet?.let { id -> shown.goals.goals.firstOrNull { it.goal.id == id }?.goal }
    if (goal == null && nav.goalSheet != NEW_GOAL) return
    val close = { nav.goalSheet = null }
    SikaSheet(close) {
        GoalSheet(
            goal = goal,
            onSave = { name, target, day -> models.goals.saveGoal(goal?.id, name, target, day) },
            onDismiss = close,
        )
    }
}

@Composable
private fun GoalMove(nav: Nav, models: Models, shown: Shown) {
    val progress = shown.goals.goals.firstOrNull { it.goal.id == nav.goalMove && !it.archived } ?: return
    val close = { nav.goalMove = null }
    SikaSheet(close) {
        GoalMoveSheet(
            progress = progress,
            startTakeOut = nav.goalMoveOut,
            onSave = { direction, amount, at, note -> models.goals.addMove(progress.goal.id, direction, amount, at, note) },
            onDismiss = close,
        )
    }
}

@Composable
private fun Debt(nav: Nav, models: Models, shown: Shown) {
    val close = { nav.debtSheet = false }
    SikaSheet(close) {
        DebtSheet(
            book = shown.debts.book,
            startKind = nav.debtSheetKind,
            startPerson = nav.debtSheetPerson,
            onSave = models.debts::addTyped,
            onDismiss = close,
        )
    }
}

/** Marks one payment, or parts of it, as lent, borrowed or paid back. */
@Composable
private fun DebtLink(row: TransactionEntity, nav: Nav, models: Models, shown: Shown) {
    val close = { nav.debtLink = null }
    SikaSheet(close) {
        DebtLinkSheet(
            row = row,
            lines = shown.debts.book.linesFor(row.txId),
            book = shown.debts.book,
            split = shown.home.items[row.id].orEmpty().isNotEmpty(),
            onSave = { kind, parts -> models.debts.saveForPayment(row, kind, parts) },
            onDismiss = close,
        )
    }
}

@Composable
private fun Payment(row: TransactionEntity, nav: Nav, models: Models, shown: Shown) {
    val context = LocalContext.current
    val vm = models.home
    val close = { nav.payment = null }
    val timesWithThisName by produceState(0, row.id) { value = vm.timesWithSameName(row) }
    val items = shown.home.items[row.id].orEmpty()
    val debts = shown.debts.book.linesFor(row.txId)
    // Answered here, so the shade's "what was it for?" for this row is now a question already
    // answered. Left up, it invited a second, conflicting answer.
    fun answered() = CategoryPrompt.cancel(context, row.id)

    SikaSheet(close, full = false) {
        TransactionSheet(
            row = row,
            categories = remember(shown.categories, shown.moneyInCategories, row.label, row.direction) {
                categoriesFor(row, shown)
            },
            gapCategories = shown.categories.map { it.name },
            labelMoneyIn = shown.labelMoneyIn,
            timesWithThisName = timesWithThisName,
            items = items,
            // A payment carrying a loan can't also be split, nor a split one marked as a loan.
            canSplit = !DemoMode.active && Split.canSplit(row) && debts.isEmpty(),
            canMarkDebt = !DemoMode.active && row.parsedOk && items.isEmpty(),
            debtText = Debts.rowText(debts),
            onDebt = { nav.debtLink = row.id; close() },
            onSplit = { category, name, extras -> vm.saveSplit(row, category, name, extras); answered() },
            onPick = { category, alsoRemember -> vm.setCategory(row, category, alsoRemember); answered() },
            onNote = { vm.setNote(row, it) },
            onAddCategory = { vm.addCategory(it, forMoneyIn = row.direction == Direction.IN) },
            onDismiss = close,
            pastGapNotes = shown.home.pastGapNotes,
            onGapAnswer = { category, note ->
                vm.fileGap(row.id, category)
                vm.explainGap(row.id, note)
                GapAlert.cancel(context, row.id)
            },
            onCountAnyway = { vm.setCountAnyway(row.id, it) },
            onUndoMove = { vm.undoMove(row.id) },
            onCheckReading = {
                close()
                nav.fixing = row.id
                models.fix.open(row.id)
            },
            several = shown.severalFor(row),
            onAccount = { models.lines.move(row.id, it) },
        )
    }
}

/**
 * Money in is offered the money-in list and nothing else.
 *
 * ⚠ A row already filed under a put-away category must still show it as its own. Without this the
 * sheet opens with nothing selected, which reads as the label having been lost.
 */
private fun categoriesFor(row: TransactionEntity, shown: Shown): List<CategoryEntity> {
    val list = if (row.direction == Direction.IN) shown.moneyInCategories else shown.categories
    val label = row.label
    return if (label == null || list.any { it.name == label }) list
    else list + CategoryEntity(name = label, sortOrder = Int.MAX_VALUE)
}
