package app.jonaki.ui

import app.jonaki.core.toolapi.SubagentLimitSettings
import app.jonaki.feature.chat.SubagentCostWarning
import app.jonaki.core.model.Role
import app.jonaki.core.toolapi.GeneratedImages
import app.jonaki.core.toolapi.GeneratedVideos
import app.jonaki.core.model.ToolCall
import app.jonaki.core.storage.CompactionEntity
import app.jonaki.core.storage.HistoryMapper
import app.jonaki.core.storage.MessageEntity
import app.jonaki.core.storage.StepEntity
import app.jonaki.core.storage.StepStatus
import app.jonaki.tools.runcode.InstallNeed
import app.jonaki.tools.runcode.InstallNeeds
import app.jonaki.core.agent.PromptBuilder
import app.jonaki.core.agent.AgentTypes
import app.jonaki.core.agent.SubagentEnding
import app.jonaki.core.agent.SubagentRunner
import app.jonaki.core.storage.SubagentEntity
import app.jonaki.core.storage.SubagentStatus
import app.jonaki.feature.chat.ApprovalPreviewUi
import app.jonaki.feature.chat.NotesBoardUi
import app.jonaki.feature.chat.RunNoteUi
import app.jonaki.feature.chat.SourceUi
import app.jonaki.feature.chat.SubagentUi
import app.jonaki.feature.chat.SubagentUiStatus
import app.jonaki.run.PendingApproval
import app.jonaki.feature.chat.ChatItem
import app.jonaki.feature.chat.StepUi
import app.jonaki.feature.chat.StepUiStatus
import app.jonaki.feature.chat.WorkingActivity
import app.jonaki.core.modelcatalog.ModelKey
import app.jonaki.feature.chat.MemoryLineAction
import app.jonaki.feature.chat.MemoryLineText
import app.jonaki.run.BackgroundModel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.URI

/**
 * Builds the chat list from saved rows. One user turn shows the user's
 * message, then one run block with every tool step of that turn, then the
 * assistant's text (D-024: Rail line steps inside the Firefly look).
 */
object ChatItems {
    /** Id of the working line shown at the end while a run is going (D-055). */
    const val WORKING_ID = "working"

