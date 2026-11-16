package app.jonaki.tools.mcp

import java.net.URI
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** One server found in pasted text (D-197). */
sealed interface PastedMcpServer {
    val name: String

    /** A server Jonaki can add: a web address and at most one header. */
    data class Usable(
        override val name: String,
        val url: String,
        val headerName: String,
        val headerValue: String,
    ) : PastedMcpServer

    /** A server Jonaki cannot add, and why. */
    data class Refused(override val name: String, val reason: PasteRefusal) : PastedMcpServer
}

enum class PasteRefusal { RUNS_ON_A_COMPUTER, SEVERAL_HEADERS, NO_WEB_ADDRESS }

/** Reads the text a user pastes into Add server (D-197). It never throws: text it cannot read gives no servers. */
object McpConfigPaste {
    /** The servers in [text], in the order written; empty when the text is neither a config nor a web address. */
    fun parse(text: String): List<PastedMcpServer> {
        val trimmed = text.trim()
        // A bare address is checked first: it is not JSON, so the config reading would find nothing in it.
        val bareHost = webHostOf(trimmed)
        if (bareHost != null) {
            return listOf(PastedMcpServer.Usable(nameOfHost(bareHost).take(MAX_SERVER_NAME_LENGTH), trimmed, "", ""))
        }
        val root = configObjectIn(trimmed) ?: return emptyList()
        val servers = mutableListOf<PastedMcpServer>()
        for ((name, entry) in serverEntriesOf(root)) {
            servers += pastedServer(name, entry)
        }
        return servers
    }

    /** The host of an http or https address, or null. A text that is not a URI is simply not an address. */
    private fun webHostOf(url: String): String? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") {
            return null
        }
        return uri.host?.takeIf { host -> host.isNotEmpty() }
    }

    /** A bare address is named by its host without "www." and "mcp.", so mcp.deepwiki.com is listed as deepwiki.com. */
    private fun nameOfHost(host: String): String = host.removePrefix("www.").removePrefix("mcp.")

    /** The JSON object in [text]. Pasted text is often only the inside of an object, so the braces are added when it fails to parse. */
    private fun configObjectIn(text: String): JsonObject? {
        val element = jsonOrNull(text) ?: jsonOrNull("{$text}") ?: return null
        return element as? JsonObject
    }

    private fun jsonOrNull(text: String): JsonElement? = try {
        Json.parseToJsonElement(text)
    } catch (notJson: SerializationException) {
        null
    } catch (notJson: IllegalArgumentException) {
        null
    }

    /** The map under "mcpServers", else under "servers" (VS Code), else the object itself when it is one server. */
    private fun serverEntriesOf(root: JsonObject): Map<String, JsonElement> {
        val servers = (root["mcpServers"] as? JsonObject) ?: (root["servers"] as? JsonObject)
        if (servers != null) {
            return servers
        }
        val isOneServer = root.containsKey("url") || root.containsKey("command")
        if (isOneServer) {
            return mapOf("server" to root)
        }
        return emptyMap()
    }

    private fun pastedServer(name: String, entry: JsonElement): PastedMcpServer {
        val serverName = name.take(MAX_SERVER_NAME_LENGTH)
        val config = entry as? JsonObject ?: return PastedMcpServer.Refused(serverName, PasteRefusal.NO_WEB_ADDRESS)
        val url = stringOf(config["url"])
        if (url != null && webHostOf(url) != null) {
            return usableServer(serverName, url, config)
        }
        // A command means the server runs on a computer; the phone cannot run it (D-004).
        if (config.containsKey("command")) {
            return PastedMcpServer.Refused(serverName, PasteRefusal.RUNS_ON_A_COMPUTER)
        }
        return PastedMcpServer.Refused(serverName, PasteRefusal.NO_WEB_ADDRESS)
    }

    private fun usableServer(name: String, url: String, config: JsonObject): PastedMcpServer {
        val headers = stringHeadersOf(config)
        if (headers.size >= 2) {
            return PastedMcpServer.Refused(name, PasteRefusal.SEVERAL_HEADERS)
        }
        if (headers.isEmpty()) {
            return PastedMcpServer.Usable(name, url, "", "")
        }
        val header = headers.entries.single()
        return PastedMcpServer.Usable(name, url, header.key, header.value)
    }

    /** Only headers whose value is a string count: a server keeps one header, and a number or flag is not one. */
    private fun stringHeadersOf(config: JsonObject): Map<String, String> {
        val headers = config["headers"] as? JsonObject ?: return emptyMap()
        val strings = linkedMapOf<String, String>()
        for ((headerName, value) in headers) {
            val headerValue = stringOf(value)
            if (headerValue != null) {
                strings[headerName] = headerValue
            }
        }
        return strings
    }

    private fun stringOf(element: JsonElement?): String? = (element as? JsonPrimitive)?.takeIf { primitive -> primitive.isString }?.content
}
