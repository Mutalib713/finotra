package gh.mutalib.sika.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R
import androidx.compose.ui.text.font.FontWeight
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.Surface
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary

// Small pieces the goal, people and account screens share.

@Composable
internal fun Bar(fraction: Float, fill: Color, track: Color) {
    Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(track)) {
        if (fraction > 0f) {
            Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(4.dp).clip(RoundedCornerShape(2.dp)).background(fill))
        }
    }
}

@Composable
internal fun Badge(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = Accent,
        modifier = Modifier.padding(start = 6.dp).clip(RoundedCornerShape(10.dp))
            .background(Accent.copy(alpha = 0.14f)).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
internal fun Note(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = TextPrimary,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Surface)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    )
}

@Composable
internal fun BackRow(title: String, backLabel: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(40.dp).clip(RoundedCornerShape(20.dp)).clickable(onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_back_double),
                contentDescription = backLabel,
                tint = TextPrimary,
                modifier = Modifier.size(21.dp),
            )
        }
        Spacer(Modifier.width(6.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, color = TextPrimary, maxLines = 1)
    }
}

@Composable
internal fun WideButton(icon: Int, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(RoundedCornerShape(17.dp))
            .background(Surface)
            .clickable(onClick = onClick)
            .padding(vertical = 13.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.titleMedium, color = Accent)
    }
}

@Composable
internal fun Action(icon: Int, label: String, tint: Color = TextPrimary, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 15.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = if (tint == TextPrimary) TextMuted else tint, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(12.dp))
        Text(label, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.W400), color = tint)
    }
}

/** The mark every typed figure carries: a pencil and the word. Never colour alone. */
@Composable
internal fun TypedMark(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(
            painterResource(R.drawable.ic_pencil),
            contentDescription = null,
            tint = TextMuted,
            modifier = Modifier.size(11.dp),
        )
        Spacer(Modifier.width(3.dp))
        Text("Typed", style = MaterialTheme.typography.bodySmall, color = TextMuted)
    }
}
