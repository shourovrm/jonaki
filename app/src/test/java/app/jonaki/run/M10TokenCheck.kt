package app.jonaki.run

import app.jonaki.ToolRegistry
import app.jonaki.ToolServices
import app.jonaki.core.agent.AgentEvent
import app.jonaki.core.agent.AgentLoop
import app.jonaki.core.agent.AgentSettings
import app.jonaki.core.agent.ApprovalDecision
import app.jonaki.core.agent.InMemoryStepRecorder
import app.jonaki.core.agent.MemorySection
import app.jonaki.core.agent.MessageNotes
import app.jonaki.core.agent.PermissionBroker
import app.jonaki.core.agent.PromptBuilder
import app.jonaki.core.agent.PromptFact
import app.jonaki.core.agent.PromptSkill
import app.jonaki.core.agent.SkillSection
import app.jonaki.core.model.Message
import app.jonaki.core.model.Role
import app.jonaki.core.searchapi.SearchBackend
import app.jonaki.core.searchapi.SearchOutcome
import app.jonaki.core.searchapi.SearchQuery
import app.jonaki.core.searchapi.SearchResult
import app.jonaki.core.skills.FrontMatterResult
import app.jonaki.core.skills.SkillFrontMatter
import app.jonaki.core.storage.MemoryEntity
import app.jonaki.core.storage.MemoryOrigin
import app.jonaki.core.storage.MemoryScope
import app.jonaki.core.toolapi.ToolContext
import app.jonaki.deciders.jev.JevDecider
import app.jonaki.deciders.jev.JevEndpoint
import app.jonaki.memory.FactCandidates
import app.jonaki.providers.openaicompatible.OpenRouterRouting
import app.jonaki.settings.ChatService
import app.jonaki.tools.memory.Fact
import app.jonaki.tools.memory.FactScope
import app.jonaki.tools.memory.ForgetResult
import app.jonaki.tools.memory.MemoryStore
import app.jonaki.tools.memory.RememberResult
import java.io.File
import java.nio.file.Files
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import okhttp3.OkHttpClient
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * M10's check (plan step "Check"): prompt tokens per message with Jev on and
 * off, on 20 of S-5's labelled messages, through the real prompt builder,
 * tools, agent loop, OpenRouter provider and Jev decider. It spends money,
 * so it runs only when asked:
 *
 *     JONAKI_M10_CHECK=1 gradle :app:testReleaseUnitTest --tests '*M10TokenCheck*'
 *
 * The OpenRouter key comes from secrets.properties. Results go to
 * spikes/m10-check/results.json.
 */
class M10TokenCheck {
    private data class LabelledMessage(val id: String, val language: String, val text: String, val skill: String)

    private data class RunTokens(
        val requests: Int,
        val promptTokens: Int,
        val cachedTokens: Int,
        val outputTokens: Int,
        val costUsd: Double,
        val skillsRead: List<String>,
        val toolNames: List<String>,
    )

    private val repository: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { folder -> File(folder, "testdata/jev/s5-labels.json").exists() }

    private val httpClient = OkHttpClient.Builder().readTimeout(120, TimeUnit.SECONDS).build()
    private val now = ZonedDateTime.of(2026, 10, 3, 10, 0, 0, 0, ZoneId.of("Asia/Dhaka"))
    private var spentUsd = 0.0

    @Test
    fun promptTokensWithJevOnAndOff() = runBlocking {
        assumeTrue("set JONAKI_M10_CHECK=1 to run the paid M10 check", System.getenv("JONAKI_M10_CHECK") == "1")
        val apiKey = readOpenRouterKey()
        val labels = Json.parseToJsonElement(File(repository, "testdata/jev/s5-labels.json").readText()).jsonObject
        val facts = labels["memories"]!!.jsonArray.map { element ->
            val fields = element.jsonObject
            memoryOf(fields["id"]!!.jsonPrimitive.long, fields["text"]!!.jsonPrimitive.content)
        }
        // JONAKI_M10_LIMIT=2 tries the harness on two messages first.
        val limit = System.getenv("JONAKI_M10_LIMIT")?.toIntOrNull() ?: Int.MAX_VALUE
        val messages = chosenMessages(labels["messages"]!!.jsonArray).take(limit)
        val skills = builtInSkills()
        val decider = JevDecider(apiKey, JevEndpoint.OPENROUTER, httpClient)
        val provider = ChatProviders.create(ChatService.OPENROUTER, apiKey, httpClient, OpenRouterRouting.PRIVATE_THEN_CHEAPEST) {}

        val rows = mutableListOf<String>()
        for (message in messages) {
            if (spentUsd > BUDGET_USD) {
                println("stopped before ${message.id}: budget of $$BUDGET_USD reached")
                break
            }
            val off = runMessage(provider, message.text, skills, facts, jevAdvice = null, decider = null)
            val advice = MessageAdvisor(decider).advise(message.text, skills, candidatesFor(message.text, facts))
            spentUsd += advice.costUsd
            val on = runMessage(provider, message.text, skills, facts, jevAdvice = advice, decider = decider)
            val jevSkill = if (advice.failure != null) "failed" else skillNamed(advice.note)
            println(
                "${message.id}: off ${off.promptTokens} in ${off.requests} requests, on ${on.promptTokens} in ${on.requests}; " +
                    "Jev skill $jevSkill (label ${message.skill}); read off ${off.skillsRead} on ${on.skillsRead}; spent $${"%.4f".format(spentUsd)}",
            )
            if (advice.failure != null) {
                println("  Jev failed: ${advice.failure}")
            }
            rows += resultRow(message, off, on, jevSkill, advice.costUsd)
        }
        val output = File(repository, "spikes/m10-check/results.json")
        output.parentFile.mkdirs()
        output.writeText("{\"model\":\"$MAIN_MODEL\",\"spent_usd\":$spentUsd,\"messages\":[\n" + rows.joinToString(",\n") + "\n]}\n")
        println("saved ${output.path}; spent $$spentUsd")
    }

