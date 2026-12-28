package gh.mutalib.sika.ui.home

import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R
import gh.mutalib.sika.data.CategoryEntity
import gh.mutalib.sika.parser.asCedis
import gh.mutalib.sika.parser.parseMoney
import gh.mutalib.sika.data.NOTE_LIMIT
import gh.mutalib.sika.ui.Chip
import gh.mutalib.sika.ui.TextBox
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.Border
import gh.mutalib.sika.ui.theme.CellMoneyStyle
import gh.mutalib.sika.ui.theme.LabelStyle
import gh.mutalib.sika.ui.theme.Surface
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import gh.mutalib.sika.ui.theme.Warn

// Splitting one payment into several items, inside the payment sheet.

// ------------------------------------------------------------------ PLAN S1: items

/** A small accent-coloured link: how the sheet offers things without adding boxes. */
@Composable
internal fun TextLink(text: String, onClick: () -> Unit) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = Accent,
        modifier = Modifier.clickable(onClick = onClick).padding(vertical = 8.dp),
    )
}

/**
 * The items of one payment (PLAN S1, his answers of 2026-12-07).
 *
 * ⚠ **The first item takes what is left, and it is SHOWN, not typed.** It is the category
 * picked above and the name in "What was it for?"; its amount is the payment minus every item
 * below it. So the items can never fail to add up, and there is no "GHS 2.00 left to assign"
 * puzzle to finish before Save works. The only way to go wrong is to type more than the
 * payment, and that is said in words, in the warning colour, right where it happens.
 *
 * ⚠ Starts with ONE extra item, never two: Actual Budget opened splits with two empty rows and
 * a user who itemises single purchases had to delete one every time (issue #9493, 2026-11).
 */
@Composable
internal fun SplitSection(
    total: Long,
    firstLabel: String?,
    firstName: String,
    firstAmount: Long,
    extras: List<ItemDraft>,
    categories: List<CategoryEntity>,
    onRemove: (ItemDraft) -> Unit,
    onAdd: () -> Unit,
) {
    Text("SPLIT INTO ITEMS", style = LabelStyle, color = TextMuted)
    Spacer(Modifier.height(8.dp))

    // The first item: read-only, because it is everything the others leave.
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Surface)
            .border(1.dp, Border, RoundedCornerShape(14.dp))
            .padding(horizontal = 13.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                listOfNotNull(firstLabel ?: "Pick a category above", firstName.ifEmpty { null }).joinToString(" · "),
                style = MaterialTheme.typography.titleMedium,
                color = if (firstLabel == null) TextMuted else TextPrimary,
                maxLines = 1,
            )
            Text("Takes what is left", style = MaterialTheme.typography.bodySmall, color = TextMuted)
        }
        Text(
            if (firstAmount > 0L) firstAmount.asCedis() else "—",
            style = CellMoneyStyle,
            color = if (firstAmount > 0L) TextPrimary else Warn,
        )
    }
    if (firstAmount <= 0L) {
        Spacer(Modifier.height(6.dp))
        Text(
            "These items come to more than the ${total.asCedis()} you paid.",
            style = MaterialTheme.typography.bodySmall,
            color = Warn,
        )
    }

    extras.forEach { draft ->
        Spacer(Modifier.height(10.dp))
        ItemCard(draft, categories, onRemove = { onRemove(draft) })
    }

    TextLink("+ Add another item", onAdd)
}

@Composable
internal fun ItemCard(draft: ItemDraft, categories: List<CategoryEntity>, onRemove: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Surface)
            .border(1.dp, Border, RoundedCornerShape(14.dp))
            .padding(horizontal = 13.dp, vertical = 11.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("GHS", style = LabelStyle, color = TextMuted)
            Spacer(Modifier.width(6.dp))
            BasicTextField(
                value = draft.amount,
                // Digits and one point only; parseMoney decides what it means.
                onValueChange = { typed -> draft.amount = typed.filter { it.isDigit() || it == '.' }.take(9) },
                singleLine = true,
                textStyle = CellMoneyStyle.copy(color = TextPrimary),
                cursorBrush = SolidColor(Accent),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Next,
                ),
                modifier = Modifier.width(96.dp),
                decorationBox = { inner ->
                    if (draft.amount.isEmpty()) {
                        Text("0.00", style = CellMoneyStyle, color = TextMuted)
                    }
                    inner()
                },
            )
            Spacer(Modifier.width(10.dp))
            TextBox(draft.name, "What was it? (optional)", { draft.name = it.take(NOTE_LIMIT) })
            Box(
                Modifier.size(32.dp).clip(CircleShape).clickable(onClick = onRemove),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.ic_close),
                    contentDescription = "Remove this item",
                    tint = TextMuted,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
        Spacer(Modifier.height(9.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            categories.forEach { category ->
                Chip(
                    label = category.name,
                    selected = draft.label == category.name,
                    onClick = { draft.label = category.name },
                )
            }
        }
    }
}
