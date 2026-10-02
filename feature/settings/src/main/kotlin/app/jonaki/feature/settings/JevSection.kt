package app.jonaki.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

/** Where Jev is called (D-022). */
enum class JevEndpointUi {
    OPENROUTER,
    TYPESAFE,
}

/** The Jev settings (D-022). */
@Immutable
data class JevUi(
    val enabled: Boolean,
    val pickSkills: Boolean,
    val pickMemories: Boolean,
    val filterSearchResults: Boolean,
    val endpoint: JevEndpointUi,
    /** The key of the chosen endpoint; OpenRouter's is the chat key. */
    val key: KeySlot,
    /** Already formatted, for example "$0.0038". */
    val costSoFar: String,
)

/** Jev's callbacks, apart from the key, which uses the screen's key callbacks. */
class JevActions(
    val onEnabledChange: (Boolean) -> Unit = {},
    val onPickSkillsChange: (Boolean) -> Unit = {},
    val onPickMemoriesChange: (Boolean) -> Unit = {},
    val onFilterSearchResultsChange: (Boolean) -> Unit = {},
    val onEndpointChange: (JevEndpointUi) -> Unit = {},
)

@Composable
internal fun JevSection(jev: JevUi, actions: SettingsActions) {
    val jevActions = actions.jev
    SectionLabel(stringResource(R.string.settings_section_jev))
    Group {
        SwitchRow(
            title = stringResource(R.string.settings_jev_use),
            detail = stringResource(R.string.settings_jev_use_detail),
            checked = jev.enabled,
            onCheckedChange = jevActions.onEnabledChange,
        )
        if (jev.enabled) {
            GroupDivider()
            SwitchRow(stringResource(R.string.settings_jev_skills), null, jev.pickSkills, jevActions.onPickSkillsChange)
            GroupDivider()
            SwitchRow(stringResource(R.string.settings_jev_memories), null, jev.pickMemories, jevActions.onPickMemoriesChange)
            GroupDivider()
            SwitchRow(stringResource(R.string.settings_jev_search), null, jev.filterSearchResults, jevActions.onFilterSearchResultsChange)
        }
    }
    if (!jev.enabled) {
        return
    }
    Spacer(Modifier.size(12.dp))
    EndpointChooser(jev.endpoint, jevActions.onEndpointChange)
    val endpointName = stringResource(
        if (jev.endpoint == JevEndpointUi.OPENROUTER) R.string.settings_jev_openrouter else R.string.settings_jev_typesafe,
    )
    KeyField("$endpointName · ${stringResource(R.string.settings_api_key)}", jev.key, actions)
    Group {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp),
        ) {
            Text(stringResource(R.string.settings_jev_cost), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(jev.costSoFar, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SwitchRow(title: String, detail: String?, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (detail != null) {
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EndpointChooser(selected: JevEndpointUi, onSelect: (JevEndpointUi) -> Unit) {
    val options = listOf(
        JevEndpointUi.OPENROUTER to R.string.settings_jev_openrouter,
        JevEndpointUi.TYPESAFE to R.string.settings_jev_typesafe,
    )
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        options.forEachIndexed { index, (endpoint, label) ->
            SegmentedButton(
                selected = endpoint == selected,
                onClick = { onSelect(endpoint) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
            ) {
                Text(stringResource(label))
            }
        }
    }
}
