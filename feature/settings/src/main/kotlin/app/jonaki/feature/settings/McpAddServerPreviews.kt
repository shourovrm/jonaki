package app.jonaki.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import app.jonaki.core.ui.JonakiTheme
import app.jonaki.core.ui.ThemeMode

// The D-029 check for the Add server pages: a 360 dp wide phone at font scale 1.3,
// with a 40-character server name in the list and in the pasted config.

private const val LONG_NAME = "Wonderfully-long-name-for-an-mcp-servers"

private val savedServers = listOf(
    McpServerUi(id = "1", name = LONG_NAME, url = "https://mcp.example.com/mcp"),
    McpServerUi(id = "2", name = "Context7", url = "https://mcp.context7.com/mcp"),
)

private val foundServers = listOf(
    PastedServerUi(LONG_NAME, "https://mcp.linear.app/mcp", "mcp.linear.app", "Authorization", "Bearer lin_sample", null),
    PastedServerUi("filesystem", "", "", "", "", PastedServerRefusal.RUNS_ON_A_COMPUTER),
    PastedServerUi("crowded", "", "", "", "", PastedServerRefusal.SEVERAL_HEADERS),
    PastedServerUi(LONG_NAME, "https://mcp.example.com/mcp", "mcp.example.com", "", "", PastedServerRefusal.NAME_TAKEN),
)

@Composable
private fun AddServerSample(themeMode: ThemeMode) {
    JonakiTheme(themeMode) {
        McpAddServerScreen(servers = savedServers, onBack = {}, onPaste = {}, onSave = {}, onDone = {})
    }
}

@Composable
private fun PasteSample(themeMode: ThemeMode) {
    JonakiTheme(themeMode) {
        McpPasteConfigScreen(parsePastedConfig = { foundServers }, onBack = {}, onAdd = {})
    }
}

@Preview(name = "Add server, dark", widthDp = 360, heightDp = 900, fontScale = 1.3f)
@Composable
private fun AddServerDarkPreview() {
    AddServerSample(ThemeMode.DARK)
}

@Preview(name = "Add server, light", widthDp = 360, heightDp = 900, fontScale = 1.3f)
@Composable
private fun AddServerLightPreview() {
    AddServerSample(ThemeMode.LIGHT)
}

@Preview(name = "Paste a config, dark", widthDp = 360, heightDp = 900, fontScale = 1.3f)
@Composable
private fun PasteDarkPreview() {
    PasteSample(ThemeMode.DARK)
}

@Preview(name = "Paste a config, light", widthDp = 360, heightDp = 900, fontScale = 1.3f)
@Composable
private fun PasteLightPreview() {
    PasteSample(ThemeMode.LIGHT)
}
