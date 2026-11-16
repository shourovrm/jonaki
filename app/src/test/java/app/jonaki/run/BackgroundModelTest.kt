package app.jonaki.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BackgroundModelTest {
    /** Input plus output price per million tokens. */
    private val prices = mapOf(
        "openrouter:z-ai/glm-5.3" to 0.6 + 2.2,
        "deepseek:deepseek-chat" to 0.27 + 1.1,
        "gemini:gemini-3.8-flash" to 0.3 + 2.5,
    )

    private fun choose(
        scoped: List<String>,
        servicesWithKey: Set<String> = setOf("openrouter", "deepseek", "gemini"),
        threadModel: String? = "openrouter:z-ai/glm-5.3",
        chosen: String? = null,
    ) = BackgroundModel.choose(
        scopedModelKeys = scoped,
        hasKey = { modelKey -> modelKey.substringBefore(':') in servicesWithKey },
        pricePerMillion = { modelKey -> prices[modelKey] },
        threadModelKey = threadModel,
        chosenModelKey = chosen,
    )

    @Test
    fun picksTheCheapestScopedModelByInputPlusOutputPrice() {
        assertEquals("deepseek:deepseek-chat", choose(prices.keys.toList()))
    }

    @Test
    fun skipsModelsWhoseServiceHasNoKey() {
        assertEquals("gemini:gemini-3.8-flash", choose(prices.keys.toList(), servicesWithKey = setOf("openrouter", "gemini")))
    }

    @Test
    fun skipsModelsWithoutAKnownPrice() {
        assertEquals("openrouter:z-ai/glm-5.3", choose(listOf("ollama-local:qwen3", "openrouter:z-ai/glm-5.3")))
    }

    @Test
    fun fallsBackToTheThreadModelWhenNoScopedModelQualifies() {
        assertEquals("ollama-local:qwen3", choose(listOf("ollama-local:qwen3"), threadModel = "ollama-local:qwen3"))
    }

    @Test
    fun noModelAtAllGivesNull() {
        assertNull(choose(emptyList(), threadModel = null))
    }

    @Test
    fun equalPricesKeepTheScopedOrder() {
        val samePrice = mapOf("a:one" to 1.0, "b:two" to 1.0)
        val chosen = BackgroundModel.choose(
            scopedModelKeys = listOf("b:two", "a:one"),
            hasKey = { true },
            pricePerMillion = { samePrice[it] },
            threadModelKey = null,
        )
        assertEquals("b:two", chosen)
    }

    @Test
    fun neverPicksABatchModelEvenWhenItIsTheCheapest() {
        val cheapBatch = "openrouter:anthropic/claude-haiku-5.5:batch"
        val chosen = BackgroundModel.choose(
            scopedModelKeys = listOf(cheapBatch, "deepseek:deepseek-chat"),
            hasKey = { true },
            pricePerMillion = { modelKey -> if (modelKey == cheapBatch) 0.1 else 1.37 },
            threadModelKey = null,
        )

        assertEquals("deepseek:deepseek-chat", chosen)
    }

    @Test
    fun aChosenModelIsUsedInsteadOfTheCheapest() {
        assertEquals("gemini:gemini-3.8-flash", choose(prices.keys.toList(), chosen = "gemini:gemini-3.8-flash"))
    }

    @Test
    fun aChosenModelNeedsNoKnownPrice() {
        val chosen = BackgroundModel.choose(
            scopedModelKeys = listOf("deepseek:deepseek-chat", "ollama-local:qwen3"),
            hasKey = { true },
            pricePerMillion = { modelKey -> prices[modelKey] },
            threadModelKey = null,
            chosenModelKey = "ollama-local:qwen3",
        )

        assertEquals("ollama-local:qwen3", chosen)
    }

    @Test
    fun aChosenModelWithoutASavedKeyFallsBackToTheCheapest() {
        assertEquals(
            "deepseek:deepseek-chat",
            choose(prices.keys.toList(), servicesWithKey = setOf("openrouter", "deepseek"), chosen = "gemini:gemini-3.8-flash"),
        )
    }

    @Test
    fun aChosenModelNoLongerInTheUsersListFallsBackToTheCheapest() {
        assertEquals("deepseek:deepseek-chat", choose(prices.keys.toList(), chosen = "openrouter:removed-model"))
    }

    @Test
    fun aChosenBatchModelFallsBackToTheCheapest() {
        val batch = "openrouter:anthropic/claude-haiku-5.5:batch"
        assertEquals("deepseek:deepseek-chat", choose(prices.keys.toList() + batch, chosen = batch))
    }

    @Test
    fun aFailureOfAnyKindOnTheBackgroundModelIsRetriedOnTheThreadsModel() {
        val rateLimited = BackgroundAnswer.Failed("OpenRouter answered HTTP 429: Rate limit exceeded")
        assertEquals(
            "openrouter:z-ai/glm-5.3",
            BackgroundModel.fallbackModelKey(rateLimited, modelKey = "deepseek:deepseek-chat", threadModelKey = "openrouter:z-ai/glm-5.3"),
        )
    }

    @Test
    fun aTimeoutOnTheBackgroundModelIsRetriedOnTheThreadsModel() {
        val timedOut = BackgroundAnswer.Failed("deepseek:deepseek-chat gave no answer within 60 s")
        assertEquals(
            "openrouter:z-ai/glm-5.3",
            BackgroundModel.fallbackModelKey(timedOut, modelKey = "deepseek:deepseek-chat", threadModelKey = "openrouter:z-ai/glm-5.3"),
        )
    }

    @Test
    fun aFailureOnTheThreadsOwnModelIsNotRetried() {
        val rateLimited = BackgroundAnswer.Failed("OpenRouter answered HTTP 429: Rate limit exceeded")
        assertNull(BackgroundModel.fallbackModelKey(rateLimited, modelKey = "openrouter:z-ai/glm-5.3", threadModelKey = "openrouter:z-ai/glm-5.3"))
    }

    @Test
    fun aSuccessIsNotRetried() {
        val answered = BackgroundAnswer.Success("Summary", modelKey = "deepseek:deepseek-chat")
        assertNull(BackgroundModel.fallbackModelKey(answered, modelKey = "deepseek:deepseek-chat", threadModelKey = "openrouter:z-ai/glm-5.3"))
    }

    @Test
    fun aFailureWithoutAThreadModelIsNotRetried() {
        val rateLimited = BackgroundAnswer.Failed("OpenRouter answered HTTP 429: Rate limit exceeded")
        assertNull(BackgroundModel.fallbackModelKey(rateLimited, modelKey = "deepseek:deepseek-chat", threadModelKey = null))
    }
}
