package app.jonaki.feature.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.jonaki.core.ui.ApprovalModeChoice
import app.jonaki.core.ui.ApprovalModeOptions
import app.jonaki.core.ui.JonakiIcons
import app.jonaki.core.ui.approvalModeLabel
import app.jonaki.core.ui.ThinkingChoice
import app.jonaki.core.ui.JonakiTheme
import app.jonaki.core.ui.DotStyle
import app.jonaki.core.ui.GlowDot
import app.jonaki.core.ui.MarkdownText
import app.jonaki.core.ui.MonospaceFamily
import app.jonaki.core.ui.UsageFormat
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    state: ChatUiState,
    onBack: () -> Unit,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    /** The cancel mark on a queued message. */
    onCancelQueued: (queuedId: String) -> Unit = {},
    /** The edit mark on a queued message: its text goes back into the field. */
    onEditQueued: (queuedId: String) -> Unit = {},
    onApprovalChoice: (approvalId: String, choice: ApprovalChoice) -> Unit,
    onRetry: (errorId: String) -> Unit,
    onWebSearchChange: (enabled: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    /** A scoped model was picked in the model sheet; it applies from the next message. */
    onModelSelect: (modelKey: String) -> Unit = {},
    /** An image model was picked in the model sheet; generate_image uses it from the next call in this thread. */
    onImageModelSelect: (modelKey: String) -> Unit = {},
    /** A video model was picked in the model sheet; generate_video uses it from the next call in this thread (D-196). */
    onVideoModelSelect: (modelKey: String) -> Unit = {},
    /** "Edit list" in the model sheet: open the models in Settings. */
    onEditModels: () -> Unit = {},
    /** Rename in the overflow menu: the app shows the rename dialog. */
    onRename: () -> Unit = {},
    /** Memory in the overflow menu: the app opens this thread's memory screen. */
    onOpenMemory: () -> Unit = {},
    /** Skills in the overflow menu: the app opens this thread's skill switches. */
    onOpenSkills: () -> Unit = {},
    /** An artifact card was tapped: the app opens the viewer for that path. */
    onOpenArtifact: (path: String) -> Unit = {},
    /** Save under a generated image: the app copies the file to Downloads. */
    onSaveImage: (path: String) -> Unit = {},
    /** Share under a generated image: the app opens the share sheet. */
    onShareImage: (path: String) -> Unit = {},
    /** A message to show first instead of the end, when opened from a memory fact's source. */
    focusMessageId: String? = null,
    /** Files in the + sheet: the app opens the system file picker. */
    onAttach: () -> Unit = {},
    /** Camera in the + sheet: the app opens the system camera app. */
    onTakePhoto: () -> Unit = {},
    /** Photos in the + sheet: the app opens its gallery, or the system photo picker without access (D-086). */
    onPickPhotos: () -> Unit = {},
    /** The close mark on an attachment chip. */
    onRemoveAttachment: (attachmentId: String) -> Unit = {},
    /** Edit under a sent prompt: the app puts its text in the field and marks it as editing. */
    onEditMessage: (messageId: String, text: String) -> Unit = { _, _ -> },
    /** The close mark on the editing banner. */
    onCancelEdit: () -> Unit = {},
    /** A thinking level picked for this thread in the model sheet (D-057). */
    onThinkingChange: (ThinkingChoice) -> Unit = {},
    /** Style and persona in the overflow menu: the app shows [ThreadStyleSheet] (D-107 to D-109). */
    onOpenStyle: () -> Unit = {},
    /** Keep on the incognito banner: the thread becomes a regular one (D-111). */
    onKeepThread: () -> Unit = {},
    /** An approval mode picked for this thread in the chip's sheet; null follows Settings (D-058). */
    onApprovalModeChange: (ApprovalModeChoice?) -> Unit = {},
    /** "Withdraw" in the chip's sheet: every tool asks again by the mode. */
    onWithdrawAllowAll: () -> Unit = {},
    /** The Safety check switch in the approvals sheet; applies to this thread only. */
    onSafetyCheckChange: (Boolean) -> Unit = {},
    /** The action on a memory line (See, Why or Fix): the app opens Memory, the memory log or Settings. */
    onMemoryLine: () -> Unit = {},
    /** Use <model> on an error card: the app switches this thread to that model. */
    onUseModel: (modelKey: String) -> Unit = {},
    /** Set up in the "No model yet" block: the app opens the setup of services and keys. */
    onSetUp: () -> Unit = {},
    /** The ring pill: the app works out [ChatUiState.context] for the sheet; null leaves the pill without a tap. */
    onOpenContext: (() -> Unit)? = null,
    /** A run_code step was tapped: the app fills [ChatUiState.codeRun] for the code sheet (D-090). */
    onOpenStep: (stepId: String) -> Unit = {},
    onCloseCodeRun: () -> Unit = {},
    /** A file the program saved was tapped in the code sheet. */
    onOpenFile: (path: String) -> Unit = {},
    /** A button on the Python install card (plan M8 step 4). */
    onPythonCard: (card: ChatItem.PythonInstall, action: PythonCardAction) -> Unit = { _, _ -> },
    /**
     * The subagent whose page is open, or null (D-126). The app holds it, so
     * the page is still open after a file viewer it opened is closed.
     */
    openSubagentId: String? = null,
    onOpenSubagent: (subagentId: String?) -> Unit = {},
    /** Stop on a subagent's page; null hides it. */
    onStopSubagent: ((subagentId: String) -> Unit)? = null,
    /**
     * Called from the draw pass while an answer awaits its first draw, possibly
     * more than once; the app keeps the first call's time for the request log (D-132).
     */
    onAnswerDrawn: (messageId: String) -> Unit = {},
    /** The media button or a row of its menu was tapped; [selected] is the kind that is on afterwards, null for off. */
    onMediaModeChange: (selected: MediaKind?) -> Unit = {},
    /** A model or a setting was chosen in the settings sheet of the kind that is on. */
    onMediaSettingChange: (MediaSettingChange) -> Unit = {},
    /** The app keeps the list's position while a file viewer opened from the chat is in front. */
    listState: LazyListState = rememberLazyListState(),
) {
    // Which sheet is open is screen-local: it needs no data the app doesn't already pass in.
    var openSheet by rememberSaveable { mutableStateOf(ChatSheet.NONE) }
    var openWorkId by rememberSaveable { mutableStateOf<String?>(null) }
    Box(modifier) {
        Scaffold(
            contentWindowInsets = WindowInsets(0),
            topBar = {
                Column {
                    ChatTopBar(
                        state = state,
                        onBack = onBack,
                        onRename = onRename,
                        onOpenMemory = onOpenMemory,
                        onOpenSkills = onOpenSkills,
                        onOpenStyle = onOpenStyle,
                        onModelClick = { openSheet = ChatSheet.MODEL },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    if (state.incognito) {
                        // A thread that has no message yet does not exist, so there is nothing to keep.
                        IncognitoBanner(onKeep = if (state.title.isNotBlank()) onKeepThread else null)
                    }
                }
            },
            bottomBar = {
                Column(Modifier.navigationBarsPadding().imePadding()) {
                    val status = state.status
                    if (status != null) {
                        StatusStrip(
                            status = status,
                            onCostClick = if (state.usage == null) null else ({ openSheet = ChatSheet.USAGE }),
                            webSearchEnabled = state.webSearchEnabled,
                            onWebSearchChange = onWebSearchChange,
                            onContextClick = onOpenContext?.let { openContext ->
                                {
                                    openSheet = ChatSheet.CONTEXT
                                    openContext()
                                }
                            },
                            approvalMode = state.threadApprovalMode ?: state.defaultApprovalMode,
                            allowAllInThread = state.allowAllInThread,
                            onApprovalClick = { openSheet = ChatSheet.APPROVALS },
                            mediaMode = state.mediaMode,
                            onMediaModeChange = onMediaModeChange,
                        )
                    }
                    if (state.attachments.isNotEmpty()) {
                        AttachmentChips(state.attachments, onRemoveAttachment)
                    }
                    if (state.editingMessageId != null) {
                        EditingBanner(onCancelEdit)
                    }
                    for (queued in state.queuedMessages) {
                        key(queued.id) {
                            QueuedMessageRow(
                                queued,
                                onEdit = { onEditQueued(queued.id) },
                                onCancel = { onCancelQueued(queued.id) },
                            )
                        }
                    }
                    val mediaMode = state.mediaMode
                    if (mediaMode?.selected != null) {
                        MediaDetailsLine(mediaMode, onOpenSettings = { openSheet = ChatSheet.MEDIA })
                    }
                    if (!state.hasModel) {
                        NoModelBlock(onSetUp)
                    } else Composer(
                        draft = state.draft,
                        canSend = state.draft.isNotBlank() || state.attachments.isNotEmpty(),
                        mediaKind = mediaMode?.selected,
                        isRunning = state.isRunning,
                        onDraftChange = onDraftChange,
                        onSend = onSend,
                        onStop = onStop,
                        onAttach = onAttach,
                        onTakePhoto = onTakePhoto,
                        onPickPhotos = onPickPhotos,
                    )
                }
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                if (state.items.isEmpty()) {
                    if (!state.isLoading) {
                        EmptyChatGreeting()
                    }
                } else {
                    MessageList(
                        listState = listState,
                        items = state.items,
                        onApprovalChoice = onApprovalChoice,
                        onRetry = onRetry,
                        focusMessageId = focusMessageId,
                        onOpenArtifact = onOpenArtifact,
                        onSaveImage = onSaveImage,
                        onShareImage = onShareImage,
                        onPlayVideo = onOpenFile,
                        onOpenStep = onOpenStep,
                        // Editing while the agent works would change the history under the run.
                        onEditMessage = if (state.isRunning) null else onEditMessage,
                        onPythonCard = onPythonCard,
                        canTryAgain = !state.isRunning,
                        onOpenSubagent = { subagentId -> onOpenSubagent(subagentId) },
                        onOpenWork = { workId -> openWorkId = workId },
                        onAnswerDrawn = onAnswerDrawn,
                        onMemoryLine = onMemoryLine,
                        onOpenSkills = onOpenSkills,
                        onUseModel = onUseModel,
                    )
                }
            }
        }
        val codeRun = state.codeRun
        if (codeRun != null) {
            CodeRunSheet(codeRun, onOpenFile = onOpenFile, onDismiss = onCloseCodeRun)
        }
        val usage = state.usage
        when {
            openSheet == ChatSheet.MODEL -> ModelSheet(
                choices = state.modelChoices,
                selectedKey = state.selectedModelKey,
                imageChoices = state.imageModelChoices,
                selectedImageKey = state.selectedImageModelKey,
                selectedVectorImageKey = state.selectedVectorImageModelKey,
                onSelectImage = { modelKey ->
                    openSheet = ChatSheet.NONE
                    onImageModelSelect(modelKey)
                },
                videoChoices = state.videoModelChoices,
                selectedVideoKey = state.selectedVideoModelKey,
                onSelectVideo = { modelKey ->
                    openSheet = ChatSheet.NONE
                    onVideoModelSelect(modelKey)
                },
                thinking = state.threadThinking,
                onThinkingChange = onThinkingChange,
                onSelect = { modelKey ->
                    openSheet = ChatSheet.NONE
                    onModelSelect(modelKey)
                },
                onEditModels = {
                    openSheet = ChatSheet.NONE
                    onEditModels()
                },
                onDismiss = { openSheet = ChatSheet.NONE },
            )
            openSheet == ChatSheet.USAGE && usage != null -> UsageSheet(usage, onDismiss = { openSheet = ChatSheet.NONE })
            openSheet == ChatSheet.CONTEXT -> ContextSheet(state.context, onDismiss = { openSheet = ChatSheet.NONE })
            openSheet == ChatSheet.APPROVALS -> ApprovalSheet(
                threadMode = state.threadApprovalMode,
                defaultMode = state.defaultApprovalMode,
                allowAllInThread = state.allowAllInThread,
                safetyCheckOn = state.safetyCheckOn,
                safetyCheckAvailable = state.safetyCheckAvailable,
                safetyCheckOffInSettings = state.safetyCheckOffInSettings,
                safetyCheckGuardName = state.safetyCheckGuardName,
                safetyCheckGuardProvider = state.safetyCheckGuardProvider,
                onSafetyCheckChange = onSafetyCheckChange,
                onSelect = { choice ->
                    openSheet = ChatSheet.NONE
                    onApprovalModeChange(choice)
                },
                onWithdrawAllowAll = {
                    openSheet = ChatSheet.NONE
                    onWithdrawAllowAll()
                },
                onDismiss = { openSheet = ChatSheet.NONE },
            )
            openSheet == ChatSheet.MEDIA -> {
                val mediaMode = state.mediaMode
                val mediaKind = mediaMode?.selected
                val mediaSettings = mediaMode?.settings
                if (mediaMode == null || mediaKind == null || mediaSettings == null) {
                    // The mode was switched off (a send, a run starting) while the sheet was open.
                    SideEffect { openSheet = ChatSheet.NONE }
                } else {
                    MediaSettingsSheet(
                        kind = mediaKind,
                        settings = mediaSettings,
                        priceText = MediaMode.priceOf(mediaMode, stringResource(R.string.chat_media_price_unknown)),
                        onChange = onMediaSettingChange,
                        onAddModel = {
                            openSheet = ChatSheet.NONE
                            onEditModels()
                        },
                        onDismiss = { openSheet = ChatSheet.NONE },
                    )
                }
            }
        }
        val openWork = state.items.firstOrNull { item -> item.id == openWorkId } as? ChatItem.SubagentWork
        if (openWork != null) {
            SubagentWorkSheet(
                work = openWork,
                onOpenSubagent = { subagentId ->
                    openWorkId = null
                    onOpenSubagent(subagentId)
                },
                onOpenFile = onOpenFile,
                onDismiss = { openWorkId = null },
            )
        }
        // Drawn over the chat, which stays composed underneath, so Back finds it at the same place.
        val subagents = state.items.filterIsInstance<ChatItem.Run>().flatMap { run -> run.subagents }
        val openSubagent = subagents.firstOrNull { subagent -> subagent.id == openSubagentId }
        if (openSubagent != null) {
            SubagentPage(
                subagent = openSubagent,
                siblings = subagents.filter { subagent -> subagent.delegateStepId == openSubagent.delegateStepId },
                onSelect = { subagentId -> onOpenSubagent(subagentId) },
                onBack = { onOpenSubagent(null) },
                onOpenFile = onOpenFile,
                onOpenStep = onOpenStep,
                onStop = onStopSubagent,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

private enum class ChatSheet {
    NONE,
    MODEL,
    USAGE,
    APPROVALS,
    CONTEXT,
    MEDIA,
}

/**
 * The model's short name and service under the thread title. The title and this line together are
 * the button that opens the model sheet (see [ChatTopBar]), so the line itself takes no tap.
 * The text gives way before the arrow does, so the arrow stays whole at any width (D-029).
 */
@Composable
private fun ModelLine(modelName: String, serviceName: String?, isRunning: Boolean) {
    val description = stringResource(R.string.chat_status_model, modelName)
    val shortName = ModelShortName.of(modelName)
    val lineText = if (serviceName.isNullOrBlank()) shortName else "$shortName · $serviceName"
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            // The dot keeps room around itself for its glow; this puts the dot itself under the title's first letter.
            .offset(x = -GlowDotInset)
            .heightIn(min = ModelLineHeight)
            .clearAndSetSemantics { contentDescription = description },
    ) {
        // The dot glows while this thread's agent works, like the thread list's dot.
        GlowDot(
            color = JonakiTheme.colors.live,
            style = if (isRunning) DotStyle.GLOWING else DotStyle.QUIET,
            dotSize = 8.dp,
        )
        Text(
            lineText,
            style = MaterialTheme.typography.labelMedium,
            color = JonakiTheme.colors.inkSoft,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 6.dp).weight(1f, fill = false),
        )
        Icon(
            Icons.Filled.ArrowDropDown,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
    }
}

/** Close under the 24 dp title line, so that the two read as one block inside the 64 dp bar. */
private val ModelLineHeight = 24.dp

/** How far the glow dot's own margin pushes the dot to the right of where its box starts. */
private val GlowDotInset = 4.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatTopBar(
    state: ChatUiState,
    onBack: () -> Unit,
    onRename: () -> Unit,
    onOpenMemory: () -> Unit,
    onOpenSkills: () -> Unit,
    onOpenStyle: () -> Unit,
    onModelClick: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    TopAppBar(
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.chat_back))
            }
        },
        // The model is a second line under the title (D-176); web search is a pill in the status strip (D-123).
        title = {
            val status = state.status
            // The title and the model line are one button, which gives the small line a 48 dp touch height.
            val opensModelSheet = if (status == null) {
                Modifier
            } else {
                // Not clipped: a clip would cut the dot's glow, which reaches past the block's left edge.
                Modifier.clickable(role = Role.Button, onClick = onModelClick)
            }
            Column(
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.heightIn(min = 48.dp).then(opensModelSheet),
            ) {
                // A new thread has no title yet; the model line then stands alone.
                if (state.title.isNotBlank()) {
                    Text(
                        state.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val selectedChoice = state.modelChoices.firstOrNull { choice -> choice.key == state.selectedModelKey }
                if (status != null) {
                    ModelLine(
                        modelName = status.modelName,
                        serviceName = selectedChoice?.serviceName,
                        isRunning = state.isRunning,
                    )
                }
            }
        },
        actions = {
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.chat_more))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    // A thread that has no message yet has no name to change.
                    if (state.title.isNotBlank()) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.chat_menu_rename)) },
                            onClick = {
                                menuOpen = false
                                onRename()
                            },
                        )
                        // An incognito thread uses no memory (D-111).
                        if (!state.incognito) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.chat_menu_memory)) },
                                onClick = {
                                    menuOpen = false
                                    onOpenMemory()
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.chat_menu_skills)) },
                            onClick = {
                                menuOpen = false
                                onOpenSkills()
                            },
                        )
                    }
                    // Shown before the first message too, so a new thread can start with a persona.
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.chat_menu_style)) },
                        onClick = {
                            menuOpen = false
                            onOpenStyle()
                        },
                    )
                }
            }
        },
    )
}