    /** 7 English, 7 Bangla and 6 mixed: the first of each in the label file. */
    private fun chosenMessages(all: JsonArray): List<LabelledMessage> {
        val parsed = all.map { element ->
            val fields = element.jsonObject
            LabelledMessage(
                id = fields["id"]!!.jsonPrimitive.content,
                language = fields["language"]!!.jsonPrimitive.content,
                text = fields["text"]!!.jsonPrimitive.content,
                skill = fields["skill"]!!.jsonPrimitive.content,
            )
        }
        val perLanguage = mapOf("en" to 7, "bn" to 7, "mixed" to 6)
        return perLanguage.flatMap { (language, count) -> parsed.filter { it.language == language }.take(count) }
    }

    private suspend fun runMessage(
        provider: app.jonaki.core.providerapi.ChatProvider,
        text: String,
        skills: List<PromptSkill>,
        facts: List<MemoryEntity>,
        jevAdvice: MessageAdvice?,
        decider: JevDecider?,
    ): RunTokens {
        val threadFolder = Files.createTempDirectory("m10-thread").toFile()
        for (child in listOf("inbox", "work", "artifacts")) {
            File(threadFolder, child).mkdirs()
        }
        val jevOn = jevAdvice != null
        val resultFilter = decider?.let { DeciderResultFilter(it, text, onCost = { cost -> spentUsd += cost }) }
        val tools = ToolRegistry.tools(
            ToolServices(
                searchBackends = listOf(CannedSearch),
                videoSummarizer = null,
                webAccessEnabled = true,
                memoryStore = ListMemoryStore(facts),
                searchResultFilter = resultFilter,
            ),
        )
        // The app's two modes: Jev off keeps every fact and skill in the system prompt; on keeps pinned facts only (none here).
        val memoryFacts = if (jevOn) facts.filter { it.pinned } else facts
        val systemPrompt = PromptBuilder(SystemPrompt.BASE).systemPrompt(
            activeTools = tools,
            memorySection = MemorySection.build(memoryFacts.map(::promptFactOf)).text,
            skillSection = if (jevOn) "" else SkillSection.build(skills),
        )
        val savedText = PromptBuilder(SystemPrompt.BASE).userMessageWithContext(text, now)
        val userText = if (jevAdvice == null) savedText else MessageNotes.appendTo(savedText, jevAdvice.note)
        val recorder = InMemoryStepRecorder()
        val loop = AgentLoop(
            provider = provider,
            tools = tools,
            toolContext = ToolContext(threadFolder, httpClient, File(repository, "app/src/main/assets/skills")),
            permissionBroker = PermissionBroker({ ApprovalDecision.ALLOW_ONCE }),
            recorder = recorder,
            settings = AgentSettings(model = MAIN_MODEL, systemPrompt = systemPrompt, stepBudget = STEP_BUDGET, maxOutputTokens = MAX_OUTPUT_TOKENS),
        )
        loop.run(listOf(Message(Role.USER, userText)))
        threadFolder.deleteRecursively()

        val usages = recorder.events.filterIsInstance<AgentEvent.AssistantMessage>().mapNotNull { event -> event.usage }
        val toolCalls = recorder.events.filterIsInstance<AgentEvent.ToolStarted>().map { event -> event.toolCall }
        val cost = usages.sumOf { usage -> usage.costUsd ?: 0.0 }
        spentUsd += cost
        return RunTokens(
            requests = usages.size,
            promptTokens = usages.sumOf { usage -> usage.inputTokens },
            cachedTokens = usages.sumOf { usage -> usage.cachedInputTokens ?: 0 },
            outputTokens = usages.sumOf { usage -> usage.outputTokens },
            costUsd = cost,
            skillsRead = toolCalls.filter { it.toolName == "read_file" && it.argumentsJson.contains("/skills/") }
                .map { call -> Regex("""/skills/([a-z0-9-]+)/""").find(call.argumentsJson)?.groupValues?.get(1) ?: "?" },
            toolNames = toolCalls.map { call -> call.toolName },
        )
    }