    fun build(
        rows: List<MessageEntity>,
        steps: List<StepEntity>,
        isRunning: Boolean,
        /** Cards waiting for the user, oldest first. */
        pendingApprovals: List<PendingApproval> = emptyList(),
        /** Shown after an answer whose OpenRouter call fell back to the cheapest provider (D-030). */
        fallbackNote: String = "",
        /** The thread's subagents (M7); each shows as a row under the delegate step that started it (D-126). */
        subagents: List<SubagentEntity> = emptyList(),
        /** A model's display name from its "service:modelId" key, for a subagent's page; null when unknown. */
        modelNameOf: (modelKey: String) -> String? = { null },
        /**
         * Makes the install card when the last turn's run_code found Python or
         * its packages missing (plan M8 step 4); null shows no card, for
         * example after Not now.
         */
        pythonCard: (toolCallId: String, need: InstallNeed) -> ChatItem? = { _, _ -> null },
        /** The thread's newest summary; a divider marks where the part it covers ends. */
        compaction: CompactionEntity? = null,
        /**
         * The user's subagent limits: the rows' step and cost meters and the
         * delegate card's warning use them (D-138). Rows of earlier runs are
         * measured against today's limits, since a subagent's row keeps none.
         */
        subagentLimits: SubagentLimitSettings = SubagentLimitSettings(),
        /** Every subagent type, custom ones included; the delegate card names the highest cost cap among them. */
        subagentTypeNames: List<String> = AgentTypes.ALL.map { type -> type.name },
        /** Labels for the step track and approval cards, in the app's language. */
        stepWords: StepDetail.Words,
    ): List<ChatItem> {
        // Background usage rows only carry a cost; they would add it to a run's cost line.
        val visibleRows = rows.filter { row -> row.role != HistoryMapper.BACKGROUND_ROLE }
        // A memory call's row becomes a quiet line under the turn it followed (D-188).
        val memoryRows = rows.filter { row -> row.role == HistoryMapper.BACKGROUND_ROLE && row.text == BackgroundModel.PURPOSE_MEMORY && row.backgroundResult != null }
        val turns = splitIntoTurns(visibleRows)
        val stepsById = steps.filter { step -> step.subagentId == null }.associateBy { step -> step.toolCallId }
        val subagentSteps = steps.filter { step -> step.subagentId != null }.groupBy { step -> step.subagentId }
        val subagentsByParent = subagents.groupBy { subagent -> subagent.parentToolCallId }
        val subagentParts = SubagentParts(subagentsByParent, subagentSteps, modelNameOf, stepWords, subagentLimits)
        val items = mutableListOf<ChatItem>()
        val firstKeptTurn = compaction?.let { summary -> firstTurnAfter(turns, summary.upToPosition) }
        for ((index, turn) in turns.withIndex()) {
            val isLastTurn = index == turns.lastIndex
            if (compaction != null && index == firstKeptTurn) {
                items += ChatItem.SummaryDivider("summary-${compaction.id}", compaction.summaryText)
            }
            items += itemsForTurn(turn, stepsById, isRunning && isLastTurn, fallbackNote, subagentParts, stepWords, modelNameOf)
            val nextTurnPosition = turns.getOrNull(index + 1)?.first()?.position ?: Long.MAX_VALUE
            items += memoryLines(memoryRows, after = turn.last().position, before = nextTurnPosition)
            if (isLastTurn) {
                items += pythonCardFor(turn, stepsById, pythonCard)
                items += pendingApprovals.map { pending -> approvalCard(pending, stepWords, subagentLimits, subagentTypeNames) }
            }
        }
        val withRetry = markRetryableError(items, visibleRows, isRunning)
        // While an approval card waits, the user is the one to act, so nothing pulses.
        if (!isRunning || pendingApprovals.isNotEmpty()) {
            return withRetry
        }
        val runStartedAt = visibleRows.lastOrNull { row -> row.role == Role.USER.name }?.createdAtMillis ?: 0
        return withRetry + ChatItem.Working(WORKING_ID, activityOf(withRetry), runStartedAt)
    }

    /**
     * The turn's latest run_code call that failed for a missing Python or
     * missing packages. Only the last turn gets a card, so old turns stay
     * quiet once the user has moved on.
     */
    private fun pythonCardFor(
        turn: List<MessageEntity>,
        stepsById: Map<String, StepEntity>,
        pythonCard: (String, InstallNeed) -> ChatItem?,
    ): List<ChatItem> {
        val step = turn
            .filter { row -> row.role == Role.ASSISTANT.name }
            .flatMap { row -> HistoryMapper.toolCallsFromJson(row.toolCallsJson) }
            .mapNotNull { call -> stepsById[call.id] }
            .filter { candidate -> candidate.toolName == RUN_CODE_TOOL && candidate.status == StepStatus.FAILED.name }
            .lastOrNull { candidate -> InstallNeeds.of(candidate.resultText.orEmpty()) != null }
            ?: return emptyList()
        val need = InstallNeeds.of(step.resultText.orEmpty()) ?: return emptyList()
        return listOfNotNull(pythonCard(step.toolCallId, need))
    }

    /** Only the thread's own agent asks; a card says what the call will do. */
    private fun approvalCard(
        pending: PendingApproval,
        stepWords: StepDetail.Words,
        subagentLimits: SubagentLimitSettings,
        subagentTypeNames: List<String>,
    ): ChatItem.Approval {
        val description = StepDetail.of(pending.toolCall.toolName, pending.toolCall.argumentsJson, stepWords).approvalText.orEmpty()
        return ChatItem.Approval(
            pending.toolCall.id,
            pending.toolName,
            description,
            offersThreadAllowance = pending.offersThreadAllowance,
            afterOutsideContent = pending.afterOutsideContent,
            subagentsAfter = pending.subagentsAfter,
            costWarning = costWarningFor(pending.subagentsAfter, subagentLimits, subagentTypeNames),
            preview = approvalPreviewOf(pending.toolName, pending.toolCall.argumentsJson),
        )
    }

