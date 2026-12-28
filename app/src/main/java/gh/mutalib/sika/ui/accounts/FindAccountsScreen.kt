package gh.mutalib.sika.ui.accounts

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.accounts.FindFlow
import gh.mutalib.sika.accounts.FindFlow.Step
import gh.mutalib.sika.ui.Aura
import gh.mutalib.sika.ui.onboarding.PrimaryButton
import gh.mutalib.sika.ui.onboarding.QuietButton
import gh.mutalib.sika.ui.settings.SubScreenHeader
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary

/**
 * "Find my accounts", start to finish (PLAN W2-7): what it does → the scan → what it found → save
 * → what was added. Opened from the account sheet and from Settings. First run has its own screens
 * for the same scan (ui/onboarding/).
 *
 * ⚠ **The intro comes before anything is looked at**, and says exactly what is: the senders'
 * names, and the texts of senders that are not a phone number. A person's texts are never opened.
 *
 * @param onClose leaves the flow; also what "Done" does.
 */
@Composable
fun FindAccountsScreen(
    state: FindState,
    vm: FindViewModel,
    animated: Boolean,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var identifying by rememberSaveable { mutableStateOf<String?>(null) }
    // One step back at a time: from the intro and the end state the way back is out.
    val back = {
        when (state.step) {
            Step.INTRO, Step.DONE, Step.SAVING -> { vm.leave(); onClose() }
            else -> vm.toIntro()
        }
    }
    val finish = { vm.leave(); onClose() }
    BackHandler(onBack = back)

    Box(modifier.fillMaxSize()) {
        Aura(animated = animated)
        LazyColumn(
            Modifier.fillMaxSize().imePadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 50.dp, bottom = 150.dp),
        ) {
            item {
                SubScreenHeader(
                    if (state.step == Step.MANUAL) "Add an account" else "Find my accounts",
                    onBack = back,
                    backLabel = "Back",
                )
                Spacer(Modifier.height(14.dp))
            }
            when (state.step) {
                Step.INTRO -> intro(onScan = { vm.scan() }, onByHand = { vm.scan(byHand = true) })
                Step.SCANNING -> scanning(state.progress, animated, onStop = { vm.toIntro() })
                Step.RESULTS -> results(state, vm::tick, onIdentify = { identifying = it }, onSave = { vm.save() })
                Step.MANUAL -> item { ManualForm(state, onSave = vm::saveByHand) }
                Step.SAVING -> item { Working("Reading the texts", "This takes a few seconds the first time.") }
                Step.DONE -> done(state.done ?: FindFlow.Done(emptyList()), onDone = finish)
                Step.NOTHING -> message(
                    "No accounts found",
                    "Nothing on this phone looks like a money text yet. Finotra can only see texts that are " +
                        "still in the inbox. When a bank or wallet texts you, scan again.",
                    primary = "Done", onPrimary = finish,
                    quiet = "Add one by hand", onQuiet = { vm.scan(byHand = true) },
                )
                Step.NOTHING_NEW -> message(
                    "Nothing new",
                    "Every sender with money texts was already in your list. To switch one on or off, " +
                        "open Settings, then Your accounts.",
                    primary = "Done", onPrimary = finish,
                    quiet = "Add one by hand", onQuiet = { vm.scan(byHand = true) },
                )
                Step.NO_ACCESS -> item { NoAccess(onAllowed = { vm.scan() }) }
                Step.FAILED -> message(
                    "The scan didn't finish",
                    "Something went wrong while reading the phone's message list. Nothing was changed.",
                    primary = "Try again", onPrimary = { vm.scan() },
                    quiet = "Not now", onQuiet = finish,
                )
            }
        }
    }

    val asked = identifying?.let { key -> state.report?.found?.firstOrNull { it.key == key } }
    if (asked != null && state.step == Step.RESULTS) {
        IdentifyFound(
            asked, state.said[asked.key],
            onSave = { vm.identify(asked.key, it); identifying = null },
            onDismiss = { identifying = null },
        )
    }
}

private fun LazyListScope.message(
    title: String,
    body: String,
    primary: String,
    onPrimary: () -> Unit,
    quiet: String,
    onQuiet: () -> Unit,
) {
    item {
        Spacer(Modifier.height(46.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
        Spacer(Modifier.height(8.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = TextMuted)
        Spacer(Modifier.height(26.dp))
        PrimaryButton(primary, onClick = onPrimary)
        Spacer(Modifier.height(4.dp))
        QuietButton(quiet, onQuiet)
    }
}
