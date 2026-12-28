package gh.mutalib.sika.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R
import gh.mutalib.sika.ui.Aura
import gh.mutalib.sika.ui.count
import gh.mutalib.sika.ui.theme.Accent

/**
 * The categories, in use and put away.
 *
 * ⚠ **Nothing here deletes a category that holds transactions, and that was Mutalib's call.**
 * On 2026-09-01 he said deleting one already in use "can cause problems" and asked for the
 * minus-to-exclude pattern instead. He was right, and the plan he corrected was worse than it
 * looked: it would have moved every affected transaction to `Other`, which keeps the money and
 * throws away the only record of what the money was for.
 *
 * ⚠ **Every row gets the minus — the bin is not an alternative to it. Corrected 2026-09-03.**
 * The first build chose *one* button per row: a bin if the category was unused, the minus if it
 * was not. On Mutalib's phone only Food had ever been used, so the screen showed a single minus
 * and six bins, and he read it exactly right — *"the minus side should be for everything"*.
 * The two operations are not two grades of the same action and must not compete for the same
 * slot:
 *   * **put away** — reversible, offered on every row, changes nothing but what the picker
 *     offers. This is the everyday one, so it is the one that is always there.
 *   * **delete** — permanent, and now reached only by long-pressing a row that is *already*
 *     put away. Two deliberate steps stand between a category and being gone, and the second
 *     one happens on a list you had to go and put things into first.
 */
@Composable
fun CategoriesScreen(
    state: SettingsState,
    animated: Boolean,
    onBack: () -> Unit,
    onHide: (CategoryRow, Boolean) -> Unit,
    onDelete: (List<CategoryRow>) -> Unit,
    onAdd: (String) -> Unit,
    modifier: Modifier = Modifier,
    /**
     * PLAN I1: the same screen for the money-in labels. [state]'s categories are then the
     * money-in list, and the words say "label" where they said "category".
     */
    moneyIn: Boolean = false,
    /**
     * PLAN B1: sets (or, with null, removes) a category's monthly limit. Tapping an in-use
     * spending category opens the limit editor. Money-in labels never get one: money in is
     * not spending.
     */
    onSetLimit: (CategoryRow, Long?) -> Unit = { _, _ -> },
) {
    var adding by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf<CategoryRow?>(null) }
    // PLAN B1: held by id, for the reason `selected` is (see below).
    var limitFor by remember { mutableStateOf<Long?>(null) }

    // ⚠ Held as ids rather than rows. `state` is rebuilt from the database on every change, so
    // a stored `CategoryRow` is a snapshot that stops matching the list the moment anything
    // else edits a category. Ids survive that.
    val selected = remember { mutableStateSetOf<Long>() }
    var selecting by remember { mutableStateOf(false) }
    var confirmingDelete by remember { mutableStateOf(false) }

    val putAway = state.putAway
    val chosen = putAway.filter { it.category.id in selected }

    // Leaving selection mode when the last selectable row goes away — deleted, or brought
    // back — stops an empty "0 selected" bar hanging over a list with nothing in it.
    fun stopSelecting() {
        selecting = false
        selected.clear()
    }
    // ⚠ In an effect, not inline. Writing `selecting` straight from the composition body is
    // a write during composition, which Compose is entitled to re-run — and a state write in
    // a body that re-runs on that same state is how a recomposition loop starts.
    val deletable = putAway.count { it.canDelete }
    LaunchedEffect(deletable) { if (deletable == 0) stopSelecting() }

    BackHandler(enabled = selecting) { stopSelecting() }

    Box(modifier.fillMaxSize()) {
        Aura(animated = animated)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 50.dp, bottom = 150.dp),
        ) {
            item {
                SubScreenHeader(if (moneyIn) "Money-in labels" else "Categories", onBack) {
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .clickable { adding = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_plus),
                            contentDescription = if (moneyIn) "Add a label" else "Add a category",
                            tint = Accent,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
            }

            item {
                SectionLabel("IN USE · OFFERED WHEN YOU LABEL")
                SettingsCard {
                    state.inUse.forEachIndexed { i, row ->
                        if (i > 0) RowDivider()
                        CategoryListRow(
                            row = row,
                            putAway = false,
                            onHide = { confirming = row },
                            onBringBack = {},
                            onOpen = if (moneyIn) null else ({ limitFor = row.category.id }),
                        )
                    }
                }
            }

            if (putAway.isNotEmpty()) {
                item {
                    if (selecting) {
                        SelectionBar(
                            count = chosen.size,
                            onDelete = { if (chosen.isNotEmpty()) confirmingDelete = true },
                            onCancel = { stopSelecting() },
                        )
                    } else {
                        SectionLabel("PUT AWAY · LONG PRESS TO DELETE")
                    }
                    SettingsCard {
                        putAway.forEachIndexed { i, row ->
                            if (i > 0) RowDivider()
                            CategoryListRow(
                                row = row,
                                putAway = true,
                                selecting = selecting,
                                isSelected = row.category.id in selected,
                                onHide = {},
                                onBringBack = { onHide(row, false) },
                                onToggle = {
                                    if (row.category.id in selected) selected -= row.category.id
                                    else selected += row.category.id
                                },
                                onLongPress = {
                                    if (row.canDelete) {
                                        selecting = true
                                        selected += row.category.id
                                    }
                                },
                            )
                        }
                    }
                }
            }

            item {
                // PLAN B1: the only way in to a limit, so it is said first.
                if (!moneyIn) {
                    Footnote(
                        "Tap a category to give it a monthly limit. Finotra tells you when it " +
                            "reaches 80% of the limit, and again at 100%.",
                    )
                }
                Footnote(
                    "Putting one away only stops it being offered. Old transactions keep their " +
                        "label and the report still counts the money.",
                    "To delete for good: put it away first, then long press it in the list below.",
                )
            }
        }
    }

    confirming?.let { row ->
        PutAwayDialog(
            row = row,
            onConfirm = { onHide(row, true); confirming = null },
            onDismiss = { confirming = null },
        )
    }

    if (confirmingDelete) {
        DeleteDialog(
            rows = chosen,
            onConfirm = { onDelete(chosen); confirmingDelete = false; stopSelecting() },
            onDismiss = { confirmingDelete = false },
        )
    }

    // Looked up from the live list, so the dialog opens on the limit as it is now.
    state.inUse.firstOrNull { it.category.id == limitFor }?.let { row ->
        LimitDialog(
            row = row,
            onSave = { onSetLimit(row, it); limitFor = null },
            onDismiss = { limitFor = null },
        )
    }

    if (adding) {
        AddCategoryDialog(
            onAdd = { onAdd(it); adding = false },
            onDismiss = { adding = false },
            moneyIn = moneyIn,
        )
    }
}
