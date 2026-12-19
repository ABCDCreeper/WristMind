package com.wristmind.app.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.wristmind.app.WristMindApplication
import com.wristmind.app.agent.AgentEngine
import com.wristmind.app.agent.ToolCallStatus
import com.wristmind.app.agent.ToolCallTrace
import com.wristmind.app.agent.TurnSnapshot
import com.wristmind.app.data.chat.ActiveConversationPath
import com.wristmind.app.data.chat.BranchInfo
import com.wristmind.app.data.chat.ContextWindowBuilder
import com.wristmind.app.data.chat.ConversationTree
import com.wristmind.app.data.config.AppConfig
import com.wristmind.app.data.config.ConfigRepository
import com.wristmind.app.data.config.FontScaleOption
import com.wristmind.app.data.config.ModelConfig
import com.wristmind.app.data.config.PromptPreset
import com.wristmind.app.data.config.ProviderConfig
import com.wristmind.app.data.config.ProxyConfig
import com.wristmind.app.data.config.ResolvedModel
import com.wristmind.app.data.config.ToolToggles
import com.wristmind.app.data.db.ChatDao
import com.wristmind.app.data.db.ConversationEntity
import com.wristmind.app.data.db.MessageEntity
import com.wristmind.app.lan.FetchModelsResult
import com.wristmind.app.lan.LanConfigServer
import com.wristmind.app.lan.LanServerSession
import com.wristmind.app.lan.OpenAiModelFetcher
import com.wristmind.app.lan.OpenAiModelTester
import com.wristmind.app.lan.QrCodeMatrix
import com.wristmind.app.lan.QrMatrix
import com.wristmind.app.ui.markdown.IncrementalMarkdownParser
import com.wristmind.app.ui.markdown.RenderBlock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

@Immutable
data class ModelListItem(
    val provider: ProviderConfig,
    val model: ModelConfig,
    val isActive: Boolean
)

@Immutable
data class LiveTurnUiState(
    val conversationId: String,
    val isGenerating: Boolean,
    val reasoning: String,
    val toolCalls: List<ToolCallTrace>,
    val content: String,
    val contentBlocks: List<RenderBlock>,
    val notice: String? = null,
    val error: String? = null
)

@Immutable
data class StatusBanner(
    val message: String,
    val isError: Boolean
)

@Immutable
data class ComposeDraftContext(
    val prefillText: String = "",
    val parentMessageId: String? = null,
    val isBranching: Boolean = false,
    val bannerLabel: String? = null
)

@Immutable
data class LanConfigUiState(
    val isRunning: Boolean = false,
    val session: LanServerSession? = null,
    val qrMatrix: QrMatrix? = null,
    val syncCount: Int = 0,
    val notice: String? = null,
    val error: String? = null
)

@Immutable
data class RemoteModelsUiState(
    val providerId: String? = null,
    val isLoading: Boolean = false,
    val models: List<String> = emptyList(),
    val error: String? = null,
    val notice: String? = null
)

@Serializable
internal data class PersistedToolTraceDto(
    val id: String,
    val name: String,
    val arguments: String,
    val status: String,
    val resultPreview: String? = null
)

object ToolTraceCodec {
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(traces: List<ToolCallTrace>): String? {
        if (traces.isEmpty()) return null
        val dtoList = traces.map { trace ->
            PersistedToolTraceDto(
                id = trace.id,
                name = trace.name,
                arguments = trace.arguments,
                status = trace.status.name,
                resultPreview = trace.resultPreview
            )
        }
        return json.encodeToString(ListSerializer(PersistedToolTraceDto.serializer()), dtoList)
    }

    fun decode(rawJson: String?): List<ToolCallTrace> {
        if (rawJson.isNullOrBlank()) return emptyList()
        return runCatching {
            json.decodeFromString(ListSerializer(PersistedToolTraceDto.serializer()), rawJson)
                .map { dto ->
                    val status = runCatching { ToolCallStatus.valueOf(dto.status) }
                        .getOrDefault(ToolCallStatus.DONE)
                    ToolCallTrace(
                        id = dto.id,
                        name = dto.name,
                        arguments = dto.arguments,
                        status = status,
                        resultPreview = dto.resultPreview
                    )
                }
        }.getOrDefault(emptyList())
    }
}