@Composable
private fun MessageList(
    listState: LazyListState,
    items: List<ChatItem>,
    onApprovalChoice: (String, ApprovalChoice) -> Unit,
    onRetry: (String) -> Unit,
    focusMessageId: String?,
    onOpenArtifact: (path: String) -> Unit,
    onSaveImage: (path: String) -> Unit,
    onShareImage: (path: String) -> Unit,
    onPlayVideo: (path: String) -> Unit,
    onOpenStep: (stepId: String) -> Unit,
    onEditMessage: ((messageId: String, text: String) -> Unit)?,
    onPythonCard: (ChatItem.PythonInstall, PythonCardAction) -> Unit,
    canTryAgain: Boolean,
    onOpenSubagent: (String) -> Unit,
    onOpenWork: (String) -> Unit,
    onAnswerDrawn: (String) -> Unit,
    onMemoryLine: () -> Unit,
    onOpenSkills: () -> Unit,
    onUseModel: (String) -> Unit,
) {
    // Follow the stream only while the user is at the bottom; scrolling up to
    // read earlier steps must not be undone by the next chunk.
    // This is read after the new items are laid out, so "at the bottom" allows
    // for the few rows one update adds (a run block replacing the caret plus an
    // approval card).
    val nearBottom by remember {
        derivedStateOf {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            lastVisible >= listState.layoutInfo.totalItemsCount - ROWS_ONE_UPDATE_CAN_ADD
        }
    }
    // A list the app kept while a file viewer was in front is already placed; only a new one jumps to the end.
    var openedAtBottom by remember { mutableStateOf(listState.firstVisibleItemIndex > 0) }
    // The working line is always last and never grows, so the newest few items are measured.
    val contentSignature = items.size to items.takeLast(ITEMS_THAT_GROW).sumOf(::contentLength)
    LaunchedEffect(contentSignature) {
        if (items.isEmpty()) {
            return@LaunchedEffect
        }
        val focusIndex = items.indexOfFirst { item -> item.id == focusMessageId }
        if (!openedAtBottom && focusIndex >= 0) {
            // Opened from a memory fact: show its source message, then follow the stream as usual.
            listState.scrollToItem(focusIndex)
            openedAtBottom = true
            return@LaunchedEffect
        }
        if (!openedAtBottom || nearBottom) {
            listState.scrollToItem(items.lastIndex, scrollOffset = Int.MAX_VALUE)
            openedAtBottom = true
        }
    }
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(items, key = { item -> item.id }) { item ->
            when (item) {
                is ChatItem.UserMessage -> Column {
                    UserMessageWithImages(item.text)
                    MessageActions(item.text, alignEnd = true, onEdit = onEditMessage?.let { edit -> { edit(item.id, item.text) } })
                }
                is ChatItem.AssistantMessage -> Column(Modifier.reportDraw(item.awaitsFirstDraw) { onAnswerDrawn(item.id) }) {
                    MarkdownText(item.markdown, showCaret = item.isStreaming)
                    if (!item.isStreaming && item.sources.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        SourceChips(item.sources)
                    }
                    if (!item.isStreaming) {
                        MessageActions(item.markdown, alignEnd = false, onEdit = null)
                    }
                }
                is ChatItem.Reasoning -> ReasoningBlock(item)
                is ChatItem.Working -> WorkingRow(item)
                is ChatItem.Run -> RunBlock(item, onOpenStep, onOpenSubagent = onOpenSubagent)
                is ChatItem.SubagentWork -> SubagentWorkRow(item, onOpenWork)
                is ChatItem.Approval -> ApprovalCard(item, onApprovalChoice)
                is ChatItem.Error -> ErrorRow(item, onRetry)
                is ChatItem.ErrorCard -> ErrorCardRow(item, onUseModel)
                is ChatItem.MemoryLine -> MemoryLineRow(item, onMemoryLine)
                is ChatItem.SkillProposalLine -> SkillProposalLineRow(item, onOpenSkills)
                is ChatItem.Note -> NoteRow(item)
                is ChatItem.Artifact -> ArtifactRow(item, onOpenArtifact)
                is ChatItem.GeneratedImage -> GeneratedImageCard(item.path, onSaveImage, onShareImage)
                is ChatItem.GeneratedVideo -> GeneratedVideoCard(item.path, onPlayVideo, onSaveImage, onShareImage)
                is ChatItem.GeneratedVectorImage -> GeneratedVectorImageCard(item.path, onSaveImage, onShareImage)
                is ChatItem.PythonInstall -> PythonInstallCard(item, canTryAgain, onPythonCard)
                is ChatItem.SummaryDivider -> SummaryDividerRow(item)
            }
        }
    }
}