    /** The app's candidate list: substring matches on the message's words (what the trigram index finds), then the rest. */
    private fun candidatesFor(text: String, facts: List<MemoryEntity>): List<PromptFact> {
        val terms = FactCandidates.searchTerms(text)
        val matches = terms.flatMap { term -> facts.filter { fact -> fact.text.lowercase().contains(term) } }
        return FactCandidates.choose(matches, facts).map(::promptFactOf)
    }

    private fun skillNamed(note: String): String {
        val picked = Regex("""Skill for this task: read /skills/([a-z0-9-]+)/""").find(note)?.groupValues?.get(1)
        if (picked != null) {
            return picked
        }
        if (note.contains("Skills (read a skill's SKILL.md")) {
            return "unsure"
        }
        return "none"
    }

    private fun resultRow(message: LabelledMessage, off: RunTokens, on: RunTokens, jevSkill: String, jevCost: Double): String =
        "{\"id\":\"${message.id}\",\"language\":\"${message.language}\",\"label_skill\":\"${message.skill}\"," +
            "\"jev_skill\":\"$jevSkill\",\"jev_cost_usd\":$jevCost," +
            "\"off\":${tokensJson(off)},\"on\":${tokensJson(on)}}"

    private fun tokensJson(run: RunTokens): String =
        "{\"requests\":${run.requests},\"prompt_tokens\":${run.promptTokens},\"cached_tokens\":${run.cachedTokens}," +
            "\"output_tokens\":${run.outputTokens},\"cost_usd\":${run.costUsd}," +
            "\"skills_read\":${run.skillsRead.joinToString(",", "[", "]") { "\"$it\"" }}," +
            "\"tools\":${run.toolNames.joinToString(",", "[", "]") { "\"$it\"" }}}"

    private fun builtInSkills(): List<PromptSkill> =
        File(repository, "app/src/main/assets/skills").listFiles()!!.sortedBy { it.name }.map { folder ->
            val parsed = SkillFrontMatter.parse(File(folder, "SKILL.md").readText()) as FrontMatterResult.Parsed
            PromptSkill(parsed.frontMatter.name, parsed.frontMatter.description, "/skills/${folder.name}/SKILL.md")
        }

    private fun readOpenRouterKey(): String {
        val secrets = generateSequence(repository) { it.parentFile }.map { File(it, "secrets.properties") }.first { it.exists() }
        return secrets.readLines().first { it.startsWith("OPENROUTER_API_KEY=") }.substringAfter("=").trim()
    }

    private fun memoryOf(id: Long, text: String) = MemoryEntity(
        id = id,
        scope = MemoryScope.GLOBAL,
        threadId = null,
        text = text,
        origin = MemoryOrigin.USER,
        createdAtMillis = 0,
        updatedAtMillis = 0,
    )

    private fun promptFactOf(memory: MemoryEntity) =
        PromptFact(memory.id, memory.text, isGlobal = true, pinned = memory.pinned, lastUsedAtMillis = memory.lastUsedAtMillis)

    /** Three fixed results, one off-topic, so a search costs nothing and both modes see the same text. */
    private object CannedSearch : SearchBackend {
        override val name: String = "Canned"

        override suspend fun search(query: SearchQuery): SearchOutcome = SearchOutcome.Success(
            listOf(
                SearchResult("${query.text}: overview", "https://example.com/overview", "A short overview of ${query.text}."),
                SearchResult("${query.text}: latest news", "https://example.com/news", "Recent reports about ${query.text}."),
                SearchResult("Ten best biryani places in Old Dhaka", "https://example.com/biryani", "Where to eat kacchi biryani."),
            ),
        )
    }

    /** The memory tool's view of the fixed facts; saves are kept for the one run only. */
    private class ListMemoryStore(facts: List<MemoryEntity>) : MemoryStore {
        private val saved = facts.map { Fact(it.id, FactScope.GLOBAL, it.text, it.pinned) }.toMutableList()

        override suspend fun remember(scope: FactScope, text: String): RememberResult {
            val fact = Fact(saved.size + 100L, scope, text, pinned = false)
            saved += fact
            return RememberResult.Saved(fact)
        }

        override suspend fun forget(factId: Long): ForgetResult {
            val fact = saved.firstOrNull { it.id == factId } ?: return ForgetResult.NotFound
            saved -= fact
            return ForgetResult.Forgotten(fact)
        }

        override suspend fun recall(query: String, limit: Int): List<Fact> =
            saved.filter { it.text.lowercase().contains(query.lowercase()) }.take(limit)
    }

    private companion object {
        const val MAIN_MODEL = "deepseek/deepseek-v4-flash"
        const val STEP_BUDGET = 3
        const val MAX_OUTPUT_TOKENS = 1_200
        const val BUDGET_USD = 0.30
    }
}
