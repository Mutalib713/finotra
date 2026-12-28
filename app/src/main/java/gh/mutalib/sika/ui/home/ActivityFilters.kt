package gh.mutalib.sika.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R
import gh.mutalib.sika.ui.TextBox
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.AccentContrast
import gh.mutalib.sika.ui.theme.Border
import gh.mutalib.sika.ui.theme.Surface
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary

// Activity's search box and the chips that narrow the list.

/** One of the five filter chips: filled when on, as in the mockup. */
@Composable
internal fun KindChip(label: String, on: Boolean, onClick: () -> Unit) {
    Text(
        label,
        style = MaterialTheme.typography.bodyMedium,
        // Text on the accent is always AccentContrast (dark ink in dark mode, white in light).
        color = if (on) AccentContrast else TextPrimary,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(17.dp))
            .background(if (on) Accent else Surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 9.dp),
    )
}

@Composable
internal fun SearchField(value: String, onValue: (String) -> Unit) {
    // ⚠ Outlined, with the magnifier inside it. A filled box with grey placeholder text
    // does not read as typeable - the same mistake the note field made, found by Mutalib on
    // 2026-09-01. A placeholder is not an affordance.
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Surface)
            .border(1.dp, if (value.isEmpty()) Border else Accent, RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(R.drawable.ic_search),
            contentDescription = null,
            tint = if (value.isEmpty()) TextMuted else Accent,
            modifier = Modifier.size(15.dp),
        )
        Spacer(Modifier.width(10.dp))
        TextBox(value, "Search name, amount or ID", onValue, KeyboardOptions.Default)
        if (value.isNotEmpty()) {
            Icon(
                painterResource(R.drawable.ic_close),
                contentDescription = "Clear the search",
                tint = TextMuted,
                modifier = Modifier.size(18.dp).clickable { onValue("") },
            )
        }
    }
}

/**
 * A chip that opens a menu. It shows the CURRENT choice rather than the name of the field: a
 * chip reading "Date" makes you open it to find out what it is doing.
 */
@Composable
internal fun MenuChip(
    label: String,
    on: Boolean,
    options: List<String>,
    onPick: (Int) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .clip(RoundedCornerShape(17.dp))
                .background(if (on) Accent else Surface)
                .clickable { open = true }
                .padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                color = if (on) AccentContrast else TextMuted,
                maxLines = 1,
            )
            Spacer(Modifier.width(4.dp))
            Icon(
                painterResource(R.drawable.ic_chevron_down),
                contentDescription = null,
                tint = if (on) AccentContrast else TextMuted,
                modifier = Modifier.size(15.dp),
            )
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            containerColor = Surface,
        ) {
            options.forEachIndexed { index, option ->
                DropdownMenuItem(
                    text = {
                        Text(
                            option,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (option == label) Accent else TextPrimary,
                        )
                    },
                    onClick = { onPick(index); open = false },
                )
            }
        }
    }
}
