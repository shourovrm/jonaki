package app.jonaki.ui

import app.jonaki.feature.settings.PastedServerRefusal
import app.jonaki.feature.settings.PastedServerUi
import app.jonaki.tools.mcp.PasteRefusal
import app.jonaki.tools.mcp.PastedMcpServer
import org.junit.Assert.assertEquals
import org.junit.Test

class PastedMcpServersTest {
    @Test
    fun aUsableServerKeepsItsAddressAndHeaderAndShowsItsHostWithoutScheme() {
        val parsed = listOf(
            PastedMcpServer.Usable("linear", "https://mcp.linear.app/mcp", "Authorization", "Bearer lin_x"),
        )

        val shown = pastedServersFor(parsed, savedNames = emptyList())

        assertEquals(
            listOf(PastedServerUi("linear", "https://mcp.linear.app/mcp", "mcp.linear.app", "Authorization", "Bearer lin_x", null)),
            shown,
        )
    }

    @Test
    fun aUsableServerWithoutAHeaderHasNoHeader() {
        val parsed = listOf(PastedMcpServer.Usable("deepwiki", "https://mcp.deepwiki.com/mcp", "", ""))

        val shown = pastedServersFor(parsed, savedNames = emptyList())

        assertEquals(null, shown.single().refusal)
        assertEquals("", shown.single().headerName)
    }

    @Test
    fun eachRefusalMapsToItsRefusal() {
        val parsed = listOf(
            PastedMcpServer.Refused("filesystem", PasteRefusal.RUNS_ON_A_COMPUTER),
            PastedMcpServer.Refused("crowded", PasteRefusal.SEVERAL_HEADERS),
            PastedMcpServer.Refused("bare", PasteRefusal.NO_WEB_ADDRESS),
        )

        val refusals = pastedServersFor(parsed, savedNames = emptyList()).map { server -> server.refusal }

        assertEquals(
            listOf(
                PastedServerRefusal.RUNS_ON_A_COMPUTER,
                PastedServerRefusal.SEVERAL_HEADERS,
                PastedServerRefusal.NO_WEB_ADDRESS,
            ),
            refusals,
        )
    }

    @Test
    fun aNameOfASavedServerIsTakenWhateverTheCase() {
        val parsed = listOf(PastedMcpServer.Usable("deepwiki", "https://mcp.deepwiki.com/mcp", "", ""))

        val shown = pastedServersFor(parsed, savedNames = listOf("DeepWiki"))

        assertEquals(PastedServerRefusal.NAME_TAKEN, shown.single().refusal)
        assertEquals("deepwiki", shown.single().name)
    }

    @Test
    fun aNameUsedByAnEarlierServerOfTheSamePasteIsTaken() {
        val parsed = listOf(
            PastedMcpServer.Usable("linear", "https://mcp.linear.app/mcp", "", ""),
            PastedMcpServer.Usable("Linear", "https://other.example.com/mcp", "", ""),
        )

        val refusals = pastedServersFor(parsed, savedNames = emptyList()).map { server -> server.refusal }

        assertEquals(listOf(null, PastedServerRefusal.NAME_TAKEN), refusals)
    }

    @Test
    fun aRefusedEarlierServerDoesNotTakeItsName() {
        val parsed = listOf(
            PastedMcpServer.Refused("linear", PasteRefusal.RUNS_ON_A_COMPUTER),
            PastedMcpServer.Usable("linear", "https://mcp.linear.app/mcp", "", ""),
        )

        val refusals = pastedServersFor(parsed, savedNames = emptyList()).map { server -> server.refusal }

        assertEquals(listOf(PastedServerRefusal.RUNS_ON_A_COMPUTER, null), refusals)
    }
}