    /** The text an edit_file or write_file call changes; null for other tools and for arguments that cannot be read (D-194). */
    private fun approvalPreviewOf(toolName: String, argumentsJson: String): ApprovalPreviewUi? {
        val arguments = runCatching { Json.parseToJsonElement(argumentsJson) as? JsonObject }.getOrNull() ?: return null
        return when (toolName) {
            EDIT_FILE_TOOL -> editPreviewOf(arguments)
            WRITE_FILE_TOOL -> writePreviewOf(arguments)
            else -> null
        }
    }

    /** Several edits join their old texts and their new texts, each group separated by a blank line. */
    private fun editPreviewOf(arguments: JsonObject): ApprovalPreviewUi? {
        val edits = arguments["edits"] as? JsonArray ?: return null
        val removed = mutableListOf<String>()
        val added = mutableListOf<String>()
        for (edit in edits) {
            val editObject = edit as? JsonObject ?: return null
            removed += stringOf(editObject["old_text"]) ?: return null
            added += stringOf(editObject["new_text"]) ?: return null
        }
        if (removed.isEmpty()) {
            return null
        }
        return ApprovalPreviewUi(
            removed = previewLinesOf(removed.joinToString("\n\n")),
            added = previewLinesOf(added.joinToString("\n\n")),
        )
    }

    /** A new file removes nothing; its content is all added. */
    private fun writePreviewOf(arguments: JsonObject): ApprovalPreviewUi? {
        val content = stringOf(arguments["content"]) ?: return null
        return ApprovalPreviewUi(removed = "", added = previewLinesOf(content))
    }

    private fun stringOf(element: JsonElement?): String? = (element as? JsonPrimitive)?.takeIf { primitive -> primitive.isString }?.content

    /** The first lines of [text], with "…" as a last line when more were cut. */
    private fun previewLinesOf(text: String): String {
        val lines = text.trimEnd('\n').lines()
        if (lines.size <= PREVIEW_MAX_LINES) {
            return lines.joinToString("\n")
        }
        return (lines.take(PREVIEW_MAX_LINES) + "…").joinToString("\n")
    }

    /**
     * Only a delegate card that takes the message above the user's cap says so
     * (D-137, D-138). The cost shown is the highest cap of any type, since the
     * card cannot know which types the call names.
     */
    private fun costWarningFor(subagentsAfter: Int?, limits: SubagentLimitSettings, typeNames: List<String>): SubagentCostWarning? {
        if (subagentsAfter == null || subagentsAfter <= limits.maxPerMessage) {
            return null
        }
        val highestCents = limits.highestCostCapCents(typeNames)
        return SubagentCostWarning(above = limits.maxPerMessage, costCapUsd = highestCents / 100.0)
    }

    /** A running tool wins, then text being written; anything else is thinking. */
    private fun activityOf(items: List<ChatItem>): WorkingActivity {
        val runningStep = items.filterIsInstance<ChatItem.Run>()
            .flatMap { run -> run.steps }
            .lastOrNull { step -> step.status == StepUiStatus.RUNNING }
        if (runningStep != null) {
            return WorkingActivity.Tool(runningStep.toolName)
        }
        val isWriting = items.any { item -> item is ChatItem.AssistantMessage && item.isStreaming }
        return if (isWriting) WorkingActivity.Writing else WorkingActivity.Thinking
    }

    /**
     * The index of the first turn the summary does not cover, or null when it
     * covers all of them or none: a divider at the top or bottom marks nothing.
     */
    private fun firstTurnAfter(turns: List<List<MessageEntity>>, upToPosition: Long): Int? {
        val index = turns.indexOfFirst { turn -> turn.first().position > upToPosition }
        if (index <= 0) {
            return null
        }
        return index
    }

