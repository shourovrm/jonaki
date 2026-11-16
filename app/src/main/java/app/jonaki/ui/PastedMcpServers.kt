package app.jonaki.ui

import app.jonaki.feature.settings.PastedServerRefusal
import app.jonaki.feature.settings.PastedServerUi
import app.jonaki.tools.mcp.PasteRefusal
import app.jonaki.tools.mcp.PastedMcpServer
import java.net.URI

/**
 * The servers of a pasted config as the Add server page lists them (D-197).
 * A usable server whose name a saved server or an earlier usable server of the
 * same paste already has is refused as a name taken, because the model finds a
 * server by its name (D-104).
 */
fun pastedServersFor(parsed: List<PastedMcpServer>, savedNames: List<String>): List<PastedServerUi> {
    val takenNames = savedNames.mapTo(mutableSetOf()) { name -> name.lowercase() }
    val shown = mutableListOf<PastedServerUi>()
    for (server in parsed) {
        val ui = shownServer(server, takenNames)
        shown += ui
        if (ui.refusal == null) {
            takenNames += ui.name.lowercase()
        }
    }
    return shown
}

private fun shownServer(server: PastedMcpServer, takenNames: Set<String>): PastedServerUi = when (server) {
    is PastedMcpServer.Usable -> PastedServerUi(
        name = server.name,
        url = server.url,
        host = hostOf(server.url),
        headerName = server.headerName,
        headerValue = server.headerValue,
        refusal = if (server.name.lowercase() in takenNames) PastedServerRefusal.NAME_TAKEN else null,
    )
    // A refused server has nothing to add, so only its name and reason are shown.
    is PastedMcpServer.Refused -> PastedServerUi(
        name = server.name,
        url = "",
        host = "",
        headerName = "",
        headerValue = "",
        refusal = refusalOf(server.reason),
    )
}

private fun refusalOf(reason: PasteRefusal): PastedServerRefusal = when (reason) {
    PasteRefusal.RUNS_ON_A_COMPUTER -> PastedServerRefusal.RUNS_ON_A_COMPUTER
    PasteRefusal.SEVERAL_HEADERS -> PastedServerRefusal.SEVERAL_HEADERS
    PasteRefusal.NO_WEB_ADDRESS -> PastedServerRefusal.NO_WEB_ADDRESS
}

/** The host of a usable address, shown without its scheme and path; the parser only passes addresses with a host. */
private fun hostOf(url: String): String = checkNotNull(URI(url).host) { "A usable MCP server has no host: $url" }
