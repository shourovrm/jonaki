package app.jonaki.core.modelcatalog

import app.jonaki.core.providerapi.Usage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnonRouterModelsTest {
    // Shortened from the catalog of 2026-12-21.
    private val catalog = """{"object":"catalog","models":[
        {"id":"z-ai/glm-5.3-flash","displayName":"GLM 5.3 Flash","features":["streaming","tool-calling","vision","reasoning"],
         "reasoning":{"supported":true,"effortConfigurable":true},"modalities":["text","image","video"],"primaryModality":"text",
         "contextTokens":1048576,"maxOutputTokens":16384,"inputPriceUsdPerMillion":0.173,"outputPriceUsdPerMillion":0.58,
         "cacheReadPriceUsdPerMillion":0.035,"callable":true,"provider":"deepinfra","providerName":"DeepInfra","privacyLevel":"private",
         "additionalProviderRoutes":[
            {"provider":"munito","providerName":"Munito","privacyLevel":"anonymous","callable":true,"features":["streaming","tool-calling"],
             "inputPriceUsdPerMillion":0.051,"outputPriceUsdPerMillion":0.2},
            {"provider":"sail","privacyLevel":"private","callable":true,"features":["streaming"]},
            {"provider":"near-ai","privacyLevel":"e2ee","callable":true,"features":["streaming","tool-calling"]},
            {"provider":"venice","privacyLevel":"private","callable":false,"features":["streaming","tool-calling"]}]},
        {"id":"openai/gpt-6.3-astra","features":["streaming"],"primaryModality":"text","callable":false},
        {"id":"some/image-model","features":[],"primaryModality":"image","callable":true}
    ]}"""

    @Test
    fun readsThePriceContextWindowAndAbilities() {
        val model = AnonRouterModels.parse(catalog).first()

        assertEquals("GLM 5.3 Flash", model.displayName)
        assertEquals(1_048_576, model.contextWindowTokens)
        assertEquals(16_384, model.maxOutputTokens)
        assertEquals(0.173, model.inputUsdPerMillion!!, 1e-9)
        assertEquals(0.58, model.outputUsdPerMillion!!, 1e-9)
        assertEquals(0.035, model.cachedInputUsdPerMillion!!, 1e-9)
        assertTrue(model.acceptsImages && model.supportsThinkingLevel)
    }

    @Test
    fun listsTheProvidersThatCanServeAChatCheapestFirst() {
        val providers = AnonRouterModels.parse(catalog).first().providers

        assertEquals(listOf("munito", "deepinfra"), providers.map { provider -> provider.tag })
        assertEquals(listOf(null, ProviderPrivacy.PRIVATE), providers.map { provider -> provider.privacy })
    }

    @Test
    fun aCallCostsWhatTheProviderThatAnsweredAsks() {
        val model = AnonRouterModels.parse(catalog).first()
        val usage = Usage(inputTokens = 1_000_000, outputTokens = 1_000_000, cachedInputTokens = 500_000)

        assertEquals(0.251, CostCalculator.costUsd(usage.copy(servedBy = "munito"), model)!!, 1e-9)
        assertEquals(0.0865 + 0.0175 + 0.58, CostCalculator.costUsd(usage.copy(servedBy = "unknown"), model)!!, 1e-9)
    }

    @Test
    fun leavesOutModelsThatCannotChatOrAreNotServed() {
        assertEquals(listOf("z-ai/glm-5.3-flash"), AnonRouterModels.parse(catalog).map { model -> model.modelId })
    }

    @Test
    fun anotherShapeGivesNoModels() {
        assertEquals(emptyList<ModelInfo>(), AnonRouterModels.parse("""{"error":"no"}"""))
        assertEquals(emptyList<ModelInfo>(), AnonRouterModels.parse("not json"))
    }
}
