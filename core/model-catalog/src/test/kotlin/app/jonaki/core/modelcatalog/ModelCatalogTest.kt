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

class ModelCatalogTest {
    private val recorded = File(System.getProperty("jonaki.testdata"), "openrouter/models-trimmed.json").readText()
    private lateinit var server: MockWebServer
    private lateinit var cacheFolder: File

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

    private fun catalog(nowMillis: Long = 1_000_000L) = ModelCatalog(
        cacheFile = File(cacheFolder, "openrouter-models.json"),
        httpClient = OkHttpClient(),
        openRouterModelsUrl = server.url("/api/v1/models").toString(),
        clock = { nowMillis },
    )

    @Test
    fun parserReadsPricesPerTokenAsPerMillion() {
        val models = OpenRouterModels.parse(recorded)
        val glm = models.first { it.modelId == "z-ai/glm-5.3-flash" }

        assertEquals("openrouter", glm.serviceKey)
        assertEquals("Z.ai: GLM 5.3 Flash", glm.displayName)
        assertEquals(1_048_576, glm.contextWindowTokens)
        assertEquals(0.15, glm.inputUsdPerMillion!!, 1e-9)
        assertEquals(0.50, glm.outputUsdPerMillion!!, 1e-9)
        assertEquals(0.03, glm.cachedInputUsdPerMillion!!, 1e-9)
    }

    @Test
    fun parserReadsImageInputFromInputModalities() {
        val models = OpenRouterModels.parse(recorded)

        assertTrue(models.first { it.modelId == "google/gemini-3.8-flash" }.acceptsImages)
        assertFalse(models.first { it.modelId == "deepseek/deepseek-chat" }.acceptsImages)
        // No architecture block at all: unknown counts as no.
        assertFalse(models.first { it.modelId == "z-ai/glm-5.3-flash" }.acceptsImages)
    }

    @Test
    fun builtInGeminiTakesImagesAndDeepSeekDoesNot() {
        assertTrue(BuiltInModels.all.first { it.modelId == "gemini-3.8-flash" }.acceptsImages)
        assertFalse(BuiltInModels.all.first { it.modelId == "deepseek-flash" }.acceptsImages)
    }

    @Test
    fun parserTreatsNegativeOrMissingPricesAsUnknown() {
        val models = OpenRouterModels.parse(recorded)

        assertNull(models.first { it.modelId == "openrouter/auto-beta" }.inputUsdPerMillion)
        assertNull(models.first { it.modelId == "deepseek/deepseek-chat" }.cachedInputUsdPerMillion)
    }

    @Test
    fun refreshDownloadsOnceAndThenUsesTheCacheForADay() = runBlocking {
        server.enqueue(MockResponse().setBody(recorded))
        val first = catalog(nowMillis = 1_000_000L)
        first.refreshIfStale()
        val sameDay = catalog(nowMillis = 1_000_000L + 23 * 3_600_000L)
        sameDay.refreshIfStale()

        assertEquals(1, server.requestCount)
        assertEquals(0.15, sameDay.find("openrouter", "z-ai/glm-5.3-flash")!!.inputUsdPerMillion!!, 1e-9)
    }

    @Test
    fun refreshDownloadsAgainAfterADay() = runBlocking {
        server.enqueue(MockResponse().setBody(recorded))
        server.enqueue(MockResponse().setBody(recorded))
        catalog(nowMillis = 1_000_000L).refreshIfStale()

        catalog(nowMillis = 1_000_000L + 25 * 3_600_000L).refreshIfStale()

        assertEquals(2, server.requestCount)
    }

    @Test
    fun aFailedDownloadKeepsTheOldCacheAndDoesNotThrow() = runBlocking {
        server.enqueue(MockResponse().setBody(recorded))
        server.enqueue(MockResponse().setResponseCode(503))
        catalog(nowMillis = 1_000_000L).refreshIfStale()
        val later = catalog(nowMillis = 1_000_000L + 25 * 3_600_000L)

        later.refreshIfStale()

        assertTrue(later.models("openrouter").isNotEmpty())
    }

    @Test
    fun otherServicesComeFromTheBuiltInList() {
        val gemini = catalog().find("gemini", "gemini-3.8-flash")

        assertEquals(1_048_576, gemini!!.contextWindowTokens)
        assertTrue(gemini.isEstimate)
    }

    @Test
    fun searchMatchesIdOrNameIgnoringCase() = runBlocking {
        server.enqueue(MockResponse().setBody(recorded))
        val catalog = catalog()
        catalog.refreshIfStale()

        val found = catalog.search("openrouter", "SONNET")

        assertEquals(listOf("anthropic/claude-sonnet-5.5"), found.map { it.modelId })
    }

    private val withBatchModels = """
        {"data": [
          {"id": "anthropic/claude-haiku-5.5", "name": "Claude Haiku 5.5", "context_length": 200000,
           "pricing": {"prompt": "0.000001", "completion": "0.000005"}},
          {"id": "anthropic/claude-haiku-5.5:batch", "name": "Claude Haiku 5.5 (batch)", "context_length": 200000,
           "pricing": {"prompt": "0.0000005", "completion": "0.0000025"}},
          {"id": "meta/llama-4:free", "name": "Llama 4 (free)", "context_length": 128000,
           "pricing": {"prompt": "0", "completion": "0"}}
        ]}
    """.trimIndent()

    @Test
    fun parserLeavesOutModelsThatOnlyWorkThroughTheBatchApi() {
        val ids = OpenRouterModels.parse(withBatchModels).map { it.modelId }

        assertEquals(listOf("anthropic/claude-haiku-5.5", "meta/llama-4:free"), ids)
    }

    @Test
    fun theBatchRuleKnowsOnlyOpenRouterKeysEndingInBatch() {
        assertTrue(BatchModels.isBatchKey("openrouter:anthropic/claude-haiku-5.5:batch"))
        assertFalse(BatchModels.isBatchKey("openrouter:anthropic/claude-haiku-5.5"))
        assertFalse(BatchModels.isBatchKey("openrouter:meta/llama-4:free"))
        // An Ollama tag may end in anything; only OpenRouter's :batch is the Batch API.
        assertFalse(BatchModels.isBatchKey("ollama-local:qwen3:batch"))
    }

    @Test
    fun theCatalogOffersNoBatchModelAfterADownload() = runBlocking {
        server.enqueue(MockResponse().setBody(withBatchModels))
        val catalog = catalog()
        catalog.refreshIfStale()

        assertEquals(2, catalog.models("openrouter").size)
        assertNull(catalog.find("openrouter:anthropic/claude-haiku-5.5:batch"))
        assertTrue(catalog.search("openrouter", "haiku").none { BatchModels.isBatchKey(it.key) })
    }

    @Test
    fun everyPlanModelNamesItsOutputLimit() {
        val planModels = BuiltInModels.all.filter { model -> model.serviceKey == "claude" || model.serviceKey == "chatgpt" }

        assertTrue(planModels.isNotEmpty())
        assertTrue(planModels.all { model -> model.maxOutputTokens != null })
        assertEquals(128_000, BuiltInModels.all.first { model -> model.key == "claude:claude-sonnet-5-5" }.maxOutputTokens)
    }
}
