package app.jonaki.core.modelcatalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnonRouterModelsTest {
    // Shortened from the catalog of 2026-12-21.
    private val catalog = """{"object":"catalog","models":[
        {"id":"z-ai/glm-5.3-flash","displayName":"GLM 5.3 Flash","features":["streaming","tool-calling","vision","reasoning"],
         "reasoning":{"supported":true,"effortConfigurable":true},"modalities":["text","image","video"],"primaryModality":"text",
         "contextTokens":1048576,"maxOutputTokens":16384,"inputPriceUsdPerMillion":0.173,"outputPriceUsdPerMillion":0.58,
         "cacheReadPriceUsdPerMillion":0.035,"callable":true},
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
    fun leavesOutModelsThatCannotChatOrAreNotServed() {
        assertEquals(listOf("z-ai/glm-5.3-flash"), AnonRouterModels.parse(catalog).map { model -> model.modelId })
    }

    @Test
    fun anotherShapeGivesNoModels() {
        assertEquals(emptyList<ModelInfo>(), AnonRouterModels.parse("""{"error":"no"}"""))
        assertEquals(emptyList<ModelInfo>(), AnonRouterModels.parse("not json"))
    }
}
