package app.jonaki.feature.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

/** An account at another service that the agent can use once its token is saved (D-215). */
@Immutable
data class ConnectorUi(
    val name: String,
    val what: String,
    val token: KeySlot,
    /** Where the user makes the token. */
    val tokenPageUrl: String,
)

@Composable
internal fun ConnectorsPage(connectors: List<ConnectorUi>, actions: SettingsActions) {
    val uriHandler = LocalUriHandler.current
    for (connector in connectors) {
        SectionLabel(connector.name)
        Group {
            Text(
                connector.what,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
            )
            KeyField(stringResource(R.string.settings_connector_token), connector.token, actions)
            if (!connector.token.isSet) {
                TextButton(
                    onClick = { uriHandler.openUri(connector.tokenPageUrl) },
                    modifier = Modifier.padding(start = 4.dp, bottom = 4.dp),
                ) {
                    Text(stringResource(R.string.settings_connector_make_token, connector.name))
                }
            }
        }
    }
}