    private fun splitIntoTurns(rows: List<MessageEntity>): List<List<MessageEntity>> {
        val turns = mutableListOf<MutableList<MessageEntity>>()
        for (row in rows) {
            if (row.role == Role.USER.name || turns.isEmpty()) {
                turns += mutableListOf<MessageEntity>()
            }
            turns.last() += row
        }
        return turns
    }

    private fun itemsForTurn(
        turn: List<MessageEntity>,
        stepsById: Map<String, StepEntity>,
        isActiveTurn: Boolean,
        fallbackNote: String,
        subagentParts: SubagentParts,
        stepWords: StepDetail.Words,
        modelNameOf: (String) -> String?,
    ): List<ChatItem> {
        val items = mutableListOf<ChatItem>()
        val turnId = turn.first().id
        val userRow = turn.first().takeIf { it.role == Role.USER.name }
        if (userRow != null) {
            items += ChatItem.UserMessage(userRow.id, PromptBuilder.userTextOf(userRow.text))
        }
        val turnSteps = turn
            .filter { row -> row.role == Role.ASSISTANT.name }
            .flatMap { row -> HistoryMapper.toolCallsFromJson(row.toolCallsJson) }
            .mapNotNull { call -> stepsById[call.id] }
            .sortedBy { step -> step.startedAtMillis }
        val turnSubagents = turnSteps.flatMap { step -> subagentParts.byParent[step.toolCallId].orEmpty() }
        val subagentRows = turnSubagents.map { subagent -> subagentParts.uiOf(subagent, turnSubagents) }
        val hasRun = turnSteps.isNotEmpty()
        if (hasRun) {
            // The turn's cost is only final once the run has ended.
            val turnCost = if (isActiveTurn) null else costOf(turn, turnSubagents)
            items += ChatItem.Run(
                "run-$turnId",
                turnSteps.map { step -> stepUi(step, stepWords) },
                isActive = isActiveTurn,
                costUsd = turnCost,
                subagents = subagentRows,
                notes = runNotesOf(turn, stepsById, isActiveTurn),
            )
        }
        // A writer subagent's artifacts open from the chat like the thread agent's own.
        val stepsOfTurn = turnSteps + turnSubagents.flatMap { subagent -> subagentParts.stepsOf(subagent) }
        items += artifactsShown(stepsOfTurn, turnId)
        items += generatedImagesShown(turnSteps, turnId)
        items += generatedVideosShown(turnSteps, turnId)
        items += skillProposalLines(turnSteps)
        for (row in turn) {
            when (row.role) {
                Role.ASSISTANT.name -> items += if (hasRun) answerItemsInRun(row, isActiveTurn) else assistantItems(row, isActiveTurn)
                HistoryMapper.ERROR_ROLE -> items += errorItem(row, modelNameOf)
            }
            if (row.routingFallback == true && fallbackNote.isNotEmpty()) {
                items += ChatItem.Note("note-${row.id}", fallbackNote)
            }
        }
        // Under the final answer, once the run has ended (D-126).
        if (!isActiveTurn && subagentRows.isNotEmpty()) {
            items += ChatItem.SubagentWork("work-$turnId", subagentRows, notesBoardsOf(subagentRows))
        }
        // The sources show once the run has ended, like its cost (D-194).
        if (isActiveTurn) {
            return items
        }
        return withSourcesOnLastAnswer(items, sourcesOf(turnSteps))
    }

    /** The turn's last answer gets the sources; a turn with no answer text keeps none. */
    private fun withSourcesOnLastAnswer(items: List<ChatItem>, sources: List<SourceUi>): List<ChatItem> {
        val lastAnswerIndex = items.indexOfLast { item -> item is ChatItem.AssistantMessage }
        if (lastAnswerIndex < 0 || sources.isEmpty()) {
            return items
        }
        val answer = items[lastAnswerIndex] as ChatItem.AssistantMessage
        return items.toMutableList().also { list -> list[lastAnswerIndex] = answer.copy(sources = sources) }
    }

