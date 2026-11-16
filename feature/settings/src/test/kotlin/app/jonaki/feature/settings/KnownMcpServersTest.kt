package app.jonaki.feature.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KnownMcpServersTest {
    @Test
    fun everyKnownAddressIsAWebAddressTheFormAccepts() {
        for (server in KnownMcpServers) {
            assertTrue(server.url, McpServerForm.isWebAddress(server.url))
        }
    }

    @Test
    fun everyKnownNameIsUniqueAndFitsTheNameLimit() {
        val names = KnownMcpServers.map { server -> server.name }
        assertEquals(names.size, names.toSet().size)
        for (name in names) {
            assertTrue(name, name.length <= MAX_NAME_LENGTH)
        }
    }

    @Test
    fun onlyGitHubHasAHeader() {
        val withHeader = KnownMcpServers.filter { server -> server.headerName.isNotEmpty() }.map { server -> server.name }
        assertEquals(listOf("GitHub"), withHeader)
    }
}
