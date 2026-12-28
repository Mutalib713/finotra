package gh.mutalib.sika.ui.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R
import gh.mutalib.sika.accounts.FindAccounts.Found
import gh.mutalib.sika.accounts.FindAccounts.Status
import gh.mutalib.sika.accounts.FindFlow
import gh.mutalib.sika.accounts.FindFlow.Said
import gh.mutalib.sika.data.NAME_LIMIT
import gh.mutalib.sika.ui.accounts.FindState
import gh.mutalib.sika.ui.accounts.GroupHeading
import gh.mutalib.sika.ui.accounts.IdentifyFound
import gh.mutalib.sika.ui.accounts.TickBox
import gh.mutalib.sika.ui.settings.RowDivider
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.Bg
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary

// Setup screen 5: what the scan found. Each account is ticked and renamed on its own row.

@Composable
internal fun FoundScreen(
    state: FindState,
    onTick: (String, Boolean) -> Unit,
    onRename: (String, String) -> Unit,
    onIdentify: (String, Said) -> Unit,
    onScanAgain: () -> Unit,
    onNext: () -> Unit,
) {
    val report = state.report
    if (report == null || report.found.isEmpty()) {
        NothingFound(state, onScanAgain, onNext)
        return
    }
    val clock = LocalSetupClock.current
    var renaming by rememberSaveable { mutableStateOf<String?>(null) }
    var asking by rememberSaveable { mutableStateOf<String?>(null) }

    OnboardingFrame(
        OnboardingStep.FOUND,
        primary = addLabel(FindFlow.chosen(report, state.ticks).size), onPrimary = onNext,
        centred = false,
    ) {
        val n = report.found.size
        Headline(if (n == 1) "We found 1 account." else "We found $n accounts.", Modifier.arrives(clock, 0), centred = false)
        Sub(
            (if (state.stopped) "You stopped early, so there may be more. " else "") +
                "Tick the ones to track. Tap a name to change it.",
            Modifier.arrives(clock, 1), centred = false,
        )
        val inOrder = FindFlow.groups(report).flatMap { it.rows }
        FindFlow.groups(report).forEachIndexed { g, group ->
            Part(2 + g * 2) { GroupHeading(group.status) }
            SetupCard(Modifier.arrives(clock, 3 + g * 2)) {
                group.rows.forEachIndexed { i, found ->
                    if (i > 0) RowDivider()
                    val said = state.said[found.key]
                    val unknown = found.status == Status.IDENTIFY
                    // The first few come in one by one. The rest would only keep him waiting.
                    val at = 330 + inOrder.indexOf(found).coerceAtMost(6) * 130
                    FoundRow(
                        modifier = Modifier.slidesIn(clock, at),
                        tickAt = at + 310,
                        found = found,
                        name = FindFlow.name(found, state.names[found.key], said),
                        said = said,
                        ticked = FindFlow.ticked(found, state.ticks),
                        renaming = renaming == found.key,
                        onRenaming = { on -> if (on) renaming = found.key else if (renaming == found.key) renaming = null },
                        onRename = { onRename(found.key, it) },
                        // Sika can't tell what an Identify sender is, so ticking one asks first.
                        onTick = { on -> if (on && unknown && said == null) asking = found.key else onTick(found.key, on) },
                        onIdentify = { asking = found.key },
                    )
                }
            }
        }
    }

    asking?.let { key -> report.found.firstOrNull { it.key == key } }?.let { found ->
        IdentifyFound(
            found, state.said[found.key],
            onSave = { onIdentify(found.key, it); asking = null },
            onDismiss = { asking = null },
        )
    }
}

private fun addLabel(chosen: Int): String = when (chosen) {
    0 -> "Continue without any"
    1 -> "Add 1 account"
    else -> "Add $chosen accounts"
}

