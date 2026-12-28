package gh.mutalib.sika.ui.accounts

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import gh.mutalib.sika.R
import gh.mutalib.sika.data.SikaDatabase
import gh.mutalib.sika.ledger.AccountCard
import gh.mutalib.sika.ledger.AccountChoice
import gh.mutalib.sika.ledger.AccountChoiceStore
import gh.mutalib.sika.ledger.AccountGroup
import gh.mutalib.sika.ledger.AccountNames
import gh.mutalib.sika.ledger.SenderAccounts
import gh.mutalib.sika.ledger.Accounts
import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.LabelStyle
import gh.mutalib.sika.ui.theme.StatMoneyStyle
import gh.mutalib.sika.ui.theme.Surface
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine

/**
 * The account every screen is showing, for the whole app (PLAN W2-6).
 *
 * In plain words: one shared value. Home, Activity and Report all read it, so choosing GCB on
 * Home means Activity and Report show GCB too, and each says so at the top. It is saved in the
 * app's own small settings file (SharedPreferences — a key/value file only Sika can read), so
 * the last choice is still there after the phone restarts. Nothing about it is in the ledger
 * database, so no schema change and nothing in backups.
 */
object ChosenAccount {
    private const val FILE = "sika_prefs"
    private const val KEY = "account_choice"

    private val state = MutableStateFlow<AccountChoice>(AccountChoice.All)
    @Volatile private var loaded = false

    private fun store(context: Context): AccountChoiceStore {
        val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        return AccountChoiceStore(read = { prefs.getString(KEY, null) }, write = { prefs.edit { putString(KEY, it) } })
    }

    /** The choice, live. The first call reads the saved one. */
    fun observe(context: Context): StateFlow<AccountChoice> {
        if (!loaded) {
            synchronized(this) {
                if (!loaded) {
                    state.value = store(context).load()
                    loaded = true
                }
            }
        }
        return state
    }

    /**
     * The choice, and the names of the accounts it can name (PLAN W2-7): emits again when he
     * renames one, so every card and heading worked out from it is worked out again.
     */
    fun follow(context: Context): Flow<AccountChoice> =
        combine(
            observe(context),
            SikaDatabase.get(context).senders().observe(),
            SikaDatabase.get(context).lines().observe(),
        ) { choice, senders, lines ->
            AccountNames.set(senders, lines)
            choice
        }

    fun choose(context: Context, choice: AccountChoice) {
        observe(context)
        state.value = choice
        store(context).save(choice)
    }
}

/**
 * The tappable heading: "All accounts ⌄". His pick, 2026-12-19: option A, tap the heading.
 */
@Composable
fun AccountPill(choice: AccountChoice, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(RoundedCornerShape(22.dp))
            .background(Surface)
            .border(1.dp, TextMuted.copy(alpha = 0.35f), RoundedCornerShape(22.dp))
            .clickable(onClickLabel = "Choose which account to show", onClick = onClick)
            .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            Accounts.label(choice),
            style = MaterialTheme.typography.titleMedium,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            // Gives way to the arrow, so a long name shortens instead of pushing it off the pill.
            modifier = Modifier.weight(1f, fill = false),
        )
        Spacer(Modifier.width(6.dp))
        Icon(
            painterResource(R.drawable.ic_chevron_down),
            contentDescription = null,
            tint = TextPrimary,
            modifier = Modifier.size(16.dp),
        )
    }
}

/**
 * What slides up when the heading is tapped: "Show which account?".
 *
 * All accounts first, then each group in the mockup's order — Mobile money, Banks, (other
 * senders), Cash — every account with its balance or "Not available", and its masked ending where
 * the texts print one. "Discover or add an account" sits at the end.
 */
@Composable
fun AccountSheet(
    cards: List<AccountCard>,
    chosen: AccountChoice,
    /** PLAN A2: the senders with several accounts, to say which SIM each is on. */
    senders: List<SenderAccounts>,
    onPick: (AccountChoice) -> Unit,
    onDiscover: () -> Unit,
) {
    LazyColumn(
        Modifier.fillMaxWidth().navigationBarsPadding(),
        contentPadding = PaddingValues(start = 22.dp, end = 22.dp, top = 10.dp, bottom = 22.dp),
    ) {
        item {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.width(38.dp).height(4.dp).clip(CircleShape)
                        .background(TextMuted.copy(alpha = 0.45f)),
                )
            }
            Spacer(Modifier.height(18.dp))
            Text("Show which account?", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
            Spacer(Modifier.height(3.dp))
            Text(
                "Home, Activity and Report all follow this choice.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextMuted,
            )
            Spacer(Modifier.height(14.dp))
            SheetRow(
                name = "All accounts",
                sub = "Everything together",
                balance = null,
                showBalance = false,
                selected = chosen == AccountChoice.All,
                onClick = { onPick(AccountChoice.All) },
            )
        }
        AccountGroup.entries.forEach { group ->
            val inGroup = cards.filter { it.group == group }
            if (inGroup.isEmpty()) return@forEach
            item {
                Spacer(Modifier.height(16.dp))
                Text(group.title.uppercase(), style = LabelStyle, color = TextMuted)
                Spacer(Modifier.height(4.dp))
            }
            inGroup.forEach { card ->
                item {
                    SheetRow(
                        name = card.name,
                        sub = card.ending?.let { "Account ending $it" }
                            ?: oneOfSeveral(card, senders)
                            ?: if (card.choice == AccountChoice.Cash && !card.tracked) "Typed by hand · nothing yet" else null,
                        balance = card.balance,
                        showBalance = true,
                        selected = chosen == card.choice,
                        onClick = { onPick(card.choice) },
                    )
                }
            }
        }
        item {
            Spacer(Modifier.height(18.dp))
            DiscoverButton(onDiscover)
        }
    }
}

/** "MTN MoMo · SIM 1" under his own name for it, or just "SIM 2" under "MTN MoMo 2". */
private fun oneOfSeveral(card: AccountCard, senders: List<SenderAccounts>): String? {
    val choice = card.choice as? AccountChoice.One ?: return null
    val of = senders.firstOrNull { it.several && it.chain == choice.senderChain } ?: return null
    val account = of.accounts.firstOrNull { it.line == choice.line } ?: return null
    return listOfNotNull(of.sender.takeIf { account.named }, account.sim).joinToString(" · ").ifEmpty { null }
}

@Composable
private fun SheetRow(
    name: String,
    sub: String?,
    balance: Long?,
    showBalance: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(if (selected) Accent.copy(alpha = 0.14f) else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleMedium, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = TextMuted)
        }
        if (showBalance) {
            Spacer(Modifier.width(10.dp))
            Text(
                balance?.asCedis() ?: "Not available",
                style = if (balance != null) StatMoneyStyle else MaterialTheme.typography.bodySmall,
                color = if (balance != null) TextPrimary else TextMuted,
            )
        }
        if (selected) {
            Spacer(Modifier.width(10.dp))
            Icon(
                painterResource(R.drawable.ic_check),
                contentDescription = "Showing now",
                tint = Accent,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