private class ActiveTurnTracker(
    val conversationId: String,
    val conversationTitle: String,
    val conversationCreatedAt: Long,
    val replyParentId: String,
    val persistedFlag: AtomicBoolean = AtomicBoolean(false),
    @Volatile var latestSnapshot: TurnSnapshot = TurnSnapshot(
        content = "",
        reasoning = "",
        toolCalls = emptyList(),
        isStreaming = true
    )
)

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(
    private val configRepository: ConfigRepository,
    private val chatDao: ChatDao,
    private val agentEngine: AgentEngine,
    private val localImportDir: File?,
    private val appPackageName: String = "com.wristmind.app",
    private val modelFetcher: suspend (ProviderConfig, ProxyConfig) -> FetchModelsResult = OpenAiModelFetcher::fetch,
    lanServerFactory: (onConfigSynced: () -> Unit, onStopped: () -> Unit) -> LanConfigServer = { onSynced, onStopped ->
        LanConfigServer(
            configRepository = configRepository,
            modelTester = OpenAiModelTester::test,
            modelFetcher = OpenAiModelFetcher::fetch,
            onConfigSynced = onSynced,
            onStopped = onStopped
        )
    }
) : ViewModel() {

    val configFlow: StateFlow<AppConfig> = configRepository.configFlow

    val activeModel: StateFlow<ResolvedModel?> = configFlow
        .map { configRepository.resolveActiveModel() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, configRepository.resolveActiveModel())

    val allModels: StateFlow<List<ModelListItem>> = configFlow
        .map { cfg ->
            cfg.providers.flatMap { provider ->
                provider.models.map { model ->
                    ModelListItem(
                        provider = provider,
                        model = model,
                        isActive = cfg.activeProviderId == provider.id && cfg.activeModelId == model.id
                    )
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val conversations: StateFlow<List<ConversationEntity>> = chatDao.observeConversations()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _activeConversationId = MutableStateFlow<String?>(null)
    val activeConversationId: StateFlow<String?> = _activeConversationId.asStateFlow()

    private val allConversationMessages: StateFlow<List<MessageEntity>> = _activeConversationId
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyList()) else chatDao.observeMessages(id)
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val activeConversationPath: StateFlow<ActiveConversationPath> = combine(
        allConversationMessages,
        conversations,
        _activeConversationId
    ) { allMessages, convList, convId ->
        val leafId = if (convId != null) {
            convList.firstOrNull { it.id == convId }?.activeLeafId
        } else {
            null
        }
        ConversationTree.resolveActivePath(allMessages, leafId)
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        ActiveConversationPath(emptyList(), emptyMap(), null)
    )

    val persistedMessages: StateFlow<List<MessageEntity>> = activeConversationPath
        .map { it.messages }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val activeBranchMap: StateFlow<Map<String, BranchInfo>> = activeConversationPath
        .map { it.branchInfoByMessageId }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private val _composeDraft = MutableStateFlow(ComposeDraftContext())
    val composeDraft: StateFlow<ComposeDraftContext> = _composeDraft.asStateFlow()

    private val _readerMessageId = MutableStateFlow<String?>(null)
    val readerMessage: StateFlow<MessageEntity?> = combine(
        persistedMessages,
        _readerMessageId
    ) { msgs, id ->
        if (id == null) null else msgs.firstOrNull { it.id == id }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _isReaderActive = MutableStateFlow(false)

    private val _liveTurnState = MutableStateFlow<LiveTurnUiState?>(null)
    val liveTurnState: StateFlow<LiveTurnUiState?> = _liveTurnState.asStateFlow()

    private val _chatBanner = MutableStateFlow<StatusBanner?>(null)
    val chatBanner: StateFlow<StatusBanner?> = _chatBanner.asStateFlow()

    private val _importBanner = MutableStateFlow<StatusBanner?>(null)
    val importBanner: StateFlow<StatusBanner?> = _importBanner.asStateFlow()

    private val _lanUiState = MutableStateFlow(LanConfigUiState())
    val lanUiState: StateFlow<LanConfigUiState> = _lanUiState.asStateFlow()

    private val _remoteModelsState = MutableStateFlow(RemoteModelsUiState())
    val remoteModelsState: StateFlow<RemoteModelsUiState> = _remoteModelsState.asStateFlow()

    private var fetchModelsJob: Job? = null

    val isGenerating: StateFlow<Boolean> = _liveTurnState
        .map { it?.isGenerating == true }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val keepScreenOn: StateFlow<Boolean> = combine(
        isGenerating,
        _lanUiState.map { it.isRunning },
        _isReaderActive
    ) { generating, lanActive, readerActive ->
        generating || lanActive || readerActive
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private var hasInitializedConversationSelection = false
    private var generationJob: Job? = null
    private var activeTracker: ActiveTurnTracker? = null
    private val lanDesiredActive = AtomicBoolean(false)
    private var lanJob: Job? = null
    private var qrEncodeJob: Job? = null

    private val lanConfigServer: LanConfigServer = lanServerFactory(
        {
            _lanUiState.update { state ->
                state.copy(syncCount = state.syncCount + 1)
            }
        },
        {
            if (lanDesiredActive.compareAndSet(true, false)) {
                qrEncodeJob?.cancel()
                qrEncodeJob = null
                _lanUiState.update {
                    LanConfigUiState(
                        isRunning = false,
                        session = null,
                        qrMatrix = null,
                        syncCount = 0,
                        notice = "配置服务因超时已自动停止",
                        error = null
                    )
                }
            }
        }
    )

    init {
        viewModelScope.launch {
            chatDao.observeConversations().collect { list ->
                if (!hasInitializedConversationSelection && _activeConversationId.value == null && list.isNotEmpty()) {
                    hasInitializedConversationSelection = true
                    _activeConversationId.value = list.first().id
                }
            }
        }
    }

    fun isCurrentlyGenerating(): Boolean =
        generationJob?.isActive == true || _liveTurnState.value?.isGenerating == true

    fun sendMessage(rawPrompt: String, agentEnabledOverride: Boolean? = null) {
        val prompt = rawPrompt.trim()
        if (prompt.isEmpty()) return

        val resolved = configRepository.resolveActiveModel()
        if (resolved == null) {
            _chatBanner.value = StatusBanner(
                message = "请先配置并选择一个模型",
                isError = true
            )
            return
        }

        val draft = _composeDraft.value
        _composeDraft.value = ComposeDraftContext()
        hasInitializedConversationSelection = true
        _chatBanner.value = null

        val previousJob = generationJob
        generationJob = null
        val requestedBranchParentId = draft.parentMessageId
        val isBranching = draft.isBranching
        val snapshotActiveLeafId = activeConversationPath.value.activeLeafId

        generationJob = viewModelScope.launch {
            if (previousJob != null && previousJob.isActive) {
                previousJob.cancel()
                previousJob.join()
            }

            val now = System.currentTimeMillis()
            val existingConvId = _activeConversationId.value
            val convId = existingConvId ?: UUID.randomUUID().toString().also {
                _activeConversationId.value = it
            }

            val allMessages = withContext(Dispatchers.IO) {
                chatDao.getMessagesOnce(convId)
            }
            val userParentId = if (isBranching && existingConvId != null) {
                requestedBranchParentId
            } else {
                if (existingConvId != null) {
                    snapshotActiveLeafId ?: ConversationTree.resolveActivePath(allMessages, null).activeLeafId
                } else {
                    null
                }
            }

            // CRITICAL: Fetch priorHistory along the active branch path BEFORE inserting the new user message,
            // because AgentEngine.runTurn(..., userMessage = prompt) appends userMessage itself.
            val priorHistory = if (userParentId == null) {
                emptyList()
            } else {
                ConversationTree.resolveActivePath(allMessages, userParentId).messages
            }

            val existingConversation = conversations.value.firstOrNull { it.id == convId }
            val title = existingConversation?.title ?: buildConversationTitle(prompt)
            val createdAt = existingConversation?.createdAt ?: now
            val userMsgId = UUID.randomUUID().toString()

            withContext(Dispatchers.IO) {
                chatDao.upsertConversation(
                    ConversationEntity(
                        id = convId,
                        title = title,
                        createdAt = createdAt,
                        updatedAt = now,
                        activeLeafId = userMsgId
                    )
                )
                chatDao.insertMessage(
                    MessageEntity(
                        id = userMsgId,
                        conversationId = convId,
                        role = ContextWindowBuilder.ROLE_USER,
                        content = prompt,
                        createdAt = now,
                        parentId = userParentId
                    )
                )
            }

            runGenerationLoop(
                convId = convId,
                title = title,
                createdAt = createdAt,
                replyParentId = userMsgId,
                priorHistory = priorHistory,
                prompt = prompt,
                resolved = resolved,
                agentEnabledOverride = agentEnabledOverride
            )
        }
    }

    fun retryFromMessage(messageId: String) {
        val convId = _activeConversationId.value ?: return
        val resolved = configRepository.resolveActiveModel()
        if (resolved == null) {
            _chatBanner.value = StatusBanner(
                message = "请先配置并选择一个模型",
                isError = true
            )
            return
        }

        val currentPath = activeConversationPath.value.messages
        val targetUser = ConversationTree.findNearestUserAncestor(currentPath, messageId) ?: return
        hasInitializedConversationSelection = true
        _chatBanner.value = null

        val previousJob = generationJob
        generationJob = null

        generationJob = viewModelScope.launch {
            if (previousJob != null && previousJob.isActive) {
                previousJob.cancel()
                previousJob.join()
            }

            val allMessages = withContext(Dispatchers.IO) {
                chatDao.getMessagesOnce(convId)
            }
            val priorHistory = if (targetUser.parentId == null) {
                emptyList()
            } else {
                ConversationTree.resolveActivePath(allMessages, targetUser.parentId).messages
            }

            val existingConversation = conversations.value.firstOrNull { it.id == convId }
            val title = existingConversation?.title ?: buildConversationTitle(targetUser.content)
            val createdAt = existingConversation?.createdAt ?: targetUser.createdAt
            val now = System.currentTimeMillis()

            withContext(Dispatchers.IO) {
                chatDao.updateActiveLeaf(convId, targetUser.id, now)
            }

            runGenerationLoop(
                convId = convId,
                title = title,
                createdAt = createdAt,
                replyParentId = targetUser.id,
                priorHistory = priorHistory,
                prompt = targetUser.content,
                resolved = resolved,
                agentEnabledOverride = null
            )
        }
    }

    fun prepareBranchFromAssistant(assistantMessageId: String, turnNumber: Int) {
        _composeDraft.value = ComposeDraftContext(
            prefillText = "",
            parentMessageId = assistantMessageId,
            isBranching = true,
            bannerLabel = "从第 ${turnNumber} 轮分支"
        )
    }

    fun prepareEditUserMessage(userMessage: MessageEntity) {
        _composeDraft.value = ComposeDraftContext(
            prefillText = userMessage.content,
            parentMessageId = userMessage.parentId,
            isBranching = true,
            bannerLabel = "改写提问 · 生成新分支"
        )
    }

    fun prepareComposeDraft(prefillText: String = "", bannerLabel: String? = null) {
        _composeDraft.value = ComposeDraftContext(
            prefillText = prefillText,
            parentMessageId = null,
            isBranching = false,
            bannerLabel = bannerLabel
        )
    }

    fun clearComposeDraft() {
        _composeDraft.value = ComposeDraftContext()
    }

    fun switchBranch(branchNodeId: String, delta: Int) {
        val convId = _activeConversationId.value ?: return
        stopGeneration()
        val allMessages = allConversationMessages.value
        val targetLeafId = ConversationTree.resolveSiblingTargetLeaf(allMessages, branchNodeId, delta)
            ?: return
        val keepUpdatedAt = conversations.value.firstOrNull { it.id == convId }?.updatedAt
            ?: System.currentTimeMillis()
        _chatBanner.value = null
        viewModelScope.launch(Dispatchers.IO) {
            chatDao.updateActiveLeaf(convId, targetLeafId, keepUpdatedAt)
        }
    }

    fun openReader(messageId: String) {
        _readerMessageId.value = messageId
    }

    fun setReaderActive(active: Boolean) {
        _isReaderActive.value = active
    }

    private suspend fun runGenerationLoop(
        convId: String,
        title: String,
        createdAt: Long,
        replyParentId: String,
        priorHistory: List<MessageEntity>,
        prompt: String,
        resolved: ResolvedModel,
        agentEnabledOverride: Boolean?
    ) {
        val currentConfig = configFlow.value
        val tracker = ActiveTurnTracker(
            conversationId = convId,
            conversationTitle = title,
            conversationCreatedAt = createdAt,
            replyParentId = replyParentId
        )
        activeTracker = tracker

        _liveTurnState.value = LiveTurnUiState(
            conversationId = convId,
            isGenerating = true,
            reasoning = "",
            toolCalls = emptyList(),
            content = "",
            contentBlocks = emptyList()
        )

        var lastParsedContent = ""
        var cachedBlocks: List<RenderBlock> = emptyList()

        try {
            agentEngine.runTurn(
                model = resolved,
                history = priorHistory,
                userMessage = prompt,
                agentEnabled = agentEnabledOverride ?: currentConfig.agentEnabled,
                toolToggles = currentConfig.toolToggles,
                proxyConfig = currentConfig.proxyConfig,
                maxHistoryMessages = currentConfig.maxHistoryMessages,
                maxHistoryChars = currentConfig.maxHistoryChars,
                maxRounds = currentConfig.maxAgentRounds
            ).collect { snapshot ->
                tracker.latestSnapshot = snapshot
                if (snapshot.content != lastParsedContent) {
                    cachedBlocks = withContext(Dispatchers.Default) {
                        IncrementalMarkdownParser.parse(snapshot.content)
                    }
                    lastParsedContent = snapshot.content
                }

                if (snapshot.isStreaming) {
                    _liveTurnState.value = LiveTurnUiState(
                        conversationId = convId,
                        isGenerating = true,
                        reasoning = snapshot.reasoning,
                        toolCalls = snapshot.toolCalls,
                        content = snapshot.content,
                        contentBlocks = cachedBlocks,
                        notice = snapshot.notice,
                        error = snapshot.error
                    )
                } else {
                    val isErrorTurn = !snapshot.error.isNullOrBlank()
                    persistTurnResultIfNeeded(
                        tracker = tracker,
                        snapshot = snapshot,
                        isPartial = isErrorTurn
                    )
                    if (_liveTurnState.value?.conversationId == convId) {
                        _liveTurnState.value = null
                    }
                    when {
                        isErrorTurn -> _chatBanner.value = StatusBanner(
                            message = snapshot.error!!,
                            isError = true
                        )
                        !snapshot.notice.isNullOrBlank() -> _chatBanner.value = StatusBanner(
                            message = snapshot.notice,
                            isError = false
                        )
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val errMsg = e.message?.takeIf { it.isNotBlank() } ?: "生成失败"
            persistTurnResultIfNeeded(
                tracker = tracker,
                snapshot = tracker.latestSnapshot,
                isPartial = true
            )
            if (_liveTurnState.value?.conversationId == convId) {
                _liveTurnState.value = null
            }
            _chatBanner.value = StatusBanner(message = errMsg, isError = true)
        } finally {
            withContext(NonCancellable) {
                persistTurnResultIfNeeded(
                    tracker = tracker,
                    snapshot = tracker.latestSnapshot,
                    isPartial = true
                )
                if (activeTracker === tracker) {
                    activeTracker = null
                }
                if (_liveTurnState.value?.conversationId == convId) {
                    _liveTurnState.value = null
                }
            }
        }
    }

    fun stopGeneration() {
        val currentJob = generationJob ?: return
        generationJob = null
        val tracker = activeTracker
        currentJob.cancel()
        if (tracker == null || _liveTurnState.value?.conversationId == tracker.conversationId) {
            _liveTurnState.value = null
        }
        if (tracker != null && !tracker.persistedFlag.get()) {
            viewModelScope.launch(NonCancellable) {
                persistTurnResultIfNeeded(
                    tracker = tracker,
                    snapshot = tracker.latestSnapshot,
                    isPartial = true
                )
            }
        }
    }

    private suspend fun persistTurnResultIfNeeded(
        tracker: ActiveTurnTracker,
        snapshot: TurnSnapshot,
        isPartial: Boolean
    ) {
        if (!tracker.persistedFlag.compareAndSet(false, true)) return

        val hasContent = snapshot.content.isNotBlank()
        val hasReasoning = snapshot.reasoning.isNotBlank()
        val normalizedTools = snapshot.toolCalls.map { trace ->
            if (trace.status == ToolCallStatus.RUNNING) {
                trace.copy(
                    status = ToolCallStatus.ERROR,
                    resultPreview = trace.resultPreview ?: "已中断"
                )
            } else {
                trace
            }
        }
        val hasTools = normalizedTools.isNotEmpty()
        if (!hasContent && !hasReasoning && !hasTools) return

        val baseTime = System.currentTimeMillis()
        withContext(Dispatchers.IO) {
            // Persist tool call trace in a `role = "tool"` metadata record so
            // ContextWindowBuilder strips prior-turn tool payloads while keeping
            // the final `assistant` message intact in multi-turn history.
            var newLeafId = tracker.replyParentId
            val toolJson = ToolTraceCodec.encode(normalizedTools)
            if (toolJson != null) {
                val toolMsgId = UUID.randomUUID().toString()
                chatDao.insertMessage(
                    MessageEntity(
                        id = toolMsgId,
                        conversationId = tracker.conversationId,
                        role = ContextWindowBuilder.ROLE_TOOL,
                        content = "",
                        toolCallsJson = toolJson,
                        isPartial = isPartial,
                        createdAt = baseTime,
                        parentId = tracker.replyParentId
                    )
                )
                newLeafId = toolMsgId
            }

            if (hasContent || hasReasoning) {
                val assistantMsgId = UUID.randomUUID().toString()
                chatDao.insertMessage(
                    MessageEntity(
                        id = assistantMsgId,
                        conversationId = tracker.conversationId,
                        role = ContextWindowBuilder.ROLE_ASSISTANT,
                        content = snapshot.content,
                        reasoning = snapshot.reasoning,
                        toolCallsJson = null,
                        isPartial = isPartial,
                        createdAt = baseTime + 1L,
                        parentId = newLeafId
                    )
                )
                newLeafId = assistantMsgId
            }

            chatDao.upsertConversation(
                ConversationEntity(
                    id = tracker.conversationId,
                    title = tracker.conversationTitle,
                    createdAt = tracker.conversationCreatedAt,
                    updatedAt = baseTime + 1L,
                    activeLeafId = newLeafId
                )
            )
        }
    }

    fun newConversation() {
        hasInitializedConversationSelection = true
        stopGeneration()
        _chatBanner.value = null
        _activeConversationId.value = null
    }

    fun selectConversation(conversationId: String) {
        hasInitializedConversationSelection = true
        if (_activeConversationId.value == conversationId) return
        stopGeneration()
        _chatBanner.value = null
        _activeConversationId.value = conversationId
    }

    fun deleteConversation(conversationId: String) {
        hasInitializedConversationSelection = true
        if (activeTracker?.conversationId == conversationId) {
            activeTracker?.persistedFlag?.set(true)
            stopGeneration()
        }
        if (_activeConversationId.value == conversationId) {
            _activeConversationId.value = null
        }
        viewModelScope.launch(Dispatchers.IO) {
            chatDao.deleteConversation(conversationId)
        }
    }

    fun clearAllHistory() {
        hasInitializedConversationSelection = true
        activeTracker?.persistedFlag?.set(true)
        stopGeneration()
        _activeConversationId.value = null
        _chatBanner.value = null
        viewModelScope.launch(Dispatchers.IO) {
            chatDao.clearAll()
        }
        _importBanner.value = StatusBanner(message = "已清空全部对话", isError = false)
    }

    fun selectModel(providerId: String, modelId: String) {
        val current = configFlow.value
        configRepository.save(
            current.copy(
                activeProviderId = providerId,
                activeModelId = modelId
            )
        )
    }

    fun setAgentEnabled(enabled: Boolean) {
        val current = configFlow.value
        configRepository.save(current.copy(agentEnabled = enabled))
    }

    fun updateToolToggles(transform: (ToolToggles) -> ToolToggles) {
        val current = configFlow.value
        configRepository.save(current.copy(toolToggles = transform(current.toolToggles)))
    }

    fun setFontScale(fontScale: FontScaleOption) {
        val current = configFlow.value
        configRepository.save(current.copy(fontScale = fontScale))
    }

    fun setPromptPreset(preset: PromptPreset) {
        val current = configFlow.value
        configRepository.save(current.copy(activePromptPreset = preset))
    }

    fun fetchModelsForProvider(providerId: String) {
        val current = configFlow.value
        val provider = current.providers.firstOrNull { it.id == providerId }
        if (provider == null) {
            _remoteModelsState.value = RemoteModelsUiState(
                providerId = providerId,
                isLoading = false,
                error = "未找到对应的 API 服务商"
            )
            return
        }

        fetchModelsJob?.cancel()
        _remoteModelsState.value = RemoteModelsUiState(
            providerId = providerId,
            isLoading = true,
            models = emptyList(),
            error = null,
            notice = null
        )

        fetchModelsJob = viewModelScope.launch {
            try {
                val result = modelFetcher(provider, current.proxyConfig)
                if (result.ok) {
                    _remoteModelsState.value = RemoteModelsUiState(
                        providerId = providerId,
                        isLoading = false,
                        models = result.models,
                        error = if (result.models.isEmpty()) result.message.ifBlank { "未返回任何模型" } else null,
                        notice = if (result.models.isNotEmpty()) result.message else null
                    )
                } else {
                    _remoteModelsState.value = RemoteModelsUiState(
                        providerId = providerId,
                        isLoading = false,
                        models = emptyList(),
                        error = result.message.ifBlank { "获取模型列表失败" }
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _remoteModelsState.value = RemoteModelsUiState(
                    providerId = providerId,
                    isLoading = false,
                    models = emptyList(),
                    error = e.message?.takeIf { it.isNotBlank() } ?: "获取模型列表失败"
                )
            }
        }
    }

    fun addOrSelectRemoteModel(providerId: String, remoteModelId: String) {
        val trimmedId = remoteModelId.trim()
        if (trimmedId.isEmpty()) return
        val current = configFlow.value
        val providerIndex = current.providers.indexOfFirst { it.id == providerId }
        if (providerIndex < 0) return

        val provider = current.providers[providerIndex]
        val existingModel = provider.models.firstOrNull { it.modelId == trimmedId }
        if (existingModel != null) {
            configRepository.save(
                current.copy(
                    activeProviderId = providerId,
                    activeModelId = existingModel.id
                )
            )
            _remoteModelsState.update { state ->
                state.copy(notice = "已切换至 $trimmedId", error = null)
            }
            return
        }

        val newModel = ModelConfig(
            id = "m_" + UUID.randomUUID().toString().take(8),
            displayName = trimmedId,
            modelId = trimmedId,
            supportsTools = true
        )
        val updatedProviders = current.providers.toMutableList()
        updatedProviders[providerIndex] = provider.copy(models = provider.models + newModel)
        configRepository.save(
            current.copy(
                providers = updatedProviders,
                activeProviderId = providerId,
                activeModelId = newModel.id
            )
        )
        _remoteModelsState.update { state ->
            state.copy(notice = "已添加并启用 $trimmedId", error = null)
        }
    }

    fun dismissRemoteModelsNotice() {
        _remoteModelsState.update { it.copy(notice = null) }
    }

    fun importLocalJsonFile() {
        viewModelScope.launch(Dispatchers.IO) {
            val dir = localImportDir
            if (dir == null) {
                _importBanner.value = StatusBanner(
                    message = "无法访问应用外部存储目录",
                    isError = true
                )
                return@launch
            }
            val file = File(dir, LOCAL_CONFIG_FILENAME)
            if (!file.exists() || !file.isFile) {
                _importBanner.value = StatusBanner(
                    message = "未找到 Android/data/$appPackageName/files/$LOCAL_CONFIG_FILENAME",
                    isError = true
                )
                return@launch
            }
            if (file.length() > MAX_IMPORT_BYTES) {
                _importBanner.value = StatusBanner(
                    message = "配置文件超过 1MB 上限",
                    isError = true
                )
                return@launch
            }
            val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrElse { err ->
                _importBanner.value = StatusBanner(
                    message = "读取失败: ${err.message ?: "IO 错误"}",
                    isError = true
                )
                return@launch
            }
            val result = configRepository.importJson(raw)
            result.fold(
                onSuccess = { imported ->
                    val modelCount = imported.providers.sumOf { it.models.size }
                    _importBanner.value = StatusBanner(
                        message = "导入成功：${imported.providers.size} 服务商 · $modelCount 模型",
                        isError = false
                    )
                },
                onFailure = {
                    _importBanner.value = StatusBanner(
                        message = "JSON 格式或字段无效",
                        isError = true
                    )
                }
            )
        }
    }

    fun dismissChatBanner() {
        _chatBanner.value = null
    }

    fun dismissImportBanner() {
        _importBanner.value = null
    }

    fun startLanServer(displayIp: String) {
        lanDesiredActive.set(true)
        lanJob?.cancel()
        _lanUiState.update { LanConfigUiState(isRunning = false) }
        lanJob = viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                lanConfigServer.start(
                    bindAddress = "0.0.0.0",
                    preferredPort = DEFAULT_LAN_PORT,
                    displayIp = displayIp
                )
            }.onSuccess { session ->
                if (!lanDesiredActive.get() || !isActive) {
                    lanConfigServer.stop()
                    return@launch
                }
                _lanUiState.update { state ->
                    state.copy(
                        isRunning = true,
                        session = session,
                        qrMatrix = null,
                        notice = null,
                        error = null
                    )
                }
                qrEncodeJob?.cancel()
                qrEncodeJob = viewModelScope.launch(Dispatchers.Default) {
                    val matrix = runCatching { QrCodeMatrix.encode(session.urlWithToken) }.getOrNull()
                    _lanUiState.update { state ->
                        if (lanDesiredActive.get() && state.isRunning && state.session == session) {
                            state.copy(qrMatrix = matrix)
                        } else {
                            state
                        }
                    }
                }
            }.onFailure { err ->
                _lanUiState.update { state ->
                    if (!lanDesiredActive.get()) {
                        state
                    } else {
                        LanConfigUiState(
                            isRunning = false,
                            error = err.message?.takeIf { it.isNotBlank() } ?: "启动局域网服务失败"
                        )
                    }
                }
            }
        }
    }

    fun stopLanServer() {
        lanDesiredActive.set(false)
        lanJob?.cancel()
        lanJob = null
        qrEncodeJob?.cancel()
        qrEncodeJob = null
        _lanUiState.update { LanConfigUiState(isRunning = false) }
        lanConfigServer.stop()
    }

    override fun onCleared() {
        stopGeneration()
        stopLanServer()
        super.onCleared()
    }

    private fun buildConversationTitle(prompt: String): String {
        val compact = prompt.replace('\n', ' ').replace(Regex("\\s+"), " ").trim()
        return if (compact.length <= 24) compact else compact.take(24) + "…"
    }

    companion object {
        const val LOCAL_CONFIG_FILENAME = "wristmind-config.json"
        private const val DEFAULT_LAN_PORT = 8765
        private const val MAX_IMPORT_BYTES = 1_048_576L

        fun provideFactory(application: WristMindApplication): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return MainViewModel(
                        configRepository = application.configRepository,
                        chatDao = application.chatDao,
                        agentEngine = application.agentEngine,
                        localImportDir = application.getExternalFilesDir(null),
                        appPackageName = application.packageName,
                        lanServerFactory = { onSynced, onStopped ->
                            application.createLanConfigServer(onSynced, onStopped)
                        }
                    ) as T
                }
            }
    }
}