@Composable
private fun NothingFound(state: FindState, onScanAgain: () -> Unit, onNext: () -> Unit) {
    val clock = LocalSetupClock.current
    val failed = state.report == null
    OnboardingFrame(
        OnboardingStep.FOUND,
        primary = "Continue", onPrimary = onNext, arrow = true,
        quiet = "Scan again", onQuiet = onScanAgain,
    ) {
        IconTile(if (failed) R.drawable.ic_warning else R.drawable.ic_search, Modifier.arrives(clock, 0), size = 84.dp, glyph = 36.dp)
        Spacer(Modifier.height(18.dp))
        Headline(
            modifier = Modifier.arrives(clock, 1),
            text = when {
                failed -> "The scan didn’t finish"
                state.stopped -> "Nothing found before you stopped"
                else -> "No accounts found yet"
            },
        )
        Sub(
            (if (failed) "Something went wrong while reading this phone’s texts. " else "") +
                "Finotra will still read texts from MTN MoMo, Telecel Cash, GCB Bank and CalBank. For any " +
                "other account, scan again later from Settings.",
            Modifier.arrives(clock, 2),
        )
    }
}

@Composable
private fun FoundRow(
    modifier: Modifier,
    tickAt: Int,
    found: Found,
    name: String,
    said: Said?,
    ticked: Boolean,
    renaming: Boolean,
    onRenaming: (Boolean) -> Unit,
    onRename: (String) -> Unit,
    onTick: (Boolean) -> Unit,
    onIdentify: () -> Unit,
) {
    val clock = LocalSetupClock.current
    // Empty until its turn comes, then ticked with a pop. Tapping it early still ticks it.
    val shown by remember(clock, tickAt) { derivedStateOf { clock.past(tickAt) } }
    Row(modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            if (renaming) RenameField(name, onRename, onDone = { onRenaming(false) }) else NameLine(name) { onRenaming(true) }
            Text(about(found, name), style = SetupType.detail, color = TextMuted)
            if (found.status == Status.IDENTIFY) {
                Text(
                    if (said == null) "Identify this sender" else "You said: ${FindFlow.title(said.kind)}",
                    style = SetupType.detail.copy(fontWeight = FontWeight.W500),
                    color = Accent,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onIdentify).padding(vertical = 4.dp),
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Box(Modifier.graphicsLayer {
            scaleX = if (shown) 0.4f + 0.6f * clock.part(tickAt, 420, BOUNCE) else 1f
            scaleY = scaleX
        }) { TickBox(ticked && shown, onTick, label = name) }
    }
}

/** "SIM 1 · 86 money texts", with its own name first once he has given it another: "MTN MoMo · SIM 1 · …". */
private fun about(found: Found, name: String): String {
    val own = FindFlow.name(found, typed = null, said = null)
    val sim = found.line?.simName?.let { "$it · " }.orEmpty()
    val texts = when (found.possible) {
        0 -> "No money texts yet"
        1 -> "1 money text"
        else -> "${grouped(found.possible)} money texts"
    }
    return (if (name != own) "$own · " else "") + sim + texts
}

@Composable
private fun NameLine(name: String, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClickLabel = "Change its name", onClick = onClick).padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            name, style = SetupType.strong, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Spacer(Modifier.width(8.dp))
        Icon(painterResource(R.drawable.ic_pencil), contentDescription = null, tint = TextMuted, modifier = Modifier.size(14.dp))
    }
}

/** Every letter is kept as it is typed, so leaving the row any way at all keeps the name. */
@Composable
private fun RenameField(name: String, onRename: (String) -> Unit, onDone: () -> Unit) {
    var field by remember { mutableStateOf(TextFieldValue(name, TextRange(name.length))) }
    var wasFocused by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val shape = RoundedCornerShape(13.dp)
    BasicTextField(
        value = field,
        onValueChange = {
            if (it.text.length <= NAME_LIMIT) {
                field = it
                onRename(it.text)
            }
        },
        singleLine = true,
        textStyle = SetupType.strong.copy(color = TextPrimary, fontWeight = FontWeight.W500),
        cursorBrush = SolidColor(Accent),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        decorationBox = { inner ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 5.dp)
                    .clip(shape)
                    .background(Bg)
                    .border(1.5.dp, Accent, shape)
                    .padding(horizontal = 14.dp, vertical = 11.dp),
            ) { inner() }
        },
        modifier = Modifier
            .focusRequester(focus)
            .semantics { contentDescription = "Name for this account" }
            .onFocusChanged {
                if (wasFocused && !it.isFocused) onDone()
                wasFocused = it.isFocused
            },
    )
}
