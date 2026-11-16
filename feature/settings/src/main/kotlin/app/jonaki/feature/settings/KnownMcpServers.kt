package app.jonaki.feature.settings

import androidx.annotation.StringRes

/** A remote MCP server offered in "Add server"; each address answered an MCP initialize call on 2026-11-17 (D-197). */
data class KnownMcpServer(
    val name: String,
    val url: String,
    @StringRes val what: Int,
    /** Empty for a server that needs no key. */
    val headerName: String = "",
    /** What the header value starts with, before the user's token; empty for a server that needs no key. */
    val headerValuePrefix: String = "",
)

val KnownMcpServers: List<KnownMcpServer> = listOf(
    KnownMcpServer("DeepWiki", "https://mcp.deepwiki.com/mcp", R.string.settings_mcp_known_deepwiki),
    KnownMcpServer("Context7", "https://mcp.context7.com/mcp", R.string.settings_mcp_known_context7),
    KnownMcpServer("Exa", "https://mcp.exa.ai/mcp", R.string.settings_mcp_known_exa),
    KnownMcpServer("Hugging Face", "https://huggingface.co/mcp", R.string.settings_mcp_known_huggingface),
    KnownMcpServer("Cloudflare Docs", "https://docs.mcp.cloudflare.com/mcp", R.string.settings_mcp_known_cloudflare_docs),
    KnownMcpServer(
        name = "GitHub",
        url = "https://api.githubcopilot.com/mcp/",
        what = R.string.settings_mcp_known_github,
        headerName = "Authorization",
        headerValuePrefix = "Bearer ",
    ),
)