    /**
     * The web pages the turn read, one chip per site, in the order they were read
     * (D-194). A read that did not finish, or an address that is not a web
     * address, gives no source.
     */
    private fun sourcesOf(turnSteps: List<StepEntity>): List<SourceUi> {
        val sources = mutableListOf<SourceUi>()
        for (step in turnSteps) {
            if (step.toolName != WEB_FETCH_TOOL || step.status != "DONE") {
                continue
            }
            val url = urlOf(step.argumentsJson) ?: continue
            val site = siteOf(url) ?: continue
            if (sources.none { source -> source.host == site }) {
                sources += SourceUi(url, site)
            }
        }
        return sources.take(MAX_SOURCES)
    }

    /** The host of an http or https address without its "www.", or null for any other address. */
    private fun siteOf(url: String): String? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        if (uri.scheme != "http" && uri.scheme != "https") {
            return null
        }
        return uri.host?.removePrefix("www.")
    }

    /** One board per delegate call whose subagents posted notes; its path follows from the call's id. */
    private fun notesBoardsOf(subagents: List<SubagentUi>): List<NotesBoardUi> =
        subagents
            .groupBy { subagent -> subagent.delegateStepId }
            .map { (delegateStepId, group) ->
                NotesBoardUi(SubagentRunner.notesBoardPath(delegateStepId), notes = group.sumOf { subagent -> subagent.notesPosted })
            }
            .filter { board -> board.notes > 0 }

    /** The reasoning block, then the answer text, of one assistant row, for a turn without a run. */
    private fun assistantItems(row: MessageEntity, isActiveTurn: Boolean): List<ChatItem> {
        val items = mutableListOf<ChatItem>()
        val reasoning = row.reasoningText
        if (!reasoning.isNullOrBlank()) {
            // Reasoning stays open only until the answer text starts.
            items += ChatItem.Reasoning("reasoning-${row.id}", reasoning.trim(), isStreaming = isStillThinking(row, isActiveTurn))
        }
        val answer = answerOf(row, isActiveTurn)
        if (answer != null) {
            items += answer
        }
        return items
    }

    /**
     * In a turn with a run, a work row's words and a finished answer's reasoning
     * are in the run (D-194); only the answer text stays here, and reasoning that is still open.
     */
    private fun answerItemsInRun(row: MessageEntity, isActiveTurn: Boolean): List<ChatItem> {
        if (isWorkRow(row)) {
            return emptyList()
        }
        if (isStillThinking(row, isActiveTurn)) {
            return assistantItems(row, isActiveTurn)
        }
        return listOfNotNull(answerOf(row, isActiveTurn))
    }

    /** The answer text of one assistant row, or null while it has none. */
    private fun answerOf(row: MessageEntity, isActiveTurn: Boolean): ChatItem.AssistantMessage? {
        if (row.text.isBlank()) {
            return null
        }
        // Rows from before version 9, subagents and background calls have no first-text time to measure from.
        val awaitsFirstDraw = row.firstTextElapsedMillis != null && row.firstShownElapsedMillis == null
        return ChatItem.AssistantMessage(row.id, row.text, isStreaming = isActiveTurn && !row.isComplete, awaitsFirstDraw = awaitsFirstDraw)
    }

    /** Reasoning is still open: the turn runs, the row is not complete and no answer text has come yet. */
    private fun isStillThinking(row: MessageEntity, isActiveTurn: Boolean): Boolean =
        isActiveTurn && !row.isComplete && row.text.isEmpty()

    /** An assistant row that called tools; its words belong to the run, not to the answer (D-194). */
    private fun isWorkRow(row: MessageEntity): Boolean = HistoryMapper.toolCallsFromJson(row.toolCallsJson).isNotEmpty()

    /**
     * The notes the run shows, in row order (D-194). A work row's words go before
     * the first step its calls started; an answer's reasoning goes after the last step.
     */
    private fun runNotesOf(turn: List<MessageEntity>, stepsById: Map<String, StepEntity>, isActiveTurn: Boolean): List<RunNoteUi> {
        val notes = mutableListOf<RunNoteUi>()
        for (row in turn) {
            if (row.role != Role.ASSISTANT.name) {
                continue
            }
            val isWork = isWorkRow(row)
            if (!isWork && isStillThinking(row, isActiveTurn)) {
                continue
            }
            val beforeStepId = if (isWork) firstStepIdOf(row, stepsById) else null
            val reasoningNote = reasoningNoteOf(row, beforeStepId)
            if (reasoningNote != null) {
                notes += reasoningNote
            }
            if (isWork && row.text.isNotBlank()) {
                notes += RunNoteUi(row.id, row.text.trim(), isReasoning = false, beforeStepId = beforeStepId)
            }
        }
        return notes
    }

    private fun reasoningNoteOf(row: MessageEntity, beforeStepId: String?): RunNoteUi? {
        val reasoning = row.reasoningText
        if (reasoning.isNullOrBlank()) {
            return null
        }
        return RunNoteUi("reasoning-${row.id}", reasoning.trim(), isReasoning = true, beforeStepId = beforeStepId)
    }

    /** The step a work row's words lead to: its earliest started call; null while none of its calls has a step yet. */
    private fun firstStepIdOf(row: MessageEntity, stepsById: Map<String, StepEntity>): String? =
        HistoryMapper.toolCallsFromJson(row.toolCallsJson)
            .mapNotNull { call -> stepsById[call.id] }
            .minByOrNull { step -> step.startedAtMillis }
            ?.toolCallId

    /** One card per file the artifact tool showed in this turn, in the order first shown (D-047). */
    private fun artifactsShown(turnSteps: List<StepEntity>, turnId: String): List<ChatItem> {
        val paths = turnSteps
            .filter { step -> step.toolName == ARTIFACT_TOOL && step.status == "DONE" }
            .mapNotNull { step -> artifactPathOf(step.argumentsJson) }
            .distinct()
        return paths.map { path -> ChatItem.Artifact("artifact-$turnId-$path", path) }
    }

    /**
     * One picture per finished generate_image or generate_vector_image call;
     * the result's first line names the file. The tool decides the card: a
     * raster thumbnail or a drawn SVG.
     */
    private fun generatedImagesShown(turnSteps: List<StepEntity>, turnId: String): List<ChatItem> =
        turnSteps
            .filter { step -> step.status == "DONE" && step.toolName in GENERATED_IMAGE_TOOLS }
            .mapNotNull { step ->
                val path = GeneratedImages.pathIn(step.resultText.orEmpty()) ?: return@mapNotNull null
                if (step.toolName == GeneratedImages.VECTOR_TOOL_NAME) {
                    ChatItem.GeneratedVectorImage("vector-image-$turnId-${step.toolCallId}", path)
                } else {
                    ChatItem.GeneratedImage("image-$turnId-${step.toolCallId}", path)
                }
            }

    private val GENERATED_IMAGE_TOOLS = setOf(GeneratedImages.TOOL_NAME, GeneratedImages.VECTOR_TOOL_NAME)

    /**
     * One card per finished generate_video call whose result names a saved
     * file. A call that handed over a still-running job has no file line, so
     * it shows no card until a later job_id call collects the video.
     */
    private fun generatedVideosShown(turnSteps: List<StepEntity>, turnId: String): List<ChatItem> =
        turnSteps
            .filter { step -> step.toolName == GeneratedVideos.TOOL_NAME && step.status == "DONE" }
            .mapNotNull { step -> GeneratedVideos.pathIn(step.resultText.orEmpty())?.let { path -> step.toolCallId to path } }
            .map { (toolCallId, path) -> ChatItem.GeneratedVideo("video-$turnId-$toolCallId", path) }

    private fun artifactPathOf(argumentsJson: String): String? {
        val arguments = runCatching { Json.parseToJsonElement(argumentsJson) as? JsonObject }.getOrNull() ?: return null
        return (arguments["path"] as? JsonPrimitive)?.contentOrNull?.trim()?.removePrefix("./")
    }

    private fun urlOf(argumentsJson: String): String? {
        val arguments = runCatching { Json.parseToJsonElement(argumentsJson) as? JsonObject }.getOrNull() ?: return null
        return stringOf(arguments["url"])
    }

    private const val ARTIFACT_TOOL = "artifact"
    private const val WEB_FETCH_TOOL = "web_fetch"

    /** A phone screen has room for one row of about this many site chips; more would push the answer down (D-194). */
    private const val MAX_SOURCES = 5
    private const val EDIT_FILE_TOOL = "edit_file"
    private const val WRITE_FILE_TOOL = "write_file"

    /** A phone screen has room for about this many preview lines; more would push the buttons off it (D-194). */
    private const val PREVIEW_MAX_LINES = 12

    /** Its steps open the code sheet (D-090) and its install errors show the Python card (D-094). */
    private const val RUN_CODE_TOOL = "run_code"
    private const val PROPOSE_SKILL_TOOL = "propose_skill"

    /** The turn's own model calls plus its subagents', whose usage rows are hidden. */
    private fun costOf(turn: List<MessageEntity>, subagents: List<SubagentEntity>): Double? {
        val costs = turn.mapNotNull { row -> row.costUsd } + subagents.mapNotNull { subagent -> subagent.costUsd }
        return if (costs.isEmpty()) null else costs.sum()
    }

    /** The thread's subagents with their steps, turned into rows. */
    private class SubagentParts(
        val byParent: Map<String, List<SubagentEntity>>,
        private val stepsBySubagent: Map<String?, List<StepEntity>>,
        private val modelNameOf: (String) -> String?,
        private val stepWords: StepDetail.Words,
        private val limits: SubagentLimitSettings,
    ) {
        fun stepsOf(subagent: SubagentEntity): List<StepEntity> =
            stepsBySubagent[subagent.id].orEmpty().sortedBy { step -> step.startedAtMillis }

        fun uiOf(subagent: SubagentEntity, sameTurn: List<SubagentEntity>): SubagentUi {
            val siblings = sameTurn.count { other -> other.parentToolCallId == subagent.parentToolCallId }
            // The same names the delegate result uses: "researcher", or "researcher 2" among several.
            val label = if (siblings > 1) "${subagent.agentType} ${subagent.orderInCall + 1}" else subagent.agentType
            val steps = stepsOf(subagent)
            val budget = limits.budgetFor(subagent.agentType)
            return SubagentUi(
                id = subagent.id,
                label = label,
                delegateStepId = subagent.parentToolCallId,
                task = subagent.task,
                modelName = subagent.model?.let { key -> modelNameOf(key) ?: key.substringAfter(':') },
                status = SubagentUiStatus.entries.firstOrNull { it.name == subagent.status } ?: SubagentUiStatus.STOPPED,
                steps = steps.map { step -> stepUi(step, stepWords) },
                costUsd = subagent.costUsd,
                latestText = subagent.latestText,
                answer = subagent.resultText,
                startedAtMillis = subagent.startedAtMillis,
                finishedAtMillis = subagent.finishedAtMillis,
                filesWritten = filesWrittenBy(steps),
                notesPosted = steps.count(::isNotePosted),
                stepLimit = budget.toolSteps,
                costLimitUsd = budget.costCapUsd,
                failure = failureOf(subagent),
                timeLimitMinutes = budget.minutes,
            )
        }

        /** Only a failed subagent has one; older rows carry none and read as null. */
        private fun failureOf(subagent: SubagentEntity): String? =
            if (subagent.status == SubagentStatus.FAILED.name) SubagentEnding.failureOf(subagent.resultText) else null

        /** Files it wrote, edited or showed, in the order first touched; a denied or failed call wrote nothing. */
        private fun filesWrittenBy(steps: List<StepEntity>): List<String> =
            steps
                .filter { step -> step.toolName in FILE_WRITING_TOOLS && step.status == StepStatus.DONE.name }
                .mapNotNull { step -> artifactPathOf(step.argumentsJson) }
                .distinct()

        private fun isNotePosted(step: StepEntity): Boolean {
            if (step.toolName != NOTES_TOOL || step.status != StepStatus.DONE.name) {
                return false
            }
            val arguments = runCatching { Json.parseToJsonElement(step.argumentsJson) as? JsonObject }.getOrNull() ?: return false
            return (arguments["action"] as? JsonPrimitive)?.contentOrNull == "post"
        }
    }

    /** Tools whose "path" names a file the call wrote. */
    private val FILE_WRITING_TOOLS = setOf("write_file", "edit_file", ARTIFACT_TOOL)

    private const val NOTES_TOOL = "notes"

    private fun stepUi(step: StepEntity, stepWords: StepDetail.Words): StepUi {
        val detail = StepDetail.of(step.toolName, step.argumentsJson, stepWords)
        val status = StepUiStatus.entries.firstOrNull { it.name == step.status } ?: StepUiStatus.STOPPED
        val finished = step.finishedAtMillis
        return StepUi(
            id = step.toolCallId,
            toolName = step.toolName,
            status = status,
            detail = detail.target.orEmpty(),
            query = detail.query,
            durationMillis = if (finished == null) null else finished - step.startedAtMillis,
            startedAtMillis = step.startedAtMillis,
            opensDetail = step.toolName == RUN_CODE_TOOL,
            promptDetail = detail.prompt,
            guardNote = step.guardNote,
        )
    }

    /** A failure the provider could name gets a card with the raw answer folded away (D-189); any other error stays a plain line. */
    private fun errorItem(row: MessageEntity, modelNameOf: (String) -> String?): ChatItem {
        if (row.errorDetails == null && row.suggestedModelKey == null) {
            return ChatItem.Error(row.id, row.text, canRetry = false)
        }
        val suggestedKey = row.suggestedModelKey
        return ChatItem.ErrorCard(
            id = row.id,
            text = row.text,
            details = row.errorDetails,
            suggestedModelKey = suggestedKey,
            suggestedModelName = suggestedKey?.let { key -> modelNameOf(key) ?: ModelKey.modelOf(key) },
        )
    }

    /** The memory calls that ran between this turn's end and the next turn's start, as quiet lines (D-188). */
    private fun memoryLines(memoryRows: List<MessageEntity>, after: Long, before: Long): List<ChatItem> =
        memoryRows
            .filter { row -> row.position > after && row.position < before }
            .mapNotNull { row ->
                val text = MemoryLineText.from(row.backgroundResult) ?: return@mapNotNull null
                val action = if (text.startsWith(MemoryLineText.NOT_UPDATED_PREFIX)) MemoryLineAction.FIX else MemoryLineAction.SEE
                ChatItem.MemoryLine("memory-${row.id}", text, action)
            }

    /** One line per skill the model proposed in this turn, so the user need not find the Skills screen (D-188). */
    private fun skillProposalLines(turnSteps: List<StepEntity>): List<ChatItem> =
        turnSteps
            .filter { step -> step.toolName == PROPOSE_SKILL_TOOL && step.status == StepStatus.DONE.name }
            .mapNotNull { step ->
                val name = runCatching { (Json.parseToJsonElement(step.argumentsJson) as? JsonObject)?.get("name") as? JsonPrimitive }
                    .getOrNull()?.content?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                ChatItem.SkillProposalLine("skill-${step.toolCallId}", name)
            }

    /** Retry re-runs the saved history, so it only makes sense on a final error while idle. */
    private fun markRetryableError(items: List<ChatItem>, rows: List<MessageEntity>, isRunning: Boolean): List<ChatItem> {
        val lastRow = rows.lastOrNull() ?: return items
        if (isRunning || lastRow.role != HistoryMapper.ERROR_ROLE) {
            return items
        }
        return items.map { item ->
            if (item is ChatItem.Error && item.id == lastRow.id) item.copy(canRetry = true) else item
        }
    }
}
