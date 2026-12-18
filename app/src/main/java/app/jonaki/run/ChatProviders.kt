package app.jonaki.run

import app.jonaki.core.providerapi.ChatProvider
import app.jonaki.providers.anthropic.AnthropicProvider
import app.jonaki.providers.chatgptplan.ChatGptPlanProvider
import app.jonaki.providers.gemini.GeminiProvider
import app.jonaki.providers.openaicompatible.OpenAiCompatibleProvider
import app.jonaki.providers.openaicompatible.OpenRouterRoute
import app.jonaki.providers.openaicompatible.ProviderPreset
import app.jonaki.providers.openaicompatible.ProviderPresets
import app.jonaki.settings.AnthropicTokens
import app.jonaki.settings.ChatGptTokens
import app.jonaki.settings.ChatService
import okhttp3.OkHttpClient

/** Builds the provider module that speaks each chat service's wire format (D-010). */
object ChatProviders {
    /**
     * [apiKey] is null only for a service without a key (Ollama on the user's
     * network, local models). [route] and [onRoutingFallback] apply to
     * OpenRouter only (D-030). Local models share [localRuntime]'s one
     * provider, which keeps one model loaded (D-133). ChatGPT and Claude need
     * [chatGptTokens] and [claudeTokens] instead of a key (D-201, D-202).
     */
    fun create(
        service: ChatService,
        apiKey: String?,
        httpClient: OkHttpClient,
        route: OpenRouterRoute,
        onRoutingFallback: () -> Unit,
        localRuntime: LocalModelRuntime,
        deviceId: String? = null,
        chatGptTokens: ChatGptTokens? = null,
        claudeTokens: AnthropicTokens? = null,
    ): ChatProvider {
        if (service == ChatService.LOCAL) {
            return localRuntime.provider
        }
        if (service == ChatService.GEMINI) {
            return GeminiProvider(apiKey.orEmpty(), httpClient)
        }
        if (service == ChatService.CHATGPT) {
            val tokens = requireNotNull(chatGptTokens) { "ChatGPT needs its token source" }
            return ChatGptPlanProvider(tokens::accessToken, httpClient)
        }
        if (service == ChatService.CLAUDE) {
            val tokens = requireNotNull(claudeTokens) { "Claude needs its token source" }
            return AnthropicProvider(tokens::accessToken, httpClient)
        }
        val preset = presetFor(service)
        // Jonaki Free counts its daily calls per phone, so it needs the device id.
        val extraHeaders = if (service == ChatService.JONAKI_FREE && deviceId != null) {
            mapOf("X-Jonaki-Device" to deviceId)
        } else {
            emptyMap()
        }
        return OpenAiCompatibleProvider(
            preset = preset,
            apiKey = apiKey,
            httpClient = httpClient,
            openRouterRoute = route,
            onRoutingFallback = onRoutingFallback,
            extraHeaders = extraHeaders,
        )
    }

    /** The model a version 0.1.0 install used when its model field was blank. */
    fun defaultModel(service: ChatService): String {
        if (service == ChatService.GEMINI) {
            return GeminiProvider.DEFAULT_MODEL
        }
        if (service == ChatService.CHATGPT) {
            return ChatGptPlanProvider.DEFAULT_MODEL
        }
        if (service == ChatService.CLAUDE) {
            return AnthropicProvider.DEFAULT_MODEL
        }
        return presetFor(service).defaultModel
    }

    /** Null for Gemini, ChatGPT and Claude, which have their own provider modules. */
    fun presetOrNull(service: ChatService): ProviderPreset? =
        ProviderPresets.all.firstOrNull { preset -> preset.key == service.key }

    private fun presetFor(service: ChatService): ProviderPreset =
        ProviderPresets.all.first { preset -> preset.key == service.key }
}
