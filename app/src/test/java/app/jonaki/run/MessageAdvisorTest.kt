package app.jonaki.run

import app.jonaki.core.agent.PromptFact
import app.jonaki.core.agent.PromptSkill
import app.jonaki.core.deciderapi.Decider
import app.jonaki.core.deciderapi.DeciderResult
import app.jonaki.core.deciderapi.MessageDecision
import app.jonaki.core.deciderapi.MessageQuestions
import app.jonaki.core.deciderapi.ResultDecision
import app.jonaki.core.deciderapi.ResultQuestions
import app.jonaki.core.deciderapi.SkillAnswer
import app.jonaki.core.deciderapi.Verdict
import app.jonaki.core.searchapi.SearchResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageAdvisorTest {
    /** Replays one scripted answer and records what it was asked. */
    private class FakeDecider(
        private val messageAnswer: DeciderResult<MessageDecision> = DeciderResult.Failed("not scripted"),
        private val resultAnswer: DeciderResult<ResultDecision> = DeciderResult.Failed("not scripted"),
    ) : Decider {
        val messageQuestions = mutableListOf<MessageQuestions>()
        val resultQuestions = mutableListOf<ResultQuestions>()

        override suspend fun decide(questions: MessageQuestions): DeciderResult<MessageDecision> {
            messageQuestions += questions
            return messageAnswer
        }

        override suspend fun judgeResults(search: ResultQuestions): DeciderResult<ResultDecision> {
            resultQuestions += search
            return resultAnswer
        }
    }

    private val slides = PromptSkill("slides", "Build a slide presentation.", "/skills/slides/SKILL.md")
    private val report = PromptSkill("report", "Write a report.", "/skills/report/SKILL.md")
    private val noBeef = PromptFact(4, "The user does not eat beef.", isGlobal = true, pinned = false, lastUsedAtMillis = null)
    private val laptop = PromptFact(13, "The user's laptop is a ThinkPad.", isGlobal = true, pinned = false, lastUsedAtMillis = null)

    private fun answered(skill: SkillAnswer?, kept: List<Long>, durable: Verdict, cost: Double = 0.0001) =
        DeciderResult.Answered(MessageDecision(skill, kept, durable), costUsd = cost, elapsedMillis = 400)

    private fun advise(decider: Decider, skills: List<PromptSkill>? = listOf(report, slides), facts: List<PromptFact>? = listOf(noBeef, laptop)) =
        runBlocking { MessageAdvisor(decider).advise("what should I cook tonight?", skills, facts) }

    @Test
    fun asksAboutSkillsFactsAndDurableFactsInOneCall() {
        val decider = FakeDecider(answered(SkillAnswer.NoSkill, listOf(4), Verdict.NO))

        advise(decider)

        val asked = decider.messageQuestions.single()
        assertEquals("what should I cook tonight?", asked.message)
        assertEquals(listOf("report", "slides"), asked.skills.map { skill -> skill.name })
        assertEquals(listOf(4L, 13L), asked.facts.map { fact -> fact.id })
        assertTrue(asked.askDurableFact)
    }

    @Test
    fun aConfidentAnswerNamesTheSkillAndKeepsOnlyTheRelevantFacts() {
        val advice = advise(FakeDecider(answered(SkillAnswer.Use("slides"), listOf(4), Verdict.YES, cost = 0.000096)))

        assertTrue(advice.note.contains("Skill for this task: read /skills/slides/SKILL.md"))
        assertTrue(advice.note.contains("- [4] The user does not eat beef."))
        assertFalse(advice.note.contains("ThinkPad"))
        assertEquals(Verdict.YES, advice.durableFact)
        assertEquals(0.000096, advice.costUsd, 1e-12)
    }

    @Test
    fun noSkillAndNoFactsMeansNoNote() {
        val advice = advise(FakeDecider(answered(SkillAnswer.NoSkill, emptyList(), Verdict.NO)))

        assertEquals("", advice.note)
        assertEquals(Verdict.NO, advice.durableFact)
    }

    @Test
    fun anUnsureSkillPickListsEverySkill() {
        val advice = advise(FakeDecider(answered(SkillAnswer.Unsure, emptyList(), Verdict.UNSURE)))

        assertTrue(advice.note.contains("- report: Write a report."))
        assertTrue(advice.note.contains("- slides: Build a slide presentation."))
    }

    @Test
    fun aFailedCallFallsBackToEverySkillAndEveryCandidate() {
        val advice = advise(FakeDecider(DeciderResult.Failed("timed out")))

        assertTrue(advice.note.contains("- report: Write a report."))
        assertTrue(advice.note.contains("- [4] The user does not eat beef."))
        assertTrue(advice.note.contains("- [13] The user's laptop is a ThinkPad."))
        assertEquals(Verdict.UNSURE, advice.durableFact)
        assertEquals(0.0, advice.costUsd, 0.0)
        assertEquals("timed out", advice.failure)
    }

    @Test
    fun partsJevDoesNotServeAreNeitherAskedNorNoted() {
        val decider = FakeDecider(answered(null, emptyList(), Verdict.UNSURE))

        val advice = advise(decider, skills = null, facts = null)

        assertEquals(0, decider.messageQuestions.size)
        assertEquals("", advice.note)
    }

    @Test
    fun resultFilterKeepsWhatJevDoesNotReject() {
        val decider = FakeDecider(resultAnswer = DeciderResult.Answered(ResultDecision(setOf(1)), costUsd = 0.00002, elapsedMillis = 300))
        val costs = mutableListOf<Double>()
        val filter = DeciderResultFilter(decider, userMessage = "When does metro line 5 open?", onCost = { cost -> costs += cost })
        val results = listOf(
            SearchResult("MRT Line 5", "https://a.example", "Opens in 2028."),
            SearchResult("Biryani", "https://b.example", "Ten places."),
        )

        val kept = runBlocking { filter.keep("metro line 5", results) }

        assertEquals(listOf(results[0]), kept)
        assertEquals("When does metro line 5 open?", decider.resultQuestions.single().message)
        assertEquals(listOf(0.00002), costs)
    }

    @Test
    fun resultFilterKeepsEverythingWhenTheCallFails() {
        val filter = DeciderResultFilter(FakeDecider(), userMessage = "", onCost = {})
        val results = listOf(SearchResult("A", "https://a.example", "a"))

        assertEquals(results, runBlocking { filter.keep("a", results) })
    }
}
