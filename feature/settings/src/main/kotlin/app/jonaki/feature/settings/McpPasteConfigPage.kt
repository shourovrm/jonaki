package app.jonaki.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.jonaki.core.ui.JonakiTheme
import app.jonaki.core.ui.MonospaceFamily

/**
 * A server found in pasted text (D-197). The header value is saved with the
 * server and never shown: the page says only that there is one header.
 */
data class PastedServerUi(
    val name: String,
    val url: String,
    /** The address's host without scheme or path, for example "mcp.linear.app". */
    val host: String,
    val headerName: String,
    val headerValue: String,
    /** Null when the server can be added. */
    val refusal: PastedServerRefusal?,
)

/** Why a pasted server is listed but not added (D-197). */
enum class PastedServerRefusal { RUNS_ON_A_COMPUTER, SEVERAL_HEADERS, NO_WEB_ADDRESS, NAME_TAKEN }

/**
 * The Paste a config page (D-197): the text is read as the user types, the
 * servers found are listed, and "Add" saves every server that can be added.
 * [parsePastedConfig] comes from the app, which knows the saved servers.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun McpPasteConfigScreen(
    parsePastedConfig: (String) -> List<PastedServerUi>,
    onBack: () -> Unit,
    onAdd: (List<McpServerInput>) -> Unit,
    modifier: Modifier = Modifier,
) {
    var text by rememberSaveable { mutableStateOf("") }
    val found = remember(text) { parsePastedConfig(text) }
    val addable = found.filter { server -> server.refusal == null }
    Scaffold(
        modifier = modifier,
        topBar = { McpPageBar(title = stringResource(R.string.settings_mcp_paste), onBack = onBack) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = { changed -> text = changed },
                placeholder = { Text(stringResource(R.string.settings_mcp_paste_placeholder)) },
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonospaceFamily),
                minLines = 6,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                stringResource(R.string.settings_mcp_paste_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
            for (server in found) {
                FoundServerLine(server)
            }
            Row(
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
            ) {
                TextButton(onClick = onBack) { Text(stringResource(R.string.settings_cancel)) }
                Spacer(Modifier.size(8.dp))
                Button(
                    onClick = { onAdd(addable.map(::inputOf)) },
                    enabled = addable.isNotEmpty(),
                ) {
                    Text(pluralStringResource(R.plurals.settings_mcp_add_servers, addable.size, addable.size))
                }
            }
        }
    }
}

/** A found server: a check mark with its host, or a cross with the reason it cannot be added. */
@Composable
private fun FoundServerLine(server: PastedServerUi) {
    val refusal = server.refusal
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
    ) {
        if (refusal == null) {
            Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
        } else {
            Icon(Icons.Filled.Close, contentDescription = null, tint = JonakiTheme.colors.deny, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.size(10.dp))
        Column(Modifier.weight(1f)) {
            Text(server.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (refusal == null) {
                Text(
                    stringResource(headerLineOf(server), server.host),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    stringResource(refusalTextOf(refusal)),
                    style = MaterialTheme.typography.bodySmall,
                    color = JonakiTheme.colors.deny,
                )
            }
        }
    }
}

private fun headerLineOf(server: PastedServerUi): Int =
    if (server.headerName.isEmpty()) R.string.settings_mcp_found_no_header else R.string.settings_mcp_found_one_header

private fun refusalTextOf(refusal: PastedServerRefusal): Int = when (refusal) {
    PastedServerRefusal.RUNS_ON_A_COMPUTER -> R.string.settings_mcp_refused_computer
    PastedServerRefusal.SEVERAL_HEADERS -> R.string.settings_mcp_refused_headers
    PastedServerRefusal.NO_WEB_ADDRESS -> R.string.settings_mcp_refused_address
    PastedServerRefusal.NAME_TAKEN -> R.string.settings_mcp_refused_name
}

/** The input the server store saves for a found server; a server without a header keeps none. */
private fun inputOf(server: PastedServerUi): McpServerInput = McpServerInput(
    id = null,
    name = server.name,
    url = server.url,
    headerName = server.headerName,
    headerValue = server.headerValue.ifEmpty { null },
)
