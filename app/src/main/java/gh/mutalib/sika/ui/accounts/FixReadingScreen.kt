package gh.mutalib.sika.ui.accounts

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.accounts.FixForm
import gh.mutalib.sika.data.TransactionEntity
import gh.mutalib.sika.ledger.AccountChoice
import gh.mutalib.sika.ledger.Accounts
import gh.mutalib.sika.parser.Direction
import gh.mutalib.sika.ui.AmountField
import gh.mutalib.sika.ui.Aura
import gh.mutalib.sika.ui.Chip
import gh.mutalib.sika.ui.CloseKeyboardWith
import gh.mutalib.sika.ui.SaveButton
import gh.mutalib.sika.ui.debts.NameField
import gh.mutalib.sika.ui.home.ACCRA
import gh.mutalib.sika.ui.onboarding.PrimaryButton
import gh.mutalib.sika.ui.settings.Footnote
import gh.mutalib.sika.ui.settings.SectionLabel
import gh.mutalib.sika.ui.settings.SettingsCard
import gh.mutalib.sika.ui.settings.SubScreenHeader
import gh.mutalib.sika.ui.theme.LabelStyle
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import gh.mutalib.sika.ui.theme.Warn
import java.time.Instant
import java.time.format.DateTimeFormatter

/**
 * "Fix this reading" (PLAN W2-8): the text, what Sika read from it, his corrections, then the
 * check on that sender's older texts. ⚠ Nothing is saved until he agrees to the check.
 *
 * Only for senders he added. MTN, Telecel, GCB and CalBank have hand-written readers, which never
 * guess: a wording they don't know waits under "Messages Sika couldn't read" instead.
 */
@Composable
fun FixReadingScreen(
    state: FixState,
    vm: FixViewModel,
    animated: Boolean,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val back = {
        when (state.step) {
            FixStep.CHECKING, FixStep.CHECKED -> vm.backToForm()
            else -> onClose()
        }
    }
    BackHandler(onBack = back)
    CloseKeyboardWith(state.row?.id ?: 0L)

    Box(modifier.fillMaxSize()) {
        Aura(animated = animated)
        // Keyed by step, so the check opens at its top rather than where the form was scrolled to.
        androidx.compose.runtime.key(state.step == FixStep.CHECKED, state.step == FixStep.DONE) {
            LazyColumn(
                Modifier.fillMaxSize().imePadding(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 50.dp, bottom = 150.dp),
            ) {
                item {
                    SubScreenHeader("Fix this reading", onBack = back, backLabel = "Back")
                    Spacer(Modifier.height(12.dp))
                }
                val row = state.row
                val form = state.form
                item {
                    when {
                        row == null || form == null -> state.problem?.let {
                            Text(it, style = MaterialTheme.typography.bodyMedium, color = TextMuted)
                        }
                        state.step == FixStep.DONE -> Done(state, onClose)
                        state.step == FixStep.CHECKED || state.step == FixStep.SAVING ->
                            state.checked?.let { Check(row, form, it, saving = state.step == FixStep.SAVING, onSave = vm::save, onBack = vm::backToForm) }
                        else -> Form(row, form, state, vm)
                    }
                }
            }
        }
    }
}

@Composable
private fun OriginalText(row: TransactionEntity) {
    SectionLabel("THE TEXT")
    SettingsCard {
        Column(Modifier.fillMaxWidth().padding(vertical = 13.dp)) {
            Text(row.rawBody.trim(), style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            Spacer(Modifier.height(7.dp))
            Text(
                Accounts.name(AccountChoice.of(row)) + " · " + WHEN.format(Instant.ofEpochMilli(row.occurredAt).atZone(ACCRA)),
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
            )
        }
    }
}

@Composable
private fun Form(row: TransactionEntity, form: FixForm, state: FixState, vm: FixViewModel) {
    OriginalText(row)
    SectionLabel("WHAT FINOTRA READ")
    Text(
        "Change anything that doesn't match the text.",
        style = MaterialTheme.typography.bodySmall,
        color = TextMuted,
        modifier = Modifier.padding(start = 4.dp),
    )
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip("Money out", selected = form.direction == Direction.OUT) { vm.edit(form.copy(direction = Direction.OUT)) }
        Chip("Money in", selected = form.direction == Direction.IN) { vm.edit(form.copy(direction = Direction.IN)) }
    }
    Spacer(Modifier.height(16.dp))
    Text("AMOUNT", style = LabelStyle, color = TextMuted)
    Spacer(Modifier.height(7.dp))
    AmountField(form.amount) { vm.edit(form.copy(amount = it)) }
    Spacer(Modifier.height(14.dp))
    Row {
        Column(Modifier.weight(1f)) {
            Text("FEE", style = LabelStyle, color = TextMuted)
            Spacer(Modifier.height(7.dp))
            AmountField(form.fee) { vm.edit(form.copy(fee = it)) }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1.3f)) {
            Text("BALANCE AFTER", style = LabelStyle, color = TextMuted)
            Spacer(Modifier.height(7.dp))
            AmountField(form.balance, allowMinus = true) { vm.edit(form.copy(balance = it)) }
        }
    }
    Spacer(Modifier.height(14.dp))
    Text(if (form.direction == Direction.IN) "FROM" else "TO", style = LabelStyle, color = TextMuted)
    Spacer(Modifier.height(7.dp))
    NameField(form.who, "The name in the text") { vm.edit(form.copy(who = it)) }
    Footnote("Leave a box empty if the text doesn't say.")
    state.problem?.let {
        Spacer(Modifier.height(12.dp))
        Text(it, style = MaterialTheme.typography.bodyMedium, color = Warn)
    }
    Spacer(Modifier.height(18.dp))
    val problem = form.problem()
    val checking = state.step == FixStep.CHECKING
    SaveButton(
        ready = problem == null && !checking,
        label = when {
            checking -> "Checking…"
            problem != null -> problem
            form.unchanged(row) -> "It's right"
            else -> "Check the change"
        },
        onClick = vm::check,
    )
    Footnote("Nothing is saved yet. Finotra first tries this on the sender's other texts and shows you.")
}

@Composable
private fun Done(state: FixState, onClose: () -> Unit) {
    val n = state.checked?.preview?.changes ?: 0
    Spacer(Modifier.height(20.dp))
    Text("Rule saved", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
    Spacer(Modifier.height(7.dp))
    Text(
        when (n) {
            0 -> "No transactions needed changing."
            1 -> "1 transaction was read again. Its label and note are untouched."
            else -> "$n transactions were read again. Their labels and notes are untouched."
        } + " New texts in this wording are read your way.",
        style = MaterialTheme.typography.bodyMedium,
        color = TextMuted,
    )
    Spacer(Modifier.height(8.dp))
    Text(
        "A reading is marked Not checked until the sender's own balance agrees with it.",
        style = MaterialTheme.typography.bodyMedium,
        color = TextMuted,
    )
    Spacer(Modifier.height(24.dp))
    PrimaryButton("Done", onClick = onClose)
}

internal val WHEN = DateTimeFormatter.ofPattern("d MMM yyyy, h:mma")
