package gh.mutalib.sika.ui.settings

import androidx.compose.foundation.background
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.clickable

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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import gh.mutalib.sika.R
import gh.mutalib.sika.data.TermEntity
import gh.mutalib.sika.ledger.today
import gh.mutalib.sika.ui.AskDialog
import gh.mutalib.sika.ui.Aura
import gh.mutalib.sika.ui.home.ACCRA
import gh.mutalib.sika.ui.theme.Accent

import gh.mutalib.sika.ui.theme.Surface
import gh.mutalib.sika.ui.theme.TextMuted
import gh.mutalib.sika.ui.theme.TextPrimary
import java.time.format.DateTimeFormatter

internal val TERM_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy")

/**
 * The semesters, named.
 *
 * ⚠ **This replaced a single pair of dates**, on Mutalib's instruction 2026-09-02: *"the
 * semester we can label them lets say first sem year 1 or something"*. Naming implies more
 * than one, and more than one is what turns the report's ‹ › from "the same number of days
 * again" into "the semester before this one" — a question that finally has an exact answer.
 *
 * ⚠ **A semester is a lens, not a container.** Deleting one touches no transaction: the rows
 * keep their dates and simply stop being grouped under that name.
 *
 * ⚠ **It still asks first, since 2026-09-04.** "Nothing is at risk" was true of the money and
 * false of the work — Mutalib lost all three of his semesters to a bin that sat one unguarded
 * tap away, and a name plus two dates cannot be recovered from anywhere else in the app.
 */
@Composable
fun SemestersScreen(
    terms: List<TermEntity>,
    onBack: () -> Unit,
    onAdd: () -> Unit,
    onEdit: (TermEntity) -> Unit,
    onDelete: (TermEntity) -> Unit,
    animated: Boolean,
    modifier: Modifier = Modifier,
) {
    val now = today(ACCRA)
    // ⚠ **Deleting asks first. Added 2026-09-04, after Mutalib lost all three of his.**
    // The old reasoning was that a semester is a lens rather than a container, so deleting
    // one risks no transaction and needs no confirmation. That was right about the money and
    // wrong about the work: the name and the two dates are things he sat and typed, they
    // cannot be recovered from anywhere else in the app, and the bin sat one unguarded tap
    // away on a row whose whole body is also tappable.
    var confirming by remember { mutableStateOf<TermEntity?>(null) }

    Box(modifier.fillMaxSize()) {
        Aura(animated = animated)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 50.dp, bottom = 150.dp),
        ) {
            item {
                SubScreenHeader("Semesters", onBack)
                Spacer(Modifier.height(6.dp))
                Text(
                    if (terms.isEmpty()) {
                        "Name the stretches you think in, and the report can group your " +
                            "money by them."
                    } else {
                        "The report steps through these with ‹ ›."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                )
                Spacer(Modifier.height(14.dp))
            }

            items(terms, key = { it.id }) { term ->
                TermRow(
                    term = term,
                    // ⚠ "Now" rather than a tick: a semester that has ended is not wrong, and
                    // marking only the live one answers the question someone actually has.
                    current = term.contains(now),
                    onEdit = { onEdit(term) },
                    onDelete = { confirming = term },
                )
                Spacer(Modifier.height(9.dp))
            }

            item {
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(15.dp))
                        .background(Surface)
                        .clickable(onClick = onAdd)
                        .padding(horizontal = 14.dp, vertical = 15.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("+", style = MaterialTheme.typography.titleMedium, color = Accent)
                    Spacer(Modifier.width(11.dp))
                    Text(
                        "Add a semester",
                        style = MaterialTheme.typography.titleMedium,
                        color = Accent,
                    )
                }
            }
        }
    }

    confirming?.let { term ->
        RemoveTermDialog(
            term = term,
            onConfirm = { onDelete(term); confirming = null },
            onDismiss = { confirming = null },
        )
    }
}

/**
 * ⚠ **Says what survives, not just "are you sure?".** The thing worth knowing here is the
 * thing people fear and the app does not do: no transaction is touched. Naming that is what
 * makes the dialog worth reading rather than a speed bump to tap through.
 */
@Composable
private fun RemoveTermDialog(term: TermEntity, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AskDialog(
        title = "Remove ${term.name}?",
        text = "No transaction is touched — they keep their dates and stop being grouped " +
            "under this name. You would have to type the name and both dates again.",
        confirm = "Remove",
        danger = true,
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}

@Composable
private fun TermRow(
    term: TermEntity,
    current: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(15.dp))
            .background(Surface)
            .clickable(onClick = onEdit)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    term.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                )
                if (current) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Now",
                        style = MaterialTheme.typography.labelSmall
                            .copy(fontWeight = FontWeight.W600),
                        color = Accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Accent.copy(alpha = 0.15f))
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
            Spacer(Modifier.height(3.dp))
            Text(
                // ⚠ `endExclusive` is the day AFTER the term, so the last day shown is one
                // back. Printing the stored date would put every semester one day long than
                // it is, which nobody would notice and everybody would inherit.
                TERM_DATE.format(term.start) + " – " +
                    TERM_DATE.format(term.endExclusive.minusDays(1)),
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
            )
        }
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(18.dp))
                .clickable(onClick = onDelete),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_trash),
                contentDescription = "Remove ${term.name}",
                tint = TextMuted,
                modifier = Modifier.size(15.dp),
            )
        }
    }
}
