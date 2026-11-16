package app.jonaki.ui

import app.jonaki.core.model.ToolCall
import app.jonaki.core.storage.CompactionEntity
import app.jonaki.core.storage.HistoryMapper
import app.jonaki.core.storage.MessageEntity
import app.jonaki.core.storage.StepEntity
import app.jonaki.core.storage.SubagentEntity
import app.jonaki.run.PendingApproval
import kotlinx.coroutines.CompletableDeferred
import app.jonaki.core.agent.SubagentRunner
import app.jonaki.feature.chat.ApprovalPreviewUi
import app.jonaki.feature.chat.ChatItem
import app.jonaki.feature.chat.NotesBoardUi
import app.jonaki.feature.chat.RunNoteUi
import app.jonaki.feature.chat.SubagentCostWarning
import app.jonaki.core.toolapi.SubagentBudget
import app.jonaki.core.toolapi.SubagentLimitSettings
import app.jonaki.feature.chat.WorkingActivity
import app.jonaki.feature.chat.SourceUi
import app.jonaki.feature.chat.StepUiStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatItemsTest {
    private var position = 0L

    private fun row(id: String, role: String, text: String, calls: List<ToolCall> = emptyList(), callId: String? = null, complete: Boolean = true) =
        MessageEntity(id, "t", position++, role, text, HistoryMapper.toolCallsToJson(calls), callId, complete, 0)

    private fun step(id: String, tool: String, status: String, arguments: String = "{}", started: Long = 0, finished: Long? = null) =
        StepEntity(id, "t", tool, arguments, status, null, started, finished)

    private val searchCall = ToolCall("c1", "web_search", """{"query":"rain dhaka"}""")

    private fun fetchCall(id: String, url: String) = ToolCall(id, "web_fetch", """{"url":"$url"}""")

    @Test
    fun userTextLosesTheTimeLineAddedForTheModel() {
        val items = ChatItems.build(listOf(row("u1", "USER", "[Friday 2 October 2026, 21:47 Asia/Dhaka]\nhello")), emptyList(), isRunning = false, stepWords = englishStepWords)

        assertEquals(ChatItem.UserMessage("u1", "hello"), items.single())
    }

    @Test
    fun aTurnShowsUserThenRunThenAnswer() {
        val rows = listOf(
            row("u1", "USER", "weather?"),
            row("a1", "ASSISTANT", "", calls = listOf(searchCall)),
            row("r1", "TOOL", "results", callId = "c1"),
            row("a2", "ASSISTANT", "It will rain."),
        )
        val steps = listOf(step("c1", "web_search", "DONE", searchCall.argumentsJson, started = 1_000, finished = 3_100))

        val items = ChatItems.build(rows, steps, isRunning = false, stepWords = englishStepWords)

        assertEquals(listOf("u1", "run-u1", "a2"), items.map { it.id })
        val run = items[1] as ChatItem.Run
        assertEquals(false, run.isActive)
        assertEquals("rain dhaka", run.steps.single().query)
        assertEquals(2_100L, run.steps.single().durationMillis)
        assertEquals(StepUiStatus.DONE, run.steps.single().status)
    }

    @Test
    fun aNoteBeforeAToolCallGoesIntoTheRun() {
        val rows = listOf(
            row("u1", "USER", "weather?"),
            row("a1", "ASSISTANT", "I'll search for that.", calls = listOf(searchCall)),
            row("r1", "TOOL", "results", callId = "c1"),
            row("a2", "ASSISTANT", "It will rain."),
        )
        val steps = listOf(step("c1", "web_search", "DONE", searchCall.argumentsJson))

        val items = ChatItems.build(rows, steps, isRunning = false, stepWords = englishStepWords)

        assertEquals(listOf("u1", "run-u1", "a2"), items.map { it.id })
        val run = items[1] as ChatItem.Run
        assertEquals(listOf(RunNoteUi("a1", "I'll search for that.", isReasoning = false, beforeStepId = "c1")), run.notes)
    }

    @Test
    fun aWorkRowsReasoningGoesIntoTheRunBeforeItsNote() {
        val rows = listOf(
            row("u1", "USER", "weather?"),
            row("a1", "ASSISTANT", "I'll search.", calls = listOf(searchCall)).copy(reasoningText = "Need live data"),
            row("r1", "TOOL", "results", callId = "c1"),
            row("a2", "ASSISTANT", "It will rain."),
        )
        val steps = listOf(step("c1", "web_search", "DONE", searchCall.argumentsJson))

        val items = ChatItems.build(rows, steps, isRunning = false, stepWords = englishStepWords)

        assertEquals(emptyList<ChatItem.Reasoning>(), items.filterIsInstance<ChatItem.Reasoning>())
        val run = items[1] as ChatItem.Run
        assertEquals(
            listOf(
                RunNoteUi("reasoning-a1", "Need live data", isReasoning = true, beforeStepId = "c1"),
                RunNoteUi("a1", "I'll search.", isReasoning = false, beforeStepId = "c1"),
            ),
            run.notes,
        )
    }

    @Test
    fun aFinishedAnswersReasoningGoesIntoTheRunAndTheAnswerStays() {
        val rows = listOf(
            row("u1", "USER", "weather?"),
            row("a1", "ASSISTANT", "", calls = listOf(searchCall)),
            row("r1", "TOOL", "results", callId = "c1"),
            row("a2", "ASSISTANT", "It will rain.").copy(reasoningText = "Rain is likely"),
        )
        val steps = listOf(step("c1", "web_search", "DONE", searchCall.argumentsJson))

        val items = ChatItems.build(rows, steps, isRunning = false, stepWords = englishStepWords)

        assertEquals(emptyList<ChatItem.Reasoning>(), items.filterIsInstance<ChatItem.Reasoning>())
        assertEquals(ChatItem.AssistantMessage("a2", "It will rain.", isStreaming = false), items.last())
        val run = items[1] as ChatItem.Run
        assertEquals(listOf(RunNoteUi("reasoning-a2", "Rain is likely", isReasoning = true, beforeStepId = null)), run.notes)
    }

    @Test
    fun anAnswerStillThinkingKeepsItsReasoningOutOfTheRun() {
        val rows = listOf(
            row("u1", "USER", "weather?"),
            row("a1", "ASSISTANT", "", calls = listOf(searchCall)),
            row("r1", "TOOL", "results", callId = "c1"),
            row("a2", "ASSISTANT", "", complete = false).copy(reasoningText = "Let me see"),
        )
        val steps = listOf(step("c1", "web_search", "DONE", searchCall.argumentsJson))

        val items = ChatItems.build(rows, steps, isRunning = true, stepWords = englishStepWords)

        assertEquals(ChatItem.Reasoning("reasoning-a2", "Let me see", isStreaming = true), items.filterIsInstance<ChatItem.Reasoning>().single())
        val run = items.filterIsInstance<ChatItem.Run>().single()
        assertEquals(emptyList<RunNoteUi>(), run.notes)
    }

    @Test
    fun aTurnWithoutToolCallsKeepsReasoningAndAnswerApart() {
        val rows = listOf(row("u1", "USER", "why?"), row("a1", "ASSISTANT", "Because.").copy(reasoningText = "Let me see"))

        val items = ChatItems.build(rows, emptyList(), isRunning = false, stepWords = englishStepWords)

        assertEquals(listOf("u1", "reasoning-a1", "a1"), items.map { it.id })
        assertEquals(ChatItem.Reasoning("reasoning-a1", "Let me see", isStreaming = false), items[1])
    }

    @Test
    fun backgroundUsageRowsAreNotShownAndNotCountedInTheRunCost() {
        val rows = listOf(
            row("u1", "USER", "weather?"),
            row("a1", "ASSISTANT", "", calls = listOf(searchCall)).copy(costUsd = 0.01),
            row("r1", "TOOL", "results", callId = "c1"),
            row("a2", "ASSISTANT", "It will rain.").copy(costUsd = 0.02),
            row("b1", HistoryMapper.BACKGROUND_ROLE, "").copy(costUsd = 0.5),
        )
        val steps = listOf(step("c1", "web_search", "DONE", searchCall.argumentsJson))

        val items = ChatItems.build(rows, steps, isRunning = false, stepWords = englishStepWords)

        assertEquals(listOf("u1", "run-u1", "a2"), items.map { it.id })
        assertEquals(0.03, (items[1] as ChatItem.Run).costUsd!!, 1e-9)
    }

    @Test
    fun onlyTheLastTurnsRunIsActiveWhileRunning() {
        val rows = listOf(
            row("u1", "USER", "one"),
            row("a1", "ASSISTANT", "", calls = listOf(ToolCall("c1", "read_file", "{}"))),
            row("u2", "USER", "two"),
            row("a2", "ASSISTANT", "", calls = listOf(ToolCall("c2", "read_file", "{}"))),
        )
        val steps = listOf(step("c1", "read_file", "DONE"), step("c2", "read_file", "RUNNING"))

        val runs = ChatItems.build(rows, steps, isRunning = true, stepWords = englishStepWords).filterIsInstance<ChatItem.Run>()

        assertEquals(listOf(false, true), runs.map { it.isActive })
        assertEquals(null, runs[1].steps.single().durationMillis)
    }

    @Test
    fun streamingAnswerIsMarkedUntilComplete() {
        val rows = listOf(row("u1", "USER", "hi"), row("a1", "ASSISTANT", "Hel", complete = false))

        val answer = ChatItems.build(rows, emptyList(), isRunning = true, stepWords = englishStepWords)
            .filterIsInstance<ChatItem.AssistantMessage>().single()

        assertTrue(answer.isStreaming)
    }

    @Test
    fun pendingApprovalFollowsTheRun() {
        val writeCall = ToolCall("c9", "write_file", """{"path":"work/notes.md"}""")
        val rows = listOf(row("u1", "USER", "save"), row("a1", "ASSISTANT", "", calls = listOf(writeCall)))
        val steps = listOf(step("c9", "write_file", "WAITING_FOR_APPROVAL", writeCall.argumentsJson))

        val items = ChatItems.build(rows, steps, isRunning = true, pendingApprovals = listOf(PendingApproval("t", writeCall.toolName, writeCall, CompletableDeferred())), stepWords = englishStepWords)

        assertEquals(ChatItem.Approval("c9", "write_file", "work/notes.md"), items.last())
    }

    @Test
    fun onlyTheLastErrorCanBeRetriedAndOnlyWhenIdle() {
        val rows = listOf(row("u1", "USER", "a"), row("e1", "ERROR", "Busy"), row("u2", "USER", "b"), row("e2", "ERROR", "Busy"))

        val errors = ChatItems.build(rows, emptyList(), isRunning = false, stepWords = englishStepWords).filterIsInstance<ChatItem.Error>()
        val whileRunning = ChatItems.build(rows, emptyList(), isRunning = true, stepWords = englishStepWords).filterIsInstance<ChatItem.Error>()

        assertEquals(listOf(false, true), errors.map { it.canRetry })
        assertEquals(listOf(false, false), whileRunning.map { it.canRetry })
    }

    @Test
    fun aRunWithNothingVisibleYetShowsThinking() {
        val user = row("u1", "USER", "hi").copy(createdAtMillis = 5_000)

        val items = ChatItems.build(listOf(user), emptyList(), isRunning = true, stepWords = englishStepWords)

        assertEquals(ChatItem.Working(ChatItems.WORKING_ID, WorkingActivity.Thinking, sinceMillis = 5_000), items.last())
    }

    @Test
    fun theIndicatorNamesTheRunningToolOrTheWriting() {
        val running = ChatItems.build(
            listOf(row("u1", "USER", "go"), row("a1", "ASSISTANT", "", calls = listOf(searchCall))),
            listOf(step("c1", "web_search", "RUNNING")),
            isRunning = true,
            stepWords = englishStepWords,
        )
        val streaming = ChatItems.build(
            listOf(row("u2", "USER", "hi"), row("a2", "ASSISTANT", "He", complete = false)),
            emptyList(),
            isRunning = true,
            stepWords = englishStepWords,
        )

        assertEquals(WorkingActivity.Tool("web_search"), (running.last() as ChatItem.Working).activity)
        assertEquals(WorkingActivity.Writing, (streaming.last() as ChatItem.Working).activity)
    }

    @Test
    fun noIndicatorWhenIdleOrWaitingForApproval() {
        val rows = listOf(row("u1", "USER", "write it"), row("a1", "ASSISTANT", "", calls = listOf(searchCall)))

        val idle = ChatItems.build(rows, emptyList(), isRunning = false, stepWords = englishStepWords)
        val waiting = ChatItems.build(rows, emptyList(), isRunning = true, pendingApprovals = listOf(PendingApproval("t", searchCall.toolName, searchCall, CompletableDeferred())), stepWords = englishStepWords)

        assertEquals(false, idle.any { it is ChatItem.Working })
        assertEquals(false, waiting.any { it is ChatItem.Working })
    }

    @Test
    fun reasoningStreamsOpenThenStaysFoldedBeforeItsAnswer() {
        val thinking = ChatItems.build(
            listOf(row("u1", "USER", "why?"), row("a1", "ASSISTANT", "", complete = false).copy(reasoningText = "Let me see")),
            emptyList(),
            isRunning = true,
            stepWords = englishStepWords,
        )
        val done = ChatItems.build(
            listOf(row("u2", "USER", "why?"), row("a2", "ASSISTANT", "Because.").copy(reasoningText = "Let me see")),
            emptyList(),
            isRunning = false,
            stepWords = englishStepWords,
        )

        assertEquals(ChatItem.Reasoning("reasoning-a1", "Let me see", isStreaming = true), thinking[1])
        assertEquals(WorkingActivity.Thinking, (thinking.last() as ChatItem.Working).activity)
        assertEquals(ChatItem.Reasoning("reasoning-a2", "Let me see", isStreaming = false), done[1])
        assertEquals(ChatItem.AssistantMessage("a2", "Because.", isStreaming = false), done[2])
    }

    @Test
    fun onlyAnAnswerWithAFirstTextTimeAndNoDrawTimeAwaitsItsFirstDraw() {
        val rows = listOf(
            row("u1", "USER", "hi"),
            row("a1", "ASSISTANT", "Old answer"),
            row("a2", "ASSISTANT", "Drawn").copy(firstTextElapsedMillis = 100, firstShownElapsedMillis = 120),
            row("a3", "ASSISTANT", "Not yet drawn", complete = false).copy(firstTextElapsedMillis = 200),
        )

        val items = ChatItems.build(rows, emptyList(), isRunning = true, stepWords = englishStepWords)

        val awaiting = items.filterIsInstance<ChatItem.AssistantMessage>().associate { item -> item.id to item.awaitsFirstDraw }
        assertEquals(mapOf("a1" to false, "a2" to false, "a3" to true), awaiting)
    }

    @Test
    fun aFinishedRunShowsTheCostOfItsTurn() {
        val rows = listOf(
            row("u1", "USER", "weather?"),
            row("a1", "ASSISTANT", "", calls = listOf(searchCall)).copy(costUsd = 0.0010),
            row("r1", "TOOL", "results", callId = "c1"),
            row("a2", "ASSISTANT", "Rain.").copy(costUsd = 0.0031),
        )
        val steps = listOf(step("c1", "web_search", "DONE", started = 0, finished = 1))

        val run = ChatItems.build(rows, steps, isRunning = false, stepWords = englishStepWords).filterIsInstance<ChatItem.Run>().single()

        assertEquals(0.0041, run.costUsd!!, 1e-9)
    }

    @Test
    fun aRunStillWorkingShowsNoCostYet() {
        val rows = listOf(row("u1", "USER", "go"), row("a1", "ASSISTANT", "", calls = listOf(searchCall)).copy(costUsd = 0.001))
        val steps = listOf(step("c1", "web_search", "RUNNING"))

        val run = ChatItems.build(rows, steps, isRunning = true, stepWords = englishStepWords).filterIsInstance<ChatItem.Run>().single()

        assertEquals(null, run.costUsd)
    }

    @Test
    fun routingFallbackAddsOneNoteAfterTheAnswer() {
        val rows = listOf(row("u1", "USER", "hi"), row("a1", "ASSISTANT", "Hello").copy(routingFallback = true))

        val items = ChatItems.build(rows, emptyList(), isRunning = false, fallbackNote = "used cheapest", stepWords = englishStepWords)

        assertEquals(ChatItem.Note("note-a1", "used cheapest"), items.last())
    }

    @Test
    fun aShownArtifactGetsOneCardAfterItsRun() {
        val calls = listOf(
            ToolCall("c1", "artifact", """{"path":"artifacts/report.html"}"""),
            ToolCall("c2", "artifact", """{"path":"artifacts/report.html"}"""),
            ToolCall("c3", "artifact", """{"path":"artifacts/missing.html"}"""),
        )
        val rows = listOf(
            row("u", "USER", "make a report"),
            row("a1", "ASSISTANT", "", calls = calls),
            row("a2", "ASSISTANT", "Done."),
        )
        val steps = listOf(
            step("c1", "artifact", "DONE", """{"path":"artifacts/report.html"}"""),
            step("c2", "artifact", "DONE", """{"path":"artifacts/report.html"}""", started = 1),
            step("c3", "artifact", "FAILED", """{"path":"artifacts/missing.html"}""", started = 2),
        )

        val items = ChatItems.build(rows, steps, isRunning = false, stepWords = englishStepWords)

        val cards = items.filterIsInstance<ChatItem.Artifact>()
        assertEquals(listOf("artifacts/report.html"), cards.map { card -> card.path })
        assertTrue(items.indexOf(cards.single()) > items.indexOfFirst { item -> item is ChatItem.Run })
    }

    @Test
    fun aFinishedTurnGivesItsAnswerOneSourcePerSiteInTheOrderRead() {
        val wiki = fetchCall("c1", "https://en.wikipedia.org/wiki/Rain")
        val news = fetchCall("c2", "https://www.bbc.com/news/world")
        val rows = listOf(
            row("u", "USER", "what is rain?"),
            row("a1", "ASSISTANT", "", calls = listOf(wiki, news)),
            row("a2", "ASSISTANT", "Rain is water falling from clouds."),
        )
        val steps = listOf(
            step("c1", "web_fetch", "DONE", wiki.argumentsJson, started = 2),
            step("c2", "web_fetch", "DONE", news.argumentsJson, started = 1),
        )

        val items = ChatItems.build(rows, steps, isRunning = false, stepWords = englishStepWords)

        val answer = items.filterIsInstance<ChatItem.AssistantMessage>().single()
        assertEquals(
            listOf(
                SourceUi("https://www.bbc.com/news/world", "bbc.com"),
                SourceUi("https://en.wikipedia.org/wiki/Rain", "en.wikipedia.org"),
            ),
            answer.sources,
        )
    }

    @Test
    fun twoPagesOnTheSameSiteGiveOneSourceWithTheFirstUrl() {
        val first = fetchCall("c1", "https://www.wikipedia.org/wiki/Rain")
        val second = fetchCall("c2", "https://wikipedia.org/wiki/Cloud")
        val rows = listOf(
            row("u", "USER", "what is rain?"),
            row("a1", "ASSISTANT", "", calls = listOf(first, second)),
            row("a2", "ASSISTANT", "Rain is water."),
        )
        val steps = listOf(
            step("c1", "web_fetch", "DONE", first.argumentsJson, started = 1),
            step("c2", "web_fetch", "DONE", second.argumentsJson, started = 2),
        )

        val items = ChatItems.build(rows, steps, isRunning = false, stepWords = englishStepWords)

        val answer = items.filterIsInstance<ChatItem.AssistantMessage>().single()
        assertEquals(listOf(SourceUi("https://www.wikipedia.org/wiki/Rain", "wikipedia.org")), answer.sources)
    }

    @Test
    fun aPageThatDidNotFinishGivesNoSource() {
        val call = fetchCall("c1", "https://en.wikipedia.org/wiki/Rain")
        val rows = listOf(
            row("u", "USER", "what is rain?"),
            row("a1", "ASSISTANT", "", calls = listOf(call)),
            row("a2", "ASSISTANT", "I could not read the page."),
        )
        val steps = listOf(step("c1", "web_fetch", "FAILED", call.argumentsJson))

        val items = ChatItems.build(rows, steps, isRunning = false, stepWords = englishStepWords)

        assertEquals(emptyList<SourceUi>(), items.filterIsInstance<ChatItem.AssistantMessage>().single().sources)
    }

    @Test
    fun aRunStillGoingShowsNoSourcesYet() {
        val call = fetchCall("c1", "https://en.wikipedia.org/wiki/Rain")
        val rows = listOf(
            row("u", "USER", "what is rain?"),
            row("a1", "ASSISTANT", "", calls = listOf(call)),
            row("a2", "ASSISTANT", "Rain is water."),
        )
        val steps = listOf(step("c1", "web_fetch", "DONE", call.argumentsJson))

        val items = ChatItems.build(rows, steps, isRunning = true, stepWords = englishStepWords)

        assertEquals(emptyList<SourceUi>(), items.filterIsInstance<ChatItem.AssistantMessage>().single().sources)
    }

    @Test
    fun onlyTheLastAnswerOfATurnCarriesTheSources() {
        val call = fetchCall("c1", "https://en.wikipedia.org/wiki/Rain")
        val rows = listOf(
            row("u", "USER", "what is rain?"),
            row("a1", "ASSISTANT", "", calls = listOf(call)),
            row("a2", "ASSISTANT", "Reading the page now."),
            row("a3", "ASSISTANT", "Rain is water."),
        )
        val steps = listOf(step("c1", "web_fetch", "DONE", call.argumentsJson))

        val items = ChatItems.build(rows, steps, isRunning = false, stepWords = englishStepWords)

        val answers = items.filterIsInstance<ChatItem.AssistantMessage>()
        assertEquals(
            listOf(emptyList(), listOf(SourceUi("https://en.wikipedia.org/wiki/Rain", "en.wikipedia.org"))),
            answers.map { answer -> answer.sources },
        )
    }

    @Test
    fun aTurnKeepsAtMostFiveSources() {
        val calls = (1..6).map { number -> fetchCall("c$number", "https://site$number.example/page") }
        val rows = listOf(
            row("u", "USER", "read six sites"),
            row("a1", "ASSISTANT", "", calls = calls),
            row("a2", "ASSISTANT", "Done."),
        )
        val steps = calls.mapIndexed { index, call -> step(call.id, "web_fetch", "DONE", call.argumentsJson, started = index.toLong()) }

        val items = ChatItems.build(rows, steps, isRunning = false, stepWords = englishStepWords)

        val expected = (1..5).map { number -> SourceUi("https://site$number.example/page", "site$number.example") }
        assertEquals(expected, items.filterIsInstance<ChatItem.AssistantMessage>().single().sources)
    }

    @Test
    fun aUrlThatIsNotWebOrCannotBeParsedIsSkipped() {
        val calls = listOf(
            fetchCall("c1", "ftp://files.example/notes.txt"),
            fetchCall("c2", "not a url"),
            fetchCall("c3", "https://example.org/page"),
        )
        val rows = listOf(
            row("u", "USER", "read three addresses"),
            row("a1", "ASSISTANT", "", calls = calls),
            row("a2", "ASSISTANT", "Done."),
        )
        val steps = calls.mapIndexed { index, call -> step(call.id, "web_fetch", "DONE", call.argumentsJson, started = index.toLong()) }

        val items = ChatItems.build(rows, steps, isRunning = false, stepWords = englishStepWords)

        assertEquals(
            listOf(SourceUi("https://example.org/page", "example.org")),
            items.filterIsInstance<ChatItem.AssistantMessage>().single().sources,
        )
    }

    @Test
    fun aFinishedGenerateImageCallGetsOnePictureAfterItsRun() {
        val calls = listOf(
            ToolCall("c1", "generate_image", """{"prompt":"a door"}"""),
            ToolCall("c2", "generate_image", """{"prompt":"a window"}"""),
        )
        val rows = listOf(
            row("u", "USER", "draw a door"),
            row("a1", "ASSISTANT", "", calls = calls),
            row("a2", "ASSISTANT", "Here it is."),
        )
        val steps = listOf(
            StepEntity("c1", "t", "generate_image", """{"prompt":"a door"}""", "DONE", "Image saved: images/door.jpg\nSize: 1 px", 0, 1),
            StepEntity("c2", "t", "generate_image", """{"prompt":"a window"}""", "FAILED", "Error: blocked", 2, 3),
        )

        val items = ChatItems.build(rows, steps, isRunning = false, stepWords = englishStepWords)

        val pictures = items.filterIsInstance<ChatItem.GeneratedImage>()
        assertEquals(listOf("images/door.jpg"), pictures.map { picture -> picture.path })
        assertTrue(items.indexOf(pictures.single()) > items.indexOfFirst { item -> item is ChatItem.Run })
    }

    @Test
    fun aFinishedGenerateVideoCallGetsACardButAStillRunningJobAndAFailureDoNot() {
        val calls = listOf(
            ToolCall("c1", "generate_video", """{"prompt":"a boat"}"""),
            ToolCall("c2", "generate_video", """{"prompt":"a lake"}"""),
            ToolCall("c3", "generate_video", """{"prompt":"a hill"}"""),
        )
        val rows = listOf(
            row("u", "USER", "make a video"),
            row("a1", "ASSISTANT", "", calls = calls),
            row("a2", "ASSISTANT", "Done."),
        )
        val steps = listOf(
            StepEntity("c1", "t", "generate_video", """{"prompt":"a boat"}""", "DONE", "Video saved: videos/boat.mp4\nLength: 4 s, 720p", 0, 1),
            StepEntity("c2", "t", "generate_video", """{"prompt":"a lake"}""", "DONE", "The video is still being made by openrouter:a/b. Job id: j2.", 2, 3),
            StepEntity("c3", "t", "generate_video", """{"prompt":"a hill"}""", "FAILED", "Error: refused", 4, 5),
        )

        val items = ChatItems.build(rows, steps, isRunning = false, stepWords = englishStepWords)

        val videos = items.filterIsInstance<ChatItem.GeneratedVideo>()
        assertEquals(listOf("videos/boat.mp4"), videos.map { video -> video.path })
        assertTrue(items.indexOf(videos.single()) > items.indexOfFirst { item -> item is ChatItem.Run })
    }

    @Test
    fun aFinishedVectorCallBecomesAVectorCardAndARasterCallStaysARasterCard() {
        val calls = listOf(
            ToolCall("c1", "generate_vector_image", """{"prompt":"a logo"}"""),
            ToolCall("c2", "generate_image", """{"prompt":"a door"}"""),
            ToolCall("c3", "generate_vector_image", """{"prompt":"an icon"}"""),
            ToolCall("c4", "generate_vector_image", """{"prompt":"a leaf"}"""),
        )
        val rows = listOf(
            row("u", "USER", "draw"),
            row("a1", "ASSISTANT", "", calls = calls),
            row("a2", "ASSISTANT", "Done."),
        )
        val steps = listOf(
            StepEntity("c1", "t", "generate_vector_image", """{"prompt":"a logo"}""", "DONE", "Image saved: images/logo.svg\nSize: 512x512 units, 3 KB", 0, 1),
            StepEntity("c2", "t", "generate_image", """{"prompt":"a door"}""", "DONE", "Image saved: images/door.jpg\nSize: 1 px", 1, 2),
            StepEntity("c3", "t", "generate_vector_image", """{"prompt":"an icon"}""", "FAILED", "Error: cannot be made safe", 2, 3),
            StepEntity("c4", "t", "generate_vector_image", """{"prompt":"a leaf"}""", "DONE", "Error: no vector image model is added", 3, 4),
        )

        val items = ChatItems.build(rows, steps, isRunning = false, stepWords = englishStepWords)

        assertEquals(listOf("images/logo.svg"), items.filterIsInstance<ChatItem.GeneratedVectorImage>().map { it.path })
        assertEquals(listOf("images/door.jpg"), items.filterIsInstance<ChatItem.GeneratedImage>().map { it.path })
    }

    private fun subagent(id: String, order: Int, type: String, status: String = "DONE", cost: Double? = 0.01) = SubagentEntity(
        id = id, threadId = "t", parentToolCallId = "d1", orderInCall = order, agentType = type, task = "Laptop $order",
        model = "test:m", status = status, resultText = "answer $id", latestText = "Reading reviews\nmore", costUsd = cost,
        startedAtMillis = order.toLong(), finishedAtMillis = 9,
    )

    private fun failedSubagentRows(resultText: String?): List<ChatItem> {
        val delegateCall = ToolCall("d1", "delegate", """{"tasks":[{"agent":"researcher","task":"a"}]}""")
        val rows = listOf(
            row("u1", "USER", "compare"),
            row("a1", "ASSISTANT", "", calls = listOf(delegateCall)),
            row("r1", "TOOL", "answers", callId = "d1"),
            row("a2", "ASSISTANT", "Report ready."),
        )
        val steps = listOf(step("d1", "delegate", "DONE", delegateCall.argumentsJson, started = 1, finished = 5))
        val failed = subagent("s1", 0, "researcher", status = "FAILED").copy(resultText = resultText)
        return ChatItems.build(rows, steps, isRunning = false, subagents = listOf(failed), stepWords = englishStepWords)
    }

    @Test
    fun aFailedSubagentCarriesTheFailureSavedInItsResultText() {
        val saved = "Found two shops.\n\nStopped because the model call failed: Could not reach OpenRouter: Unable to resolve host"

        val run = failedSubagentRows(saved).filterIsInstance<ChatItem.Run>().single()

        assertEquals("Could not reach OpenRouter: Unable to resolve host", run.subagents.single().failure)
    }

    @Test
    fun aFailedSubagentSavedBeforeTheEndingExistedHasNoFailure() {
        val run = failedSubagentRows("answer s1").filterIsInstance<ChatItem.Run>().single()

        assertNull(run.subagents.single().failure)
    }

    @Test
    fun subagentsShowAsRowsInTheRunAndTheirStepsStayOutOfTheTrack() {
        val delegateCall = ToolCall("d1", "delegate", """{"tasks":[{"agent":"researcher","task":"a"},{"agent":"scout","task":"b"}]}""")
        val rows = listOf(
            row("u1", "USER", "compare"),
            row("a1", "ASSISTANT", "", calls = listOf(delegateCall)).copy(costUsd = 0.02),
            row("r1", "TOOL", "answers", callId = "d1"),
            row("a2", "ASSISTANT", "Report ready."),
        )
        val steps = listOf(
            step("d1", "delegate", "DONE", delegateCall.argumentsJson, started = 1, finished = 5),
            step("s1/c1", "web_search", "DONE", started = 2, finished = 3).copy(subagentId = "s1"),
            step("s2/c1", "read_file", "SKIPPED", started = 2, finished = 3).copy(subagentId = "s2"),
        )

        val items = ChatItems.build(
            rows,
            steps,
            isRunning = false,
            subagents = listOf(subagent("s1", 0, "researcher"), subagent("s2", 1, "scout")),
            modelNameOf = { key -> if (key == "test:m") "Test Model" else null },
            stepWords = englishStepWords,
        )

        assertEquals(listOf("u1", "run-u1", "a2", "work-u1"), items.map { it.id })
        val run = items[1] as ChatItem.Run
        assertEquals(listOf("delegate"), run.steps.map { it.toolName })
        assertEquals("researcher, scout", run.steps.single().detail)
        // The run's cost line includes the subagents' hidden calls.
        assertEquals(0.04, run.costUsd!!, 0.0001)
        val scout = run.subagents[1]
        assertEquals("s2", scout.id)
        assertEquals("d1", scout.delegateStepId)
        assertEquals("scout 2", scout.label)
        assertEquals("Test Model", scout.modelName)
        assertEquals(StepUiStatus.SKIPPED, scout.steps.single().status)
        assertEquals("answer s2", scout.answer)
        assertEquals(10, scout.stepLimit)
        assertEquals(0.10, scout.costLimitUsd, 0.0001)
    }

    @Test
    fun aFinishedTurnGetsAWorkRowWithTheFilesAndTheNotesBoard() {
        val delegateCall = ToolCall("d1", "delegate", "{}")
        val rows = listOf(
            row("u1", "USER", "write it"),
            row("a1", "ASSISTANT", "", calls = listOf(delegateCall)),
            row("r1", "TOOL", "answers", callId = "d1"),
            row("a2", "ASSISTANT", "Done."),
        )
        val steps = listOf(
            step("d1", "delegate", "DONE", started = 1, finished = 9),
            step("s1/c1", "write_file", "DONE", """{"path":"work/a.md"}""", started = 2, finished = 3).copy(subagentId = "s1"),
            step("s1/c2", "artifact", "DONE", """{"path":"./artifacts/r.html"}""", started = 3, finished = 4).copy(subagentId = "s1"),
            step("s1/c3", "write_file", "DENIED", """{"path":"work/b.md"}""", started = 4, finished = 5).copy(subagentId = "s1"),
            step("s1/c4", "notes", "DONE", """{"action":"post","text":"VAT included"}""", started = 5, finished = 6).copy(subagentId = "s1"),
            step("s2/c1", "notes", "DONE", """{"action":"read"}""", started = 5, finished = 6).copy(subagentId = "s2"),
        )
        val subagents = listOf(subagent("s1", 0, "writer"), subagent("s2", 1, "scout"))

        val finished = ChatItems.build(rows, steps, isRunning = false, subagents = subagents, stepWords = englishStepWords)
        val stillRunning = ChatItems.build(rows, steps, isRunning = true, subagents = subagents, stepWords = englishStepWords)

        val work = finished.last() as ChatItem.SubagentWork
        assertEquals(listOf("work/a.md", "artifacts/r.html"), work.subagents[0].filesWritten)
        assertEquals(1, work.subagents[0].notesPosted)
        assertEquals(0, work.subagents[1].notesPosted)
        assertEquals(listOf(NotesBoardUi(SubagentRunner.notesBoardPath("d1"), notes = 1)), work.notesBoards)
        assertTrue(stillRunning.none { item -> item is ChatItem.SubagentWork })
    }

    @Test
    fun aCardCarriesWhetherItOffersTheThreadAllowanceAndWhyItAsks() {
        val call = ToolCall("c1", "share_file", """{"action":"share","path":"artifacts/a.pdf"}""")
        val rows = listOf(row("u1", "USER", "go"), row("a1", "ASSISTANT", "", calls = listOf(call)))
        val steps = listOf(step("c1", "share_file", "WAITING_FOR_APPROVAL", call.argumentsJson, started = 1_000))
        val pending = PendingApproval("t", "share_file", call, CompletableDeferred(), offersThreadAllowance = false, afterOutsideContent = true)

        val card = ChatItems.build(rows, steps, isRunning = true, pendingApprovals = listOf(pending), stepWords = englishStepWords).last() as ChatItem.Approval

        assertEquals(false, card.offersThreadAllowance)
        assertEquals(true, card.afterOutsideContent)
    }

    /** The card's preview of a file change: what it removes and what it adds (D-194). */
    private fun approvalCardFor(call: ToolCall): ChatItem.Approval {
        val rows = listOf(row("u1", "USER", "go"), row("a1", "ASSISTANT", "", calls = listOf(call)))
        val steps = listOf(step(call.id, call.toolName, "WAITING_FOR_APPROVAL", call.argumentsJson, started = 1_000))
        val pending = PendingApproval("t", call.toolName, call, CompletableDeferred())
        return ChatItems.build(rows, steps, isRunning = true, pendingApprovals = listOf(pending), stepWords = englishStepWords).last() as ChatItem.Approval
    }

    @Test
    fun anEditCardPreviewsTheOldAndNewText() {
        val call = ToolCall("c1", "edit_file", """{"path":"work/notes.md","edits":[{"old_text":"draft","new_text":"final"}]}""")

        assertEquals(ApprovalPreviewUi("draft", "final"), approvalCardFor(call).preview)
    }

    @Test
    fun aWriteCardPreviewsTheContentAsAddedText() {
        val call = ToolCall("c1", "write_file", """{"path":"work/notes.md","content":"hello"}""")

        assertEquals(ApprovalPreviewUi("", "hello"), approvalCardFor(call).preview)
    }

    @Test
    fun aPreviewLongerThanTheLineLimitIsCutWithAnEllipsisLine() {
        val content = (1..15).joinToString("\\n") { number -> "line $number" }
        val call = ToolCall("c1", "write_file", """{"path":"work/notes.md","content":"$content"}""")

        val added = approvalCardFor(call).preview!!.added.lines()

        assertEquals(13, added.size)
        assertEquals("line 12", added[11])
        assertEquals("…", added.last())
    }

    @Test
    fun aWebFetchCardHasNoPreview() {
        val call = ToolCall("c1", "web_fetch", """{"url":"https://example.com"}""")

        assertNull(approvalCardFor(call).preview)
    }

    /** The card says it goes over the cap and names the highest cost cap of any type. */
    @Test
    fun aDelegateCardWarnsAboveTheUsersCap() {
        val call = ToolCall("d2", "delegate", """{"agent":"scout","task":"a"}""")
        val rows = listOf(row("u1", "USER", "go"), row("a1", "ASSISTANT", "", calls = listOf(call)))
        val steps = listOf(step("d2", "delegate", "WAITING_FOR_APPROVAL", call.argumentsJson, started = 1_000))
        fun cardFor(subagentsAfter: Int, limits: SubagentLimitSettings): ChatItem.Approval {
            val pending = PendingApproval("t", "delegate", call, CompletableDeferred(), subagentsAfter = subagentsAfter)
            val items = ChatItems.build(
                rows,
                steps,
                isRunning = true,
                pendingApprovals = listOf(pending),
                subagentLimits = limits,
                stepWords = englishStepWords,
            )
            return items.last() as ChatItem.Approval
        }

        assertEquals(null, cardFor(5, SubagentLimitSettings()).costWarning)
        // The researcher's default cap of $0.20 is the highest of the defaults.
        assertEquals(SubagentCostWarning(above = 5, costCapUsd = 0.20), cardFor(6, SubagentLimitSettings()).costWarning)
        val strict = SubagentLimitSettings(
            startedWithoutAsking = 1,
            maxPerMessage = 2,
            budgets = mapOf("researcher" to SubagentBudget(10, 10, 10), "writer" to SubagentBudget(10, 25, 10)),
        )
        assertEquals(SubagentCostWarning(above = 2, costCapUsd = 0.25), cardFor(3, strict).costWarning)
        assertEquals(null, cardFor(2, strict).costWarning)
    }

    @Test
    fun subagentRowsMeasureAgainstTheUsersBudgets() {
        val delegateCall = ToolCall("d1", "delegate", """{"agent":"researcher","task":"a"}""")
        val rows = listOf(row("u1", "USER", "go"), row("a1", "ASSISTANT", "", calls = listOf(delegateCall)))
        val steps = listOf(step("d1", "delegate", "RUNNING", delegateCall.argumentsJson, started = 1))

        val run = ChatItems.build(
            rows,
            steps,
            isRunning = true,
            subagents = listOf(subagent("s1", 0, "researcher", status = "RUNNING")),
            subagentLimits = SubagentLimitSettings(budgets = mapOf("researcher" to SubagentBudget(20, 50, 15))),
            stepWords = englishStepWords,
        ).filterIsInstance<ChatItem.Run>().single()

        assertEquals(20, run.subagents.single().stepLimit)
        assertEquals(0.50, run.subagents.single().costLimitUsd, 0.0001)
    }

    @Test
    fun theWorkingLineNamesSubagentsWhileDelegateRuns() {
        val rows = listOf(row("u1", "USER", "go"), row("a1", "ASSISTANT", "", calls = listOf(ToolCall("d1", "delegate", "{}"))))
        val steps = listOf(step("d1", "delegate", "RUNNING"))

        val working = ChatItems.build(rows, steps, isRunning = true, stepWords = englishStepWords).last() as ChatItem.Working

        assertEquals(WorkingActivity.Tool("delegate"), working.activity)
    }

    private val pythonMissing = "Error: Python is not installed. Tell the user that Python is a 13.5 MB download."

    private fun pythonTurn(userId: String, callId: String, resultText: String): Pair<List<MessageEntity>, StepEntity> {
        val call = ToolCall(callId, "run_code", """{"language":"python","code":"print(1)"}""")
        val rows = listOf(
            row(userId, "USER", "run it"),
            row("a-$callId", "ASSISTANT", "", calls = listOf(call)),
            row("r-$callId", "TOOL", resultText, callId = callId),
            row("b-$callId", "ASSISTANT", "Python is not installed."),
        )
        return rows to step(callId, "run_code", "FAILED").copy(resultText = resultText)
    }

    private val noteCard: (String, app.jonaki.tools.runcode.InstallNeed) -> ChatItem? = { callId, need ->
        ChatItem.Note("python-$callId", need.packageNames.joinToString(","))
    }

    @Test
    fun aMissingPythonShowsTheCardAfterTheTurn() {
        val (rows, pythonStep) = pythonTurn("u1", "c1", pythonMissing)

        val items = ChatItems.build(rows, listOf(pythonStep), isRunning = false, pythonCard = noteCard, stepWords = englishStepWords)

        assertEquals(listOf("u1", "run-u1", "b-c1", "python-c1"), items.map { it.id })
    }

    @Test
    fun missingPackagesAreNamedOnTheCard() {
        val (rows, pythonStep) = pythonTurn("u1", "c1", "Error: the Python packages pandas, numpy are not installed. The chat shows...")

        val items = ChatItems.build(rows, listOf(pythonStep), isRunning = false, pythonCard = noteCard, stepWords = englishStepWords)

        assertEquals("pandas,numpy", (items.last() as ChatItem.Note).text)
    }

    @Test
    fun onlyTheLastTurnGetsACard() {
        val (firstRows, firstStep) = pythonTurn("u1", "c1", pythonMissing)
        val laterRows = listOf(row("u2", "USER", "thanks"), row("a3", "ASSISTANT", "You're welcome."))

        val items = ChatItems.build(firstRows + laterRows, listOf(firstStep), isRunning = false, pythonCard = noteCard, stepWords = englishStepWords)

        assertTrue(items.none { item -> item.id.startsWith("python-") })
    }

    @Test
    fun otherRunCodeErrorsGetNoCard() {
        val (rows, pythonStep) = pythonTurn("u1", "c1", "Python stopped with an error.\nError:\nNameError")

        val items = ChatItems.build(rows, listOf(pythonStep), isRunning = false, pythonCard = noteCard, stepWords = englishStepWords)

        assertTrue(items.none { item -> item.id.startsWith("python-") })
    }

    private fun compaction(upToPosition: Long) =
        CompactionEntity("s1", "t", upToPosition, "## Goal\nPlan a trip", createdAtMillis = 0, model = null, costUsd = null)

    @Test
    fun aSummaryDividerSitsWhereTheSummarisedPartEnds() {
        val rows = listOf(
            row("u1", "USER", "one"),
            row("a1", "ASSISTANT", "first answer"),
            row("u2", "USER", "two"),
            row("a2", "ASSISTANT", "second answer"),
            row("u3", "USER", "three"),
            row("a3", "ASSISTANT", "third answer"),
        )

        // Positions 0 to 1 are summarised; the kept part starts with u2.
        val items = ChatItems.build(rows, emptyList(), isRunning = false, compaction = compaction(upToPosition = 1), stepWords = englishStepWords)

        assertEquals(listOf("u1", "a1", "summary-s1", "u2", "a2", "u3", "a3"), items.map { it.id })
        assertEquals(ChatItem.SummaryDivider("summary-s1", "## Goal\nPlan a trip"), items[2])
    }

    @Test
    fun noDividerWithoutASummary() {
        val rows = listOf(row("u1", "USER", "one"), row("a1", "ASSISTANT", "answer"))

        val items = ChatItems.build(rows, emptyList(), isRunning = false, compaction = null, stepWords = englishStepWords)

        assertTrue(items.none { item -> item is ChatItem.SummaryDivider })
    }

    @Test
    fun noDividerWhenTheSummaryCoversEveryShownMessage() {
        // After an edit deletes the kept turns, nothing follows the summarised part.
        val rows = listOf(row("u1", "USER", "one"), row("a1", "ASSISTANT", "answer"))

        val items = ChatItems.build(rows, emptyList(), isRunning = false, compaction = compaction(upToPosition = 1), stepWords = englishStepWords)

        assertTrue(items.none { item -> item is ChatItem.SummaryDivider })
    }
}
