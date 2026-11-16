package app.jonaki.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * The Add server page (D-197): the known servers, then a pasted config or the
 * by-hand form. A no-key server is added at once and the page stays, so the
 * user can add more; the other saves return to the server list through [onDone].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun McpAddServerScreen(
    servers: List<McpServerUi>,
    onBack: () -> Unit,
    onPaste: () -> Unit,
    onSave: (McpServerInput) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // "" while closed, BY_HAND for the empty form, else the name of the known server the form starts from.
    var dialogFor by rememberSaveable { mutableStateOf("") }
    Scaffold(
        modifier = modifier,
        topBar = { McpPageBar(title = stringResource(R.string.settings_mcp_add), onBack = onBack) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            SectionLabel(stringResource(R.string.settings_mcp_known_group))
            Group {
                KnownMcpServers.forEachIndexed { index, known ->
                    if (index > 0) GroupDivider()
                    KnownServerRow(
                        known = known,
                        added = servers.any { server -> server.url == known.url },
                        onClick = {
                            val nameTaken = servers.any { server -> server.name.equals(known.name, ignoreCase = true) }
                            // A token must be typed, and the form checks a taken name, so both open the form.
                            if (known.headerName.isNotEmpty() || nameTaken) {
                                dialogFor = known.name
                            } else {
                                onSave(McpServerInput(id = null, name = known.name, url = known.url, headerName = "", headerValue = null))
                            }
                        },
                    )
                }
            }
            SectionLabel(stringResource(R.string.settings_mcp_another_group))
            Group {
                NavigationRow(text = stringResource(R.string.settings_mcp_paste), onClick = onPaste)
                GroupDivider()
                NavigationRow(text = stringResource(R.string.settings_mcp_by_hand), onClick = { dialogFor = BY_HAND })
            }
        }
    }
    if (dialogFor.isEmpty()) {
        return
    }
    McpServerDialog(
        editing = null,
        known = KnownMcpServers.firstOrNull { known -> known.name == dialogFor },
        servers = servers,
        onSave = { input ->
            onSave(input)
            onDone()
        },
        onRemove = { _ -> },
        onDismiss = { dialogFor = "" },
    )
}

/** One known server: its name on one line, what it does in up to two, and whether it needs a key (D-197). */
@Composable
private fun KnownServerRow(known: KnownMcpServer, added: Boolean, onClick: () -> Unit) {
    val needsToken = known.headerName.isNotEmpty()
    val need = when {
        added -> R.string.settings_mcp_added
        needsToken -> R.string.settings_mcp_needs_token
        else -> R.string.settings_mcp_no_key
    }
    val needColor = if (needsToken && !added) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !added, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(known.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(known.what),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            stringResource(need),
            style = MaterialTheme.typography.labelMedium,
            color = needColor,
            maxLines = 1,
        )
    }
}

/** The title bar of an Add server page, with the same back arrow as the other Settings pages. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun McpPageBar(title: String, onBack: () -> Unit) {
    TopAppBar(
        title = { Text(title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.settings_back))
            }
        },
    )
}

/** Marks the by-hand form in the dialog state, where a known server's name would otherwise go. */
private const val BY_HAND = "by-hand"
