package app.jonaki.core.modelcatalog

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ServiceModelListTest {
    private lateinit var server: MockWebServer
    private lateinit var cacheFolder: File

    private val openAiList = """{"object":"list","data":[
        {"id":"gpt-6-luna","object":"model","owned_by":"openai"},
        {"id":"gpt-brand-new","object":"model","owned_by":"openai"},
        {"id":"text-embedding-3-small","object":"model","owned_by":"openai"},
        {"id":"tts-1-hd","object":"model","owned_by":"openai"},
        {"id":"whisper-1","object":"model","owned_by":"openai"},
        {"id":"gpt-image-2","object":"model","owned_by":"openai"},
        {"id":"omni-moderation-latest","object":"model","owned_by":"openai"}
    ]}"""

    @Before
    fun start() {
        server = MockWebServer()
        server.start()
        cacheFolder = Files.createTempDirectory("catalog").toFile()
    }

    @After
    fun stop() {
        server.shutdown()
        cacheFolder.deleteRecursively()
    }

    private fun catalog() = ModelCatalog(
        cacheFile = File(cacheFolder, "openrouter-models.json"),
        httpClient = OkHttpClient(),
        openRouterModelsUrl = server.url("/unused").toString(),
        clock = { 1_000_000L },
    )

    @Test
    fun parserKeepsChatModelsAndDropsEmbeddingsSpeechImagesAndModeration() {
        assertEquals(listOf("gpt-6-luna", "gpt-brand-new"), ServiceModelList.parse("openai", openAiList).map { model -> model.modelId })
    }

    @Test
    fun aListWithDetailsGivesTheContextWindowAbilitiesAndPrices() {
        // Shortened from NanoGPT's answer of 2026-12-21.
        val nanoGptList = """{"data":[{"id":"z-ai/glm-5.3-flash","name":"GLM 5.3 Flash","context_length":1048576,"max_output_tokens":131072,
            "capabilities":{"vision":true,"reasoning":true},
            "pricing":{"prompt":0.1,"completion":0.3,"cacheReadInputPer1kTokens":2.5e-05,"unit":"per_million_tokens"}}]}"""

        val model = ServiceModelList.parse("nanogpt", nanoGptList).single()

        assertEquals("GLM 5.3 Flash", model.displayName)
        assertEquals(1_048_576, model.contextWindowTokens)
        assertEquals(131_072, model.maxOutputTokens)
        assertTrue(model.acceptsImages && model.supportsThinkingLevel)
        assertEquals(0.1, model.inputUsdPerMillion!!, 1e-9)
        assertEquals(0.3, model.outputUsdPerMillion!!, 1e-9)
        assertEquals(0.025, model.cachedInputUsdPerMillion!!, 1e-9)
    }

    @Test
    fun anthropicsListGivesTheDisplayName() {
        val claudeList = """{"data":[{"type":"model","id":"claude-brand-new","display_name":"Claude Brand New","created_at":"2026-12-20T00:00:00Z"}],
            "has_more":false}"""

        assertEquals("Claude Brand New", ServiceModelList.parse("claude", claudeList).single().displayName)
    }

    @Test
    fun extraHeadersAreSentWithTheToken() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"data":[{"id":"claude-brand-new"}]}"""))
        val catalog = catalog()

        catalog.refreshServiceModels("claude", server.url("/v1/models").toString(), "token", mapOf("anthropic-version" to "2023-06-01"))

        val request = server.takeRequest()
        assertEquals("Bearer token", request.getHeader("Authorization"))
        assertEquals("2023-06-01", request.getHeader("anthropic-version"))
        assertTrue(catalog.models("claude").any { model -> model.modelId == "claude-brand-new" })
    }

    @Test
    fun claudesListIsShownNewestFirstWithoutDatedCopies() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"data":[{"id":"claude-opus-9"},{"id":"claude-opus-5-5"},{"id":"claude-opus-4-5"},{"id":"claude-opus-4-5-20251101"}]}""",
            ),
        )
        val catalog = catalog()

        catalog.refreshServiceModels("claude", server.url("/v1/models").toString(), "token")

        val ids = catalog.models("claude").map { model -> model.modelId }
        assertEquals(listOf("claude-opus-9", "claude-opus-5-5", "claude-opus-4-5"), ids.take(3))
        assertFalse("claude-opus-4-5-20251101" in ids)
        assertTrue("claude-haiku-4-5" in ids)
        assertEquals(128_000, catalog.find("claude", "claude-opus-5-5")!!.maxOutputTokens)
    }

    @Test
    fun parserReturnsNothingForABodyThatIsNotAList() {
        assertEquals(emptyList<ModelInfo>(), ServiceModelList.parse("openai", """{"error":"no"}"""))
        assertEquals(emptyList<ModelInfo>(), ServiceModelList.parse("openai", "not json"))
    }

    @Test
    fun listedModelsJoinTheBuiltInRowsWhichKeepTheirPrices() = runBlocking {
        server.enqueue(MockResponse().setBody(openAiList))
        val catalog = catalog()

        catalog.refreshServiceModels("openai", server.url("/v1/models").toString(), apiKey = "sk-test")

        val request = server.takeRequest()
        assertEquals("/v1/models", request.path)
        assertEquals("Bearer sk-test", request.getHeader("Authorization"))
        val luna = catalog.find("openai", "gpt-6-luna")!!
        assertEquals(0.10, luna.inputUsdPerMillion!!, 1e-9)
        val newModel = catalog.find("openai", "gpt-brand-new")!!
        assertNull(newModel.inputUsdPerMillion)
        assertEquals("gpt-brand-new", newModel.displayName)
        assertFalse(catalog.models("openai").any { model -> model.modelId == "whisper-1" })
    }

    @Test
    fun aServiceWithoutKeySendsNoAuthorization() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"data":[{"id":"llama3.2:latest"}]}"""))
        val catalog = catalog()

        catalog.refreshServiceModels("ollama-local", server.url("/v1/models").toString(), apiKey = null)

        assertNull(server.takeRequest().getHeader("Authorization"))
        assertTrue(catalog.models("ollama-local").any { model -> model.modelId == "llama3.2:latest" })
    }

    @Test
    fun theListSurvivesARestartThroughItsCacheFile() = runBlocking {
        server.enqueue(MockResponse().setBody(openAiList))
        catalog().refreshServiceModels("openai", server.url("/v1/models").toString(), apiKey = "sk-test")

        val restarted = catalog()

        assertTrue(restarted.models("openai").any { model -> model.modelId == "gpt-brand-new" })
    }

    @Test
    fun aFailedListKeepsTheLastOne() = runBlocking {
        server.enqueue(MockResponse().setBody(openAiList))
        server.enqueue(MockResponse().setResponseCode(401))
        val catalog = catalog()
        catalog.refreshServiceModels("openai", server.url("/v1/models").toString(), apiKey = "sk-test")

        catalog.refreshServiceModels("openai", server.url("/v1/models").toString(), apiKey = "sk-wrong")

        assertTrue(catalog.models("openai").any { model -> model.modelId == "gpt-brand-new" })
    }

    @Test
    fun newServicesHaveBuiltInRowsWithTheirOwnPrices() {
        val catalog = catalog()
        val minimax = catalog.find("minimax", "MiniMax-M3")!!
        val qwen = catalog.find("qwen", "qwen3.7-plus")!!

        assertEquals(0.30, minimax.inputUsdPerMillion!!, 1e-9)
        assertEquals(1.20, minimax.outputUsdPerMillion!!, 1e-9)
        assertEquals(0.06, minimax.cachedInputUsdPerMillion!!, 1e-9)
        assertFalse(minimax.isEstimate)
        assertEquals(0.40, qwen.inputUsdPerMillion!!, 1e-9)
        assertEquals(1.60, qwen.outputUsdPerMillion!!, 1e-9)
    }
}
