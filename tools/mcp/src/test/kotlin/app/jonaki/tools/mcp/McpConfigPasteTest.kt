package app.jonaki.tools.mcp

import org.junit.Assert.assertEquals
import org.junit.Test

class McpConfigPasteTest {
    @Test
    fun aBareWebAddressBecomesOneServerNamedByItsHost() {
        assertEquals(
            listOf(PastedMcpServer.Usable("deepwiki.com", "https://mcp.deepwiki.com/mcp", "", "")),
            McpConfigPaste.parse("https://mcp.deepwiki.com/mcp"),
        )
    }

    @Test
    fun aBareWebAddressIsTrimmedBeforeItIsRead() {
        assertEquals(
            listOf(PastedMcpServer.Usable("context7.com", "https://mcp.context7.com/mcp", "", "")),
            McpConfigPaste.parse("  \n https://mcp.context7.com/mcp \n"),
        )
    }

    @Test
    fun aFullConfigKeepsItsOrderAndRefusesAServerThatRunsACommand() {
        val text = """
            {"mcpServers": {
              "deepwiki": {"url": "https://mcp.deepwiki.com/mcp", "headers": {"Authorization": "Bearer x"}},
              "local": {"command": "npx", "args": ["-y", "some-server"]}
            }}
        """.trimIndent()
        assertEquals(
            listOf(
                PastedMcpServer.Usable("deepwiki", "https://mcp.deepwiki.com/mcp", "Authorization", "Bearer x"),
                PastedMcpServer.Refused("local", PasteRefusal.RUNS_ON_A_COMPUTER),
            ),
            McpConfigPaste.parse(text),
        )
    }

    @Test
    fun theServersKeyIsReadWhenThereIsNoMcpServersKey() {
        val text = """{"servers": {"exa": {"url": "https://mcp.exa.ai/mcp"}}}"""
        assertEquals(
            listOf(PastedMcpServer.Usable("exa", "https://mcp.exa.ai/mcp", "", "")),
            McpConfigPaste.parse(text),
        )
    }

    @Test
    fun theInnerPartWithoutOuterBracesIsParsed() {
        val text = """"mcpServers": {"exa": {"url": "https://mcp.exa.ai/mcp"}}"""
        assertEquals(
            listOf(PastedMcpServer.Usable("exa", "https://mcp.exa.ai/mcp", "", "")),
            McpConfigPaste.parse(text),
        )
    }

    @Test
    fun aSingleBareServerObjectIsOneServerNamedServer() {
        val text = """{"url": "https://mcp.exa.ai/mcp", "headers": {"X-Key": "k"}}"""
        assertEquals(
            listOf(PastedMcpServer.Usable("server", "https://mcp.exa.ai/mcp", "X-Key", "k")),
            McpConfigPaste.parse(text),
        )
    }

    @Test
    fun aSingleBareObjectWithACommandIsRefused() {
        assertEquals(
            listOf(PastedMcpServer.Refused("server", PasteRefusal.RUNS_ON_A_COMPUTER)),
            McpConfigPaste.parse("""{"command": "npx"}"""),
        )
    }

    @Test
    fun twoHeadersAreRefused() {
        val text = """{"mcpServers": {"x": {"url": "https://x.io/mcp", "headers": {"A": "1", "B": "2"}}}}"""
        assertEquals(
            listOf(PastedMcpServer.Refused("x", PasteRefusal.SEVERAL_HEADERS)),
            McpConfigPaste.parse(text),
        )
    }

    @Test
    fun anFtpAddressIsRefusedAsNoWebAddress() {
        val text = """{"mcpServers": {"files": {"url": "ftp://files.example.com/mcp"}}}"""
        assertEquals(
            listOf(PastedMcpServer.Refused("files", PasteRefusal.NO_WEB_ADDRESS)),
            McpConfigPaste.parse(text),
        )
    }

    @Test
    fun anEntryWithNeitherUrlNorCommandIsRefusedAsNoWebAddress() {
        val text = """{"mcpServers": {"empty": {"headers": {"A": "b"}}}}"""
        assertEquals(
            listOf(PastedMcpServer.Refused("empty", PasteRefusal.NO_WEB_ADDRESS)),
            McpConfigPaste.parse(text),
        )
    }

    @Test
    fun nonStringHeaderValuesAreIgnored() {
        val text = """{"mcpServers": {"x": {"url": "https://x.io/mcp", "headers": {"Authorization": "Bearer x", "Retry": 3}}}}"""
        assertEquals(
            listOf(PastedMcpServer.Usable("x", "https://x.io/mcp", "Authorization", "Bearer x")),
            McpConfigPaste.parse(text),
        )
    }

    @Test
    fun aNameLongerThanFortyCharactersIsCutToFortyCharacters() {
        val longName = "a".repeat(60)
        val text = """{"mcpServers": {"$longName": {"url": "https://x.io/mcp"}}}"""
        assertEquals(
            listOf(PastedMcpServer.Usable("a".repeat(40), "https://x.io/mcp", "", "")),
            McpConfigPaste.parse(text),
        )
    }

    @Test
    fun garbageAndEmptyTextGiveAnEmptyList() {
        assertEquals(emptyList<PastedMcpServer>(), McpConfigPaste.parse("hello there"))
        assertEquals(emptyList<PastedMcpServer>(), McpConfigPaste.parse(""))
        assertEquals(emptyList<PastedMcpServer>(), McpConfigPaste.parse("   "))
    }

    @Test
    fun aJsonArrayGivesAnEmptyList() {
        assertEquals(emptyList<PastedMcpServer>(), McpConfigPaste.parse("""[{"url": "https://mcp.exa.ai/mcp"}]"""))
    }
}
