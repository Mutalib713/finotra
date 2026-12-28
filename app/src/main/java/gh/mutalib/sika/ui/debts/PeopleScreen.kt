package gh.mutalib.sika.ui.debts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R
import gh.mutalib.sika.data.DebtKind
import gh.mutalib.sika.ledger.DebtBook
import gh.mutalib.sika.ledger.Debts
import gh.mutalib.sika.ledger.Person
import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.ui.Aura
import gh.mutalib.sika.data.NAME_LIMIT
import gh.mutalib.sika.ui.BackRow
import gh.mutalib.sika.ui.TextBox
import gh.mutalib.sika.ui.WideButton
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.Border
import gh.mutalib.sika.ui.theme.LabelStyle
import gh.mutalib.sika.ui.theme.StatMoneyStyle
import gh.mutalib.sika.ui.theme.Surface
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary

/**
 * Who owes whom (PLAN D1): everyone with a debt, and one person opened with their history.
 * Which one shows is [openKey], a person's [Debts.key].
 *
 * Two kinds of line live here, and every row says which: one marked on a MoMo payment ("MoMo"
 * and the payment's name; tap to open the payment), and one he typed (the pencil, "Typed"; tap
 * to delete it).
 *
 * @param paymentName MTN's name for the payment a line is part of, by txId, or null when that
 * payment isn't on this phone.
 */
@Composable
fun PeopleScreen(
    state: DebtsState,
    openKey: String?,
    animated: Boolean,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onAdd: (kind: DebtKind?, person: String?) -> Unit,
    onDeleteLine: (Long) -> Unit,
    onOpenPayment: (String) -> Unit,
    paymentName: (String) -> String?,
    modifier: Modifier = Modifier,
) {
    val people = state.book.people
    val open = openKey?.let { key -> people.firstOrNull { it.key == key } }
    Box(modifier.fillMaxSize()) {
        Aura(animated = animated)
        if (open != null) {
            PersonDetail(open, state.book.lines, onBack, onAdd, onDeleteLine, onOpenPayment, paymentName)
        } else {
            PeopleList(state.book, people, onBack, onOpen, onAdd)
        }
    }
}

@Composable
private fun PeopleList(
    book: DebtBook,
    people: List<Person>,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onAdd: (kind: DebtKind?, person: String?) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var showSettled by rememberSaveable { mutableStateOf(false) }
    val shown = Debts.search(people, query)
    val oweYou = shown.filter { it.owedToMe > 0L }
    val youOwe = shown.filter { it.iOwe > 0L }
    val settled = shown.filter { it.settled }
    val focus = LocalFocusManager.current

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 50.dp, bottom = 150.dp),
    ) {
        item {
            BackRow("People", "Back to Home", onBack)
            Spacer(Modifier.height(10.dp))
            Text(
                "Who owes you, and whom you owe. Open a payment and tap \"I lent this\" or " +
                    "\"They paid me back\"; type cash and older debts here.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextMuted,
            )
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                Tile("OWED TO YOU", book.owedToMe, Modifier.weight(1f))
                Tile("YOU OWE", book.iOwe, Modifier.weight(1f))
            }
            Spacer(Modifier.height(11.dp))
            WideButton(R.drawable.ic_plus, "Add a debt", { onAdd(null, null) }, Modifier.fillMaxWidth())
            if (people.isNotEmpty()) {
                Spacer(Modifier.height(11.dp))
                // PLAN D1: "search finds debts by person".
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Surface)
                        .border(1.dp, if (query.isNotEmpty()) Accent else Border, RoundedCornerShape(14.dp))
                        .padding(horizontal = 13.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painterResource(R.drawable.ic_search), contentDescription = null, tint = TextMuted, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(10.dp))
                    TextBox(
                        value = query,
                        hint = "Find a person",
                        onChange = { query = it.take(NAME_LIMIT) },
                        keyboard = KeyboardOptions(imeAction = ImeAction.Search),
                        actions = KeyboardActions(onSearch = { focus.clearFocus() }),
                    )
                }
            }
        }

        if (people.isEmpty()) {
            item {
                Spacer(Modifier.height(24.dp))
                Text(
                    "Nobody yet. Lent a friend money for a trotro, or paid a shared bill? Open that " +
                        "payment and tap \"I lent this\". Cash, or a debt from before Finotra: " +
                        "tap Add a debt.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMuted,
                )
            }
        } else if (shown.isEmpty()) {
            item {
                Spacer(Modifier.height(20.dp))
                Text("Nobody called \"${query.trim()}\".", style = MaterialTheme.typography.bodyMedium, color = TextMuted)
            }
        }

        if (oweYou.isNotEmpty()) {
            item { Heading("Owe you") }
            items(oweYou, key = { "in-${it.key}" }) { p -> PersonCard(p) { onOpen(p.key) } }
        }
        if (youOwe.isNotEmpty()) {
            item { Heading("You owe") }
            items(youOwe, key = { "out-${it.key}" }) { p -> PersonCard(p) { onOpen(p.key) } }
        }
        if (settled.isNotEmpty()) {
            item {
                Spacer(Modifier.height(22.dp))
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { showSettled = !showSettled }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Settled (${settled.size})", style = MaterialTheme.typography.titleMedium, color = TextPrimary, modifier = Modifier.weight(1f))
                    Icon(
                        painterResource(if (showSettled) R.drawable.ic_chevron_down else R.drawable.ic_chevron_right),
                        contentDescription = if (showSettled) "Hide settled people" else "Show settled people",
                        tint = TextMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            if (showSettled || query.isNotBlank()) {
                items(settled, key = { "settled-${it.key}" }) { p -> PersonCard(p) { onOpen(p.key) } }
            }
        }
    }
}

@Composable
private fun Heading(text: String) {
    Spacer(Modifier.height(22.dp))
    Text(text, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
}

@Composable
private fun Tile(label: String, amount: Long, modifier: Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(17.dp)).background(Surface).padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(label, style = LabelStyle, color = TextMuted)
        Spacer(Modifier.height(3.dp))
        Text(amount.asCedis(), style = StatMoneyStyle, color = TextPrimary)
    }
}

/** What one person's balances say, in words. Both when both are open: they are never netted. */
private fun owesText(p: Person): String = listOfNotNull(
    p.owedToMe.takeIf { it > 0L }?.let { "Owes you ${it.asCedis()}" },
    p.iOwe.takeIf { it > 0L }?.let { "You owe ${it.asCedis()}" },
).joinToString(" · ").ifEmpty { "Settled" }

@Composable
private fun PersonCard(p: Person, onClick: () -> Unit) {
    Spacer(Modifier.height(9.dp))
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(17.dp))
            .background(Surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(p.name, style = MaterialTheme.typography.titleMedium, color = TextPrimary, maxLines = 1)
            Text(
                owesText(p) + " · " + count(p.lines.size, "entry", "entries"),
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
                maxLines = 1,
            )
        }
        Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = "Open ${p.name}", tint = TextMuted, modifier = Modifier.size(18.dp))
    }
}