private const val ROWS_ONE_UPDATE_CAN_ADD = 4

/**
 * Calls [onDrawn] each time the content is drawn while [enabled]. The draw pass
 * is the latest point the app sees before the frame goes to the screen, so the
 * request log's "Shown after" is measured to it (D-132).
 */
private fun Modifier.reportDraw(enabled: Boolean, onDrawn: () -> Unit): Modifier {
    if (!enabled) {
        return this
    }
    return drawWithContent {
        drawContent()
        onDrawn()
    }
}

private const val ITEMS_THAT_GROW = 3

private fun contentLength(item: ChatItem?): Int = when (item) {
    is ChatItem.AssistantMessage -> item.markdown.length
    is ChatItem.Reasoning -> item.text.length
    // Rows of subagents grow too: count their steps and the lines they wrote.
    is ChatItem.Run -> item.steps.size + item.subagents.sumOf { subagent -> subagent.steps.size + subagent.latestText.orEmpty().length }
    else -> 0
}

@Composable
internal fun UserBubble(text: String) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        Surface(
            color = JonakiTheme.colors.userBubble,
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 6.dp),
            // The mockup's 86 % of the column; agent answers take the full width, like a page.
            modifier = Modifier.fillMaxWidth(0.86f).wrapContentWidth(Alignment.End),
        ) {
            // A long press selects part of the prompt; the Copy button below takes all of it.
            SelectionContainer {
                Text(
                    text,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ApprovalCard(approval: ChatItem.Approval, onChoice: (String, ApprovalChoice) -> Unit) {
    val container = MaterialTheme.colorScheme.primaryContainer
    val onContainer = MaterialTheme.colorScheme.onPrimaryContainer
    var showPreview by rememberSaveable(approval.id) { mutableStateOf(false) }
    Surface(color = container, contentColor = onContainer, shape = MaterialTheme.shapes.large) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    approvalTitle(approval.toolName),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                approval.description,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 4.dp, bottom = if (approval.afterOutsideContent) 2.dp else 10.dp),
            )
            if (approval.afterOutsideContent) {
                Text(
                    stringResource(R.string.chat_approval_after_outside),
                    style = MaterialTheme.typography.labelLarge,
                    color = JonakiTheme.colors.deny,
                    modifier = Modifier.padding(bottom = 10.dp),
                )
            }
            val subagentsAfter = approval.subagentsAfter
            if (subagentsAfter != null) {
                Text(
                    pluralStringResource(R.plurals.chat_approval_subagents, subagentsAfter, subagentsAfter),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
                val costWarning = approval.costWarning
                if (costWarning != null) {
                    Text(
                        pluralStringResource(
                            R.plurals.chat_approval_subagents_warning,
                            costWarning.above,
                            costWarning.above,
                            UsageFormat.limit(costWarning.costCapUsd),
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        color = JonakiTheme.colors.deny,
                        modifier = Modifier.padding(bottom = 10.dp),
                    )
                }
            }
            val preview = approval.preview
            if (preview != null) {
                if (showPreview) {
                    ApprovalPreview(preview)
                }
                TextButton(
                    onClick = { showPreview = !showPreview },
                    colors = ButtonDefaults.textButtonColors(contentColor = onContainer),
                ) {
                    Text(stringResource(if (showPreview) R.string.chat_approval_preview_hide else R.string.chat_approval_preview))
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Button(
                    onClick = { onChoice(approval.id, ApprovalChoice.ALLOW_ONCE) },
                    colors = ButtonDefaults.buttonColors(containerColor = onContainer, contentColor = container),
                ) {
                    Text(stringResource(R.string.chat_approval_once))
                }
                // Calls that always ask (very risky, after outside content, over the subagent cap) offer no allowance.
                if (approval.offersThreadAllowance && approval.subagentsAfter == null) FilledTonalButton(
                    onClick = { onChoice(approval.id, ApprovalChoice.ALLOW_ALL_IN_THREAD) },
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = onContainer.copy(alpha = 0.12f),
                        contentColor = onContainer,
                    ),
                ) {
                    Text(stringResource(R.string.chat_approval_thread))
                }
                TextButton(
                    onClick = { onChoice(approval.id, ApprovalChoice.DENY) },
                    colors = ButtonDefaults.textButtonColors(contentColor = JonakiTheme.colors.deny),
                ) {
                    Text(stringResource(R.string.chat_approval_deny))
                }
            }
        }
    }
}

/** The card's question in plain words; a tool without one of its own is named by its step label (D-194). */
@Composable
private fun approvalTitle(toolName: String): String =
    when (toolName) {
        "write_file" -> stringResource(R.string.chat_approval_title_write_file)
        "edit_file" -> stringResource(R.string.chat_approval_title_edit_file)
        "share_file" -> stringResource(R.string.chat_approval_title_share_file)
        "export_pdf" -> stringResource(R.string.chat_approval_title_export_pdf)
        "run_code" -> stringResource(R.string.chat_approval_title_run_code)
        "web_fetch" -> stringResource(R.string.chat_approval_title_web_fetch)
        "web_search" -> stringResource(R.string.chat_approval_title_web_search)
        "youtube_summarize" -> stringResource(R.string.chat_approval_title_youtube_summarize)
        "delegate" -> stringResource(R.string.chat_approval_title_delegate)
        "phone" -> stringResource(R.string.chat_approval_title_phone)
        "schedule" -> stringResource(R.string.chat_approval_title_schedule)
        "mcp" -> stringResource(R.string.chat_approval_title_mcp)
        "memory" -> stringResource(R.string.chat_approval_title_memory)
        "generate_image", "generate_vector_image" -> stringResource(R.string.chat_approval_title_generate_image)
        "generate_video" -> stringResource(R.string.chat_approval_title_generate_video)
        "propose_skill" -> stringResource(R.string.chat_approval_title_propose_skill)
        else -> stringResource(R.string.chat_approval_title, stepLabel(toolName))
    }

/** A line without breaks, such as a minified file, wraps this often and then ends in "…". */
private const val PREVIEW_LINE_WRAPS = 3

/** The lines an approval removes ("- ", error colour) and adds ("+ "); each line wraps, so none runs off the screen (D-194). */
@Composable
private fun ApprovalPreview(preview: ApprovalPreviewUi) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
    ) {
        Column(Modifier.padding(10.dp)) {
            if (preview.removed.isNotEmpty()) {
                for (line in preview.removed.lines()) {
                    Text(
                        "- $line",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = PREVIEW_LINE_WRAPS,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            for (line in preview.added.lines()) {
                Text(
                    "+ $line",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = PREVIEW_LINE_WRAPS,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** One tappable line per shown artifact: the file name, opened in the viewer. */
@Composable
private fun ArtifactRow(artifact: ChatItem.Artifact, onOpenArtifact: (String) -> Unit) {
    Surface(
        onClick = { onOpenArtifact(artifact.path) },
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Icon(JonakiIcons.Document, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Text(
                artifact.path.substringAfterLast('/'),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                stringResource(R.string.chat_artifact_open),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun NoteRow(note: ChatItem.Note) {
    Text(
        note.text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ErrorRow(error: ChatItem.Error, onRetry: (String) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth()) {
            SelectionContainer(Modifier.weight(1f)) {
                Text(
                    error.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = JonakiTheme.colors.deny,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            CopyButton(error.message)
        }
        if (error.canRetry) {
            TextButton(onClick = { onRetry(error.id) }) {
                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.chat_retry))
            }
        }
    }
}

@Composable
private fun Composer(
    draft: String,
    canSend: Boolean,
    isRunning: Boolean,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onAttach: () -> Unit,
    onTakePhoto: () -> Unit,
    onPickPhotos: () -> Unit,
    modifier: Modifier = Modifier,
    /** The kind of media mode that is on: the field asks for its description and Send shows its icon; null when off. */
    mediaKind: MediaKind? = null,
) {
    // Local to the composer, like the sheet it opens: nothing outside needs to know it is open.
    var addSheetOpen by rememberSaveable { mutableStateOf(false) }
    // Text set from outside (a saved draft, an edited message, a shared text) puts the cursor at its end.
    var fieldValue by remember { mutableStateOf(TextFieldValue(draft, TextRange(draft.length))) }
    if (fieldValue.text != draft) {
        fieldValue = TextFieldValue(draft, TextRange(draft.length))
    }
    Surface(color = MaterialTheme.colorScheme.surface, modifier = modifier) {
        Row(
            verticalAlignment = Alignment.Bottom,
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 12.dp),
        ) {
            OutlinedIconButton(
                onClick = { addSheetOpen = true },
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.size(52.dp),
            ) {
                Icon(
                    Icons.Filled.Add,
                    contentDescription = stringResource(R.string.chat_attach),
                    tint = JonakiTheme.colors.inkSoft,
                )
            }
            Spacer(Modifier.width(8.dp))
            TextField(
                value = fieldValue,
                onValueChange = { changed ->
                    fieldValue = changed
                    onDraftChange(changed.text)
                },
                placeholder = {
                    val hint = mediaKind?.hintRes ?: R.string.chat_message_hint
                    Text(stringResource(hint))
                },
                maxLines = 6,
                shape = RoundedCornerShape(26.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                modifier = Modifier.weight(1f).heightIn(min = 52.dp),
            )
            Spacer(Modifier.width(8.dp))
            if (isRunning) {
                StopButton(onStop)
                Spacer(Modifier.width(8.dp))
            }
            FilledIconButton(
                onClick = onSend,
                enabled = canSend,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                modifier = Modifier.size(52.dp),
            ) {
                if (mediaKind != null) {
                    Icon(mediaKind.icon, contentDescription = stringResource(mediaKind.sendDescriptionRes))
                } else {
                    Icon(JonakiIcons.ArrowUpward, contentDescription = stringResource(R.string.chat_send))
                }
            }
        }
    }
    if (addSheetOpen) {
        // Each choice closes the sheet first, so the picker or gallery it opens is not stacked under it.
        AddSheet(
            onCamera = {
                addSheetOpen = false
                onTakePhoto()
            },
            onPhotos = {
                addSheetOpen = false
                onPickPhotos()
            },
            onFiles = {
                addSheetOpen = false
                onAttach()
            },
            onDismiss = { addSheetOpen = false },
        )
    }
}

/** The + button's choices, like ChatGPT's: Camera, Photos and Files side by side (D-085). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddSheet(
    onCamera: () -> Unit,
    onPhotos: () -> Unit,
    onFiles: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
        ) {
            AddChoice(JonakiIcons.PhotoCamera, stringResource(R.string.chat_add_camera), onCamera, Modifier.weight(1f))
            AddChoice(JonakiIcons.PhotoLibrary, stringResource(R.string.chat_add_photos), onPhotos, Modifier.weight(1f))
            AddChoice(JonakiIcons.AttachFile, stringResource(R.string.chat_add_files), onFiles, Modifier.weight(1f))
        }
    }
}

@Composable
private fun AddChoice(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.large,
        modifier = modifier,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 16.dp),
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(8.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** One chip per file; a long name keeps one line and ends in "…" (D-029). Tapping a chip removes it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AttachmentChips(attachments: List<AttachmentUi>, onRemove: (String) -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(start = 16.dp, end = 16.dp, top = 8.dp),
    ) {
        for (attachment in attachments) {
            if (attachment.previewPath != null) {
                DraftImageChip(attachment, onRemove)
                continue
            }
            InputChip(
                selected = false,
                onClick = { onRemove(attachment.id) },
                label = {
                    Text(
                        attachment.name,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 220.dp),
                    )
                },
                trailingIcon = {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = stringResource(R.string.chat_attachment_remove, attachment.name),
                        modifier = Modifier.size(18.dp),
                    )
                },
            )
        }
    }
}

/** Round and as large as Send; the words are only for screen readers. */
@Composable
private fun StopButton(onStop: () -> Unit) {
    val colors = JonakiTheme.colors
    FilledIconButton(
        onClick = onStop,
        colors = IconButtonDefaults.filledIconButtonColors(containerColor = colors.stop, contentColor = colors.onStop),
        modifier = Modifier.size(52.dp),
    ) {
        Icon(JonakiIcons.Stop, contentDescription = stringResource(R.string.chat_stop), modifier = Modifier.size(22.dp))
    }
}
