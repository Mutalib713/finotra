package gh.mutalib.sika.ui.report

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.ledger.Insights
import gh.mutalib.sika.ui.theme.Accent
import gh.mutalib.sika.ui.theme.TextPrimary

/**
 * PLAN N1: the insight sentences, one under another, on Home and in the report.
 *
 * The same faint accent block the report's "biggest change" sentence used to sit in, because
 * that sentence is now one of these. No icons and no colour per sentence: they are statements
 * of arithmetic, and dressing some of them as alarms would be the report taking a tone the
 * numbers do not carry. Draws nothing when the list is empty.
 */
@Composable
fun InsightsCard(insights: List<Insights.Insight>, modifier: Modifier = Modifier) {
    if (insights.isEmpty()) return
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Accent.copy(alpha = 0.10f))
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        insights.forEachIndexed { index, insight ->
            if (index > 0) Spacer(Modifier.height(10.dp))
            Text(insight.text, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
        }
    }
}
