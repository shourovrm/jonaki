package app.jonaki.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** A reminder or a scheduled task, with the line under it already formatted by the app. */
@Immutable
data class ScheduledItemUi(
    /** What the cancel callback receives. */
    val id: String,
    val title: String,
    /** For example "Daily · Sun 4 Oct, 08:00". */
    val detail: String,
)

/** A past scheduled run, with the line under it already formatted by the app (D-198). */
@Immutable
data class ScheduledRunUi(
    val title: String,
    /** For example "Planned 07:00 · started 07:12 · answered". */
    val detail: String,
)

/** Reminders and scheduled tasks, soonest first, each with Cancel (plan M9 step 3). */
@Composable
internal fun ScheduledSection(items: List<ScheduledItemUi>, onCancel: (id: String) -> Unit) {
    SectionTitle(stringResource(R.string.settings_section_scheduled))
    Group {
        Column {
            if (items.isEmpty()) {
                Text(
                    stringResource(R.string.settings_scheduled_none),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
            items.forEachIndexed { index, item ->
                if (index > 0) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                ScheduledRow(item, onCancel)
            }
        }
    }
}

/** The latest past runs, newest first. The group is hidden while there are none (D-198). */
@Composable
internal fun PastRunsSection(runs: List<ScheduledRunUi>) {
    if (runs.isEmpty()) {
        return
    }
    SectionTitle(stringResource(R.string.settings_section_past_runs))
    Group {
        Column {
            runs.forEachIndexed { index, run ->
                if (index > 0) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                PastRunRow(run)
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 8.dp),
    )
}

/** The title keeps one line and ends in "…", as the scheduled rows do (D-029). */
@Composable
private fun PastRunRow(run: ScheduledRunUi) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(
            run.title,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            run.detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The title keeps one line and ends in "…"; the time gets its own line (D-029). */
@Composable
private fun ScheduledRow(item: ScheduledItemUi, onCancel: (id: String) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                item.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                item.detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = { onCancel(item.id) }) {
            Text(stringResource(R.string.settings_cancel))
        }
    }
}
