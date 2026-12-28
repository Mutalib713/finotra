package gh.mutalib.sika.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import gh.mutalib.sika.parser.asCedis
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R
import gh.mutalib.sika.ui.agree
import gh.mutalib.sika.ui.count
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.AccentContrast
import gh.mutalib.sika.ui.theme.Border
import gh.mutalib.sika.ui.theme.Danger
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import gh.mutalib.sika.ui.theme.categoryColor
import gh.mutalib.sika.ui.theme.categoryIcon
import gh.mutalib.sika.ui.theme.incomingIcon

// One category in the list, and the bar that appears while several are ticked.

/**
 * Replaces the PUT AWAY label while a selection is running.
 *
 * ⚠ **Takes the label's place rather than sitting above it**, so nothing below moves when
 * selection starts. A list that jumps under your finger the instant you long-press is how you
 * end up selecting the row you did not mean to.
 */
@Composable
internal fun SelectionBar(count: Int, onDelete: () -> Unit, onCancel: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 24.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (count == 0) "Choose what to delete" else "$count selected",
            style = MaterialTheme.typography.titleMedium,
            color = TextPrimary,
            modifier = Modifier.weight(1f),
        )
        Text(
            "Cancel",
            style = MaterialTheme.typography.bodyMedium,
            color = TextMuted,
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onCancel)
                .padding(horizontal = 10.dp, vertical = 6.dp),
        )
        Spacer(Modifier.width(2.dp))
        Text(
            "Delete",
            style = MaterialTheme.typography.titleMedium,
            // ⚠ Greyed at zero rather than hidden. A button that vanishes and reappears as you
            // tick rows reads as a glitch; one that is plainly not ready reads as an instruction.
            color = if (count == 0) TextMuted else Danger,
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onDelete)
                .padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

@Composable
internal fun CategoryListRow(
    row: CategoryRow,
    putAway: Boolean,
    onHide: () -> Unit,
    onBringBack: () -> Unit,
    selecting: Boolean = false,
    isSelected: Boolean = false,
    onToggle: () -> Unit = {},
    onLongPress: () -> Unit = {},
    /** PLAN B1: opens the limit editor. Null where a row has nothing to open. */
    onOpen: (() -> Unit)? = null,
) {
    val name = row.category.name
    Row(
        // ⚠ Dimmed, not greyed out. A put-away category is still a real thing you can bring
        // back in one tap; drawing it in the disabled colour would say it is broken.
        Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = if (putAway && !isSelected) 0.55f else 1f }
            .then(
                when {
                    putAway -> Modifier.combinedClickable(
                        // ⚠ A plain tap does nothing outside selection mode. The row is not a
                        // link to anywhere, and a tap target that sometimes acts and sometimes
                        // does not is worse than one that never does.
                        enabled = selecting || row.canDelete,
                        onClick = { if (selecting && row.canDelete) onToggle() },
                        onLongClick = onLongPress,
                    )
                    // PLAN B1: an in-use spending category always opens its limit, so the tap
                    // always does the same thing on every row.
                    onOpen != null -> Modifier.clickable(onClick = onOpen)
                    else -> Modifier
                },
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Money in keeps the one mark and the accent it has everywhere else: no new
            // colours enter the app, and the name already says which label it is.
            if (row.category.forMoneyIn) CategoryTile(Accent, incomingIcon())
            else CategoryTile(categoryColor(name), categoryIcon(name))
            Spacer(Modifier.width(12.dp))
            Column {
                Text(name, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Spacer(Modifier.height(2.dp))
                Text(
                    usageLine(row, putAway, selecting),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                )
            }
        }
        when {
            // Selection replaces the row's own button, so there is never a tick box next to a
            // button that does something else.
            selecting -> SelectionMark(selected = isSelected, selectable = row.canDelete)

            // `Other` is where anything that fits nothing else goes. Hide it and a transaction
            // can end up with no honest answer available at all.
            row.category.isProtected -> Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painterResource(R.drawable.ic_lock),
                    contentDescription = null,
                    tint = TextMuted,
                    modifier = Modifier.size(13.dp),
                )
                Spacer(Modifier.width(5.dp))
                Text("Kept", style = MaterialTheme.typography.bodySmall, color = TextMuted)
            }

            putAway -> CircleButton(
                icon = R.drawable.ic_plus,
                description = "Bring $name back",
                tint = Accent,
                borderColor = Accent.copy(alpha = 0.4f),
                onClick = onBringBack,
            )

            else -> CircleButton(
                icon = R.drawable.ic_minus,
                description = "Put $name away",
                tint = TextMuted,
                onClick = onHide,
            )
        }
    }
}

/**
 * The tick box, or a lock where a row cannot be deleted.
 *
 * ⚠ **An undeletable row shows a lock rather than an empty box.** An empty box that refuses to
 * fill in reads as a broken tap; a lock says the row is not eligible, and the line underneath
 * the name says why.
 */
@Composable
private fun SelectionMark(selected: Boolean, selectable: Boolean) {
    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
        if (!selectable) {
            Icon(
                painterResource(R.drawable.ic_lock),
                contentDescription = "Cannot be deleted",
                tint = TextMuted,
                modifier = Modifier.size(14.dp),
            )
        } else {
            Box(
                Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .then(
                        if (selected) Modifier.background(Danger)
                        else Modifier.border(1.5.dp, Border, CircleShape),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) {
                    Icon(
                        painterResource(R.drawable.ic_check),
                        contentDescription = "Selected",
                        tint = AccentContrast,
                        modifier = Modifier.size(13.dp),
                    )
                }
            }
        }
    }
}

private fun usageLine(row: CategoryRow, putAway: Boolean, selecting: Boolean = false): String = when {
    // During a selection the question is not "how much have I used this" but "can this go",
    // so the one row that cannot answers before being asked.
    selecting && !row.canDelete && row.category.isProtected -> "Always kept"
    selecting && !row.canDelete -> count(row.uses, "transaction") + " " +
        agree(row.uses, "uses", "use") + " it, so it stays"
    putAway && row.uses == 0 -> "Never used"
    putAway -> count(row.uses, "transaction") + " " +
        agree(row.uses, "keeps", "keep") + " this label"
    else -> (if (row.uses == 0) "Never used" else count(row.uses, "transaction")) +
        // PLAN B1: the limit, where it is set — the row is also how you change it.
        (row.category.monthlyLimit?.let { " · limit ${it.asCedis()} a month" } ?: "")
}
