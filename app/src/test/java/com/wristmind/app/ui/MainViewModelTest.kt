package com.wristmind.app.ui

import com.wristmind.app.agent.AgentEngine
import com.wristmind.app.agent.ToolCallStatus
import com.wristmind.app.agent.tools.CalculateTool
import com.wristmind.app.agent.tools.ToolRegistry
import com.wristmind.app.data.chat.ContextWindowBuilder
import com.wristmind.app.data.config.AppConfig
import com.wristmind.app.data.config.ConfigRepository
import com.wristmind.app.data.config.FontScaleOption
import com.wristmind.app.data.config.ModelConfig
import com.wristmind.app.data.config.ProviderConfig
import com.wristmind.app.data.config.SecretCipher
import com.wristmind.app.data.db.ChatDao
import com.wristmind.app.data.db.ConversationEntity
import com.wristmind.app.data.db.MessageEntity
import com.wristmind.app.lan.FetchModelsResult
import com.wristmind.app.lan.LanConfigServer
import com.wristmind.app.lan.OpenAiModelTester
import com.wristmind.app.network.OkHttpFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModelTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testDispatcher = UnconfinedTestDispatcher()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private lateinit var configRepo: ConfigRepository
    private lateinit var fakeDao: InMemoryChatDao
    private lateinit var server: MockWebServer
    private lateinit var localImportDir: File

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        server = MockWebServer()
        server.start()

        val configFile = File(tempFolder.root, "config.json")
        localImportDir = tempFolder.newFolder("external_files")

        configRepo = ConfigRepository(
            storageFile = configFile,
            cipher = object : SecretCipher {
                override fun encrypt(plain: String): String = plain
                override fun decrypt(encoded: String): String = encoded
            }
        )
        fakeDao = InMemoryChatDao()
    }

    @After
    fun tearDown() {
        server.shutdown()
        Dispatchers.resetMain()
    }

    private fun configureModel(baseUrl: String = server.url("/v1").toString()) {
        val model1 = ModelConfig(
            id = "m1",
            displayName = "TestGPT",
            modelId = "gpt-test",
            supportsTools = true
        )
        val model2 = ModelConfig(
            id = "m2",
            displayName = "BackupGPT",
            modelId = "gpt-backup",
            supportsTools = false
        )
        val provider = ProviderConfig(
            id = "p1",
            name = "TestProvider",
            baseUrl = baseUrl,
            apiKey = "sk-unit-test",
            models = listOf(model1, model2)
        )
        configRepo.save(
            AppConfig.default().copy(
                providers = listOf(provider),
                activeProviderId = "p1",
                activeModelId = "m1"
            )
        )
    }

    private fun createViewModel(): MainViewModel {
        val registry = ToolRegistry(listOf(CalculateTool()))
        val engine = AgentEngine(
            clientProvider = OkHttpFactory::clientFor,
            toolRegistry = registry,
            coalesceIntervalMs = 15L
        )
        return MainViewModel(
            configRepository = configRepo,
            chatDao = fakeDao,
            agentEngine = engine,
            localImportDir = localImportDir,
            lanServerFactory = { onSynced, onStopped ->
                LanConfigServer(
                    configRepository = configRepo,
                    modelTester = OpenAiModelTester::test,
                    onConfigSynced = onSynced,
                    onStopped = onStopped
                )
            }
        )
    }

    private fun sseBody(vararg chunks: String): MockResponse {
        val body = buildString {
            for (chunk in chunks) {
                append("data: ").append(chunk).append("\n\n")
            }
            append("data: [DONE]\n\n")
        }
        return MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "text/event-stream")
            .setBody(body)
    }

    private suspend fun waitUntil(timeoutMs: Long = 3_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return
            delay(15L)
        }
        assertTrue("Condition timed out after ${timeoutMs}ms", predicate())
    }

    @Test
    fun sendMessage_doesNotDuplicateUserMessageAndKeepsToolTurnInMultiTurnHistory() = runBlocking {
        configureModel()
        val vm = createViewModel()

        // Turn 1: model invokes calculate tool, then returns final text
        server.enqueue(
            sseBody(
                """{"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call_1","type":"function","function":{"name":"calculate","arguments":"{\"expression\":\"6*7\"}"}}]},"finish_reason":"tool_calls"}]}"""
            )
        )
        server.enqueue(
            sseBody(
                """{"choices":[{"delta":{"content":"结果是 42。"},"finish_reason":"stop"}]}"""
            )
        )
        // Turn 2: follow-up message
        server.enqueue(
            sseBody(
                """{"choices":[{"delta":{"content":"已收到追问。"},"finish_reason":"stop"}]}"""
            )
        )

        vm.sendMessage("6乘以7是多少")

        waitUntil {
            !vm.isGenerating.value &&
                vm.persistedMessages.value.any { it.role == ContextWindowBuilder.ROLE_ASSISTANT }
        }

        val req1 = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        val msgs1 = req1["messages"]!!.jsonArray
        assertEquals(1, msgs1.count { it.jsonObject["role"]?.jsonPrimitive?.content == "user" })
        assertEquals("6乘以7是多少", msgs1.last().jsonObject["content"]?.jsonPrimitive?.content)

        // Drain second request from Turn 1 (tool result -> final answer)
        val req1AfterTool = server.takeRequest()
        assertNotNull(req1AfterTool)

        // Verify persisted messages: user + tool trace + assistant (toolCallsJson == null)
        val afterTurn1 = vm.persistedMessages.value
        assertEquals(3, afterTurn1.size)
        assertEquals(ContextWindowBuilder.ROLE_USER, afterTurn1[0].role)
        assertEquals(ContextWindowBuilder.ROLE_TOOL, afterTurn1[1].role)
        assertEquals(ContextWindowBuilder.ROLE_ASSISTANT, afterTurn1[2].role)
        assertNull(afterTurn1[2].toolCallsJson)
        assertEquals("结果是 42。", afterTurn1[2].content)
        assertFalse(afterTurn1[2].isPartial)
        assertFalse(vm.keepScreenOn.value)

        // Turn 2: ensure Turn 1 user + assistant are in history without duplicating Turn 2 user message
        vm.sendMessage("继续")
        waitUntil {
            !vm.isGenerating.value &&
                vm.persistedMessages.value.count { it.role == ContextWindowBuilder.ROLE_ASSISTANT } == 2
        }

        val req2 = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        val msgs2 = req2["messages"]!!.jsonArray
        val roles2 = msgs2.map { it.jsonObject["role"]?.jsonPrimitive?.content }
        assertEquals(listOf("system", "user", "assistant", "user"), roles2)
        assertEquals("继续", msgs2.last().jsonObject["content"]?.jsonPrimitive?.content)
        assertFalse(vm.keepScreenOn.value)
    }

    @Test
    fun conversationManagement_newSelectDeleteAndClearWork() = runBlocking {
        configureModel()
        val vm = createViewModel()

        server.enqueue(sseBody("""{"choices":[{"delta":{"content":"第一轮回答"},"finish_reason":"stop"}]}"""))
        vm.sendMessage("第一个问题")
        waitUntil { !vm.isGenerating.value && vm.persistedMessages.value.size == 2 }
        val conv1 = vm.activeConversationId.value!!

        vm.newConversation()
        assertNull(vm.activeConversationId.value)
        assertTrue(vm.persistedMessages.value.isEmpty())

        server.enqueue(sseBody("""{"choices":[{"delta":{"content":"第二轮回答"},"finish_reason":"stop"}]}"""))
        vm.sendMessage("第二个问题")
        waitUntil { !vm.isGenerating.value && vm.persistedMessages.value.size == 2 }
        val conv2 = vm.activeConversationId.value!!
        assertEquals(2, vm.conversations.value.size)

        vm.selectConversation(conv1)
        waitUntil { vm.persistedMessages.value.firstOrNull()?.content == "第一个问题" }

        vm.deleteConversation(conv1)
        waitUntil { vm.conversations.value.size == 1 }
        assertNull(vm.activeConversationId.value)

        vm.selectConversation(conv2)
        waitUntil { vm.persistedMessages.value.firstOrNull()?.content == "第二个问题" }

        vm.clearAllHistory()
        waitUntil { vm.conversations.value.isEmpty() }
        assertNull(vm.activeConversationId.value)
    }

    @Test
    fun stopGeneration_duringToolCallRoundPersistsPartialContent() = runBlocking {
        configureModel()
        val vm = createViewModel()
        val slowToolEntered = CountDownLatch(1)
        val allowSlowToolFinish = CountDownLatch(1)

        val slowRegistry = ToolRegistry(
            listOf(
                object : com.wristmind.app.agent.tools.AgentTool {
                    override val name: String = "calculate"
                    override val description: String = "slow test calc"
                    override val parametersSchema = CalculateTool().parametersSchema
                    override suspend fun execute(argumentsJson: kotlinx.serialization.json.JsonObject): com.wristmind.app.agent.tools.ToolExecutionResult {
                        slowToolEntered.countDown()
                        allowSlowToolFinish.await(3, TimeUnit.SECONDS)
                        return com.wristmind.app.agent.tools.ToolExecutionResult("42")
                    }
                }
            )
        )
        val engine = AgentEngine(
            clientProvider = OkHttpFactory::clientFor,
            toolRegistry = slowRegistry,
            coalesceIntervalMs = 10L
        )
        val customVm = MainViewModel(
            configRepository = configRepo,
            chatDao = fakeDao,
            agentEngine = engine,
            localImportDir = localImportDir
        )

        server.enqueue(
            sseBody(
                """{"choices":[{"delta":{"content":"先算一下：","tool_calls":[{"index":0,"id":"c1","type":"function","function":{"name":"calculate","arguments":"{\"expression\":\"1+1\"}"}}]},"finish_reason":"tool_calls"}]}"""
            )
        )

        customVm.sendMessage("测试停止")

        waitUntil { slowToolEntered.count == 0L && customVm.liveTurnState.value?.content?.contains("先算一下") == true }
        assertTrue(customVm.keepScreenOn.value)

        customVm.stopGeneration()
        allowSlowToolFinish.countDown()

        waitUntil {
            !customVm.isGenerating.value &&
                customVm.persistedMessages.value.any { it.role == ContextWindowBuilder.ROLE_ASSISTANT && it.isPartial }
        }

        val partialAssistant = customVm.persistedMessages.value.first {
            it.role == ContextWindowBuilder.ROLE_ASSISTANT
        }
        assertTrue(partialAssistant.isPartial)
        assertTrue(partialAssistant.content.contains("先算一下"))

        val persistedToolMsg = customVm.persistedMessages.value.first {
            it.role == ContextWindowBuilder.ROLE_TOOL
        }
        val decodedTraces = ToolTraceCodec.decode(persistedToolMsg.toolCallsJson)
        assertEquals(1, decodedTraces.size)
        assertEquals(ToolCallStatus.ERROR, decodedTraces.single().status)
        assertEquals("已中断", decodedTraces.single().resultPreview)
        assertFalse(customVm.keepScreenOn.value)
    }

    @Test
    fun coldStart_autoSelectsLatestConversationAfterInitialEmptyEmission() = runBlocking {
        val vm = createViewModel()
        assertNull(vm.activeConversationId.value)

        // Simulate Room returning persisted rows in a single query emission after an initial empty StateFlow emission.
        delay(30L)
        fakeDao.seedConversations(
            ConversationEntity(
                id = "conv-older",
                title = "较早对话",
                createdAt = 100L,
                updatedAt = 100L
            ),
            ConversationEntity(
                id = "conv-latest",
                title = "最新对话",
                createdAt = 200L,
                updatedAt = 500L
            )
        )

        waitUntil { vm.activeConversationId.value == "conv-latest" }
        assertEquals("conv-latest", vm.activeConversationId.value)
    }

    @Test
    fun importLocalJsonFile_andSettingsMutationsWork() = runBlocking {
        val vm = createViewModel()

        // Missing file -> error banner mentioning wristmind-config.json
        vm.importLocalJsonFile()
        waitUntil { vm.importBanner.value != null }
        assertTrue(vm.importBanner.value!!.isError)
        assertTrue(vm.importBanner.value!!.message.contains(MainViewModel.LOCAL_CONFIG_FILENAME))

        // Invalid JSON -> error banner
        val target = File(localImportDir, MainViewModel.LOCAL_CONFIG_FILENAME)
        target.writeText("{invalid", Charsets.UTF_8)
        vm.importLocalJsonFile()
        waitUntil { vm.importBanner.value?.message == "JSON 格式或字段无效" }
        assertTrue(vm.importBanner.value!!.isError)

        // Valid config JSON -> updates configFlow and activeModel
        val exported = AppConfig.default().copy(
            providers = listOf(
                ProviderConfig(
                    id = "p-imported",
                    name = "DeepSeek",
                    baseUrl = "https://api.deepseek.com/v1",
                    apiKey = "sk-abc",
                    models = listOf(
                        ModelConfig(id = "m-chat", displayName = "DS-Chat", modelId = "deepseek-chat"),
                        ModelConfig(id = "m-r1", displayName = "DS-R1", modelId = "deepseek-reasoner")
                    )
                )
            ),
            activeProviderId = "p-imported",
            activeModelId = "m-chat"
        )
        target.writeText(json.encodeToString(AppConfig.serializer(), exported), Charsets.UTF_8)

        vm.importLocalJsonFile()
        waitUntil { vm.importBanner.value?.isError == false }
        assertEquals("DS-Chat", vm.activeModel.value?.model?.displayName)
        assertEquals(2, vm.allModels.value.size)

        vm.selectModel("p-imported", "m-r1")
        assertEquals("DS-R1", vm.activeModel.value?.model?.displayName)

        vm.setFontScale(FontScaleOption.LARGE)
        assertEquals(FontScaleOption.LARGE, vm.configFlow.value.fontScale)

        vm.setAgentEnabled(false)
        assertFalse(vm.configFlow.value.agentEnabled)

        vm.updateToolToggles { it.copy(webSearch = false) }
        assertFalse(vm.configFlow.value.toolToggles.webSearch)
    }

    @Test
    fun lanServerLifecycle_togglesKeepScreenOnAndGeneratesQrMatrix() = runBlocking {
        val vm = createViewModel()
        assertFalse(vm.keepScreenOn.value)

        vm.startLanServer("127.0.0.1")
        waitUntil { vm.lanUiState.value.isRunning && vm.lanUiState.value.qrMatrix != null }

        assertTrue(vm.keepScreenOn.value)
        val session = vm.lanUiState.value.session!!
        assertTrue(session.plainUrl.startsWith("http://127.0.0.1:"))
        assertEquals(4, session.pin.length)

        vm.stopLanServer()
        waitUntil { !vm.lanUiState.value.isRunning }
        assertFalse(vm.keepScreenOn.value)
    }

    @Test
    fun lanServerIdleTimeout_updatesLanUiStateAndClearsKeepScreenOn() = runBlocking {
        val registry = ToolRegistry(listOf(CalculateTool()))
        val engine = AgentEngine(
            clientProvider = OkHttpFactory::clientFor,
            toolRegistry = registry,
            coalesceIntervalMs = 15L
        )
        val vm = MainViewModel(
            configRepository = configRepo,
            chatDao = fakeDao,
            agentEngine = engine,
            localImportDir = localImportDir,
            lanServerFactory = { onSynced, onStopped ->
                LanConfigServer(
                    configRepository = configRepo,
                    modelTester = OpenAiModelTester::test,
                    idleTimeoutMs = 120L,
                    onConfigSynced = onSynced,
                    onStopped = onStopped
                )
            }
        )

        vm.startLanServer("127.0.0.1")
        waitUntil { vm.lanUiState.value.isRunning && vm.keepScreenOn.value }

        waitUntil(timeoutMs = 3_000L) {
            !vm.lanUiState.value.isRunning && !vm.keepScreenOn.value
        }

        assertFalse(vm.lanUiState.value.isRunning)
        assertNull(vm.lanUiState.value.session)
        assertNull(vm.lanUiState.value.qrMatrix)
        assertEquals("配置服务因超时已自动停止", vm.lanUiState.value.notice)
        assertFalse(vm.keepScreenOn.value)
    }

    @Test
    fun isCurrentlyGenerating_returnsTrueDuringEarlyIoWindowBeforeLiveTurnState() = runBlocking {
        configureModel()
        val enteredIo = CountDownLatch(1)
        val releaseIo = CountDownLatch(1)
        val blockingDao = object : ChatDao by fakeDao {
            override suspend fun getMessagesOnce(conversationId: String): List<MessageEntity> {
                enteredIo.countDown()
                releaseIo.await(3, TimeUnit.SECONDS)
                return fakeDao.getMessagesOnce(conversationId)
            }
        }
        val engine = AgentEngine(
            clientProvider = OkHttpFactory::clientFor,
            toolRegistry = ToolRegistry(listOf(CalculateTool())),
            coalesceIntervalMs = 15L
        )
        val vm = MainViewModel(
            configRepository = configRepo,
            chatDao = blockingDao,
            agentEngine = engine,
            localImportDir = localImportDir
        )

        assertFalse(vm.isCurrentlyGenerating())
        vm.sendMessage("早期窗口测试")

        waitUntil { enteredIo.count == 0L }
        assertNull(vm.liveTurnState.value)
        assertTrue(vm.isCurrentlyGenerating())

        vm.stopGeneration()
        assertFalse(vm.isCurrentlyGenerating())
        releaseIo.countDown()
        delay(30L)
        assertFalse(vm.isCurrentlyGenerating())
    }

    @Test
    fun stopLanServer_isIdempotentWhenNeverStartedOrStoppedRepeatedly() = runBlocking {
        val vm = createViewModel()
        // Calling stop before start must be a safe no-op with no timeout notice.
        vm.stopLanServer()
        assertFalse(vm.lanUiState.value.isRunning)
        assertNull(vm.lanUiState.value.notice)
        assertFalse(vm.keepScreenOn.value)

        vm.startLanServer("127.0.0.1")
        waitUntil { vm.lanUiState.value.isRunning && vm.keepScreenOn.value }

        // Simulate ON_STOP followed by Activity.onStop()
        vm.stopLanServer()
        vm.stopLanServer()
        assertFalse(vm.lanUiState.value.isRunning)
        assertNull(vm.lanUiState.value.session)
        assertNull(vm.lanUiState.value.qrMatrix)
        assertNull(vm.lanUiState.value.notice)
        assertFalse(vm.keepScreenOn.value)
    }

    @Test
    fun newConversation_resetsActiveConversationAndCreatesDistinctConversationOnNextSend() = runBlocking {
        configureModel()
        val vm = createViewModel()
        server.enqueue(
            sseBody(
                """{"choices":[{"delta":{"content":"第一段回复。"},"finish_reason":"stop"}]}"""
            )
        )
        server.enqueue(
            sseBody(
                """{"choices":[{"delta":{"content":"第二段回复。"},"finish_reason":"stop"}]}"""
            )
        )

        vm.sendMessage("第一条消息")
        waitUntil {
            !vm.isGenerating.value &&
                vm.activeConversationId.value != null &&
                vm.persistedMessages.value.any { it.role == ContextWindowBuilder.ROLE_ASSISTANT }
        }
        val firstId = vm.activeConversationId.value!!
        assertEquals(2, fakeDao.getMessagesOnce(firstId).size)

        vm.newConversation()
        assertNull(vm.activeConversationId.value)
        assertEquals(0, vm.persistedMessages.value.size)

        vm.sendMessage("新对话消息")
        waitUntil {
            !vm.isGenerating.value &&
                vm.activeConversationId.value != null &&
                vm.persistedMessages.value.any { it.role == ContextWindowBuilder.ROLE_ASSISTANT }
        }
        val secondId = vm.activeConversationId.value!!
        assertTrue(firstId != secondId)
        assertEquals(2, fakeDao.getMessagesOnce(firstId).size)
        assertEquals(2, fakeDao.getMessagesOnce(secondId).size)
        assertEquals(2, vm.conversations.value.size)
    }

    @Test
    fun retryFromMessage_createsSiblingAssistantBranchAndAllowsSwitching() = runBlocking {
        configureModel()
        val vm = createViewModel()
        server.enqueue(sseBody("""{"choices":[{"delta":{"content":"第一版作文"},"finish_reason":"stop"}]}"""))
        server.enqueue(sseBody("""{"choices":[{"delta":{"content":"第二版作文"},"finish_reason":"stop"}]}"""))

        vm.sendMessage("写一篇议论文")
        waitUntil {
            !vm.isGenerating.value &&
                vm.persistedMessages.value.any { it.content == "第一版作文" }
        }
        val firstAssistant = vm.persistedMessages.value.last { it.role == ContextWindowBuilder.ROLE_ASSISTANT }

        vm.retryFromMessage(firstAssistant.id)
        waitUntil {
            !vm.isGenerating.value &&
                vm.persistedMessages.value.any { it.content == "第二版作文" }
        }
        val secondAssistant = vm.persistedMessages.value.last { it.role == ContextWindowBuilder.ROLE_ASSISTANT }
        assertTrue(firstAssistant.id != secondAssistant.id)
        assertEquals(1, vm.persistedMessages.value.count { it.role == ContextWindowBuilder.ROLE_USER })
        assertEquals(2, vm.activeBranchMap.value[secondAssistant.id]?.count)
        assertEquals(1, vm.activeBranchMap.value[secondAssistant.id]?.index)

        // Switch back to version 1
        val branchInfo = vm.activeBranchMap.value[secondAssistant.id]!!
        vm.switchBranch(branchInfo.branchNodeId, -1)
        waitUntil {
            vm.persistedMessages.value.any { it.content == "第一版作文" }
        }
        assertFalse(vm.persistedMessages.value.any { it.content == "第二版作文" })
    }

    @Test
    fun branchFromIntermediateAssistant_preservesOldBranchAndSwitchesCleanly() = runBlocking {
        configureModel()
        val vm = createViewModel()
        server.enqueue(sseBody("""{"choices":[{"delta":{"content":"A1"},"finish_reason":"stop"}]}"""))
        server.enqueue(sseBody("""{"choices":[{"delta":{"content":"A2-old"},"finish_reason":"stop"}]}"""))
        server.enqueue(sseBody("""{"choices":[{"delta":{"content":"A2-new"},"finish_reason":"stop"}]}"""))

        vm.sendMessage("Q1")
        waitUntil { !vm.isGenerating.value && vm.persistedMessages.value.any { it.content == "A1" } }
        val a1 = vm.persistedMessages.value.last { it.content == "A1" }

        vm.sendMessage("Q2-old")
        waitUntil { !vm.isGenerating.value && vm.persistedMessages.value.any { it.content == "A2-old" } }

        vm.prepareBranchFromAssistant(a1.id, turnNumber = 1)
        vm.sendMessage("Q2-new")
        waitUntil { !vm.isGenerating.value && vm.persistedMessages.value.any { it.content == "A2-new" } }
        assertEquals(listOf("Q1", "A1", "Q2-new", "A2-new"), vm.persistedMessages.value.map { it.content })

        val q2New = vm.persistedMessages.value.first { it.content == "Q2-new" }
        val branch = vm.activeBranchMap.value[q2New.id]!!
        assertEquals(2, branch.count)
        assertEquals(1, branch.index)

        vm.switchBranch(branch.branchNodeId, -1)
        waitUntil { vm.persistedMessages.value.any { it.content == "A2-old" } }
        assertEquals(listOf("Q1", "A1", "Q2-old", "A2-old"), vm.persistedMessages.value.map { it.content })
    }

    @Test
    fun editUserMessage_createsSiblingUserBranchWithoutLosingOriginal() = runBlocking {
        configureModel()
        val vm = createViewModel()
        server.enqueue(sseBody("""{"choices":[{"delta":{"content":"原回答"},"finish_reason":"stop"}]}"""))
        server.enqueue(sseBody("""{"choices":[{"delta":{"content":"改问后回答"},"finish_reason":"stop"}]}"""))

        vm.sendMessage("原提问")
        waitUntil { !vm.isGenerating.value && vm.persistedMessages.value.any { it.content == "原回答" } }
        val origUser = vm.persistedMessages.value.first { it.role == ContextWindowBuilder.ROLE_USER }

        vm.prepareEditUserMessage(origUser)
        assertEquals("原提问", vm.composeDraft.value.prefillText)
        assertTrue(vm.composeDraft.value.isBranching)
        assertNull(vm.composeDraft.value.parentMessageId)

        vm.sendMessage("新提问")
        waitUntil { !vm.isGenerating.value && vm.persistedMessages.value.any { it.content == "改问后回答" } }
        assertEquals(listOf("新提问", "改问后回答"), vm.persistedMessages.value.map { it.content })

        val newUser = vm.persistedMessages.value.first { it.content == "新提问" }
        val branch = vm.activeBranchMap.value[newUser.id]!!
        vm.switchBranch(branch.branchNodeId, -1)
        waitUntil { vm.persistedMessages.value.any { it.content == "原提问" } }
        assertEquals(listOf("原提问", "原回答"), vm.persistedMessages.value.map { it.content })
    }

    @Test
    fun readerMode_togglesKeepScreenOn() = runBlocking {
        val vm = createViewModel()
        assertFalse(vm.keepScreenOn.value)
        vm.setReaderActive(true)
        assertTrue(vm.keepScreenOn.value)
        vm.setReaderActive(false)
        assertFalse(vm.keepScreenOn.value)
    }

    @Test
    fun fetchModelsAndAddOrSelect_fetchesRemoteListAndDeduplicatesModels() = runBlocking {
        configureModel()
        val engine = AgentEngine(
            clientProvider = OkHttpFactory::clientFor,
            toolRegistry = ToolRegistry(listOf(CalculateTool())),
            coalesceIntervalMs = 15L
        )
        val vm = MainViewModel(
            configRepository = configRepo,
            chatDao = fakeDao,
            agentEngine = engine,
            localImportDir = localImportDir,
            modelFetcher = { _, _ ->
                FetchModelsResult(
                    ok = true,
                    models = listOf("gpt-test", "qwen-max"),
                    latencyMs = 25L,
                    message = "已获取 2 个模型"
                )
            }
        )

        vm.fetchModelsForProvider("p1")
        waitUntil { !vm.remoteModelsState.value.isLoading && vm.remoteModelsState.value.models.isNotEmpty() }
        assertEquals(listOf("gpt-test", "qwen-max"), vm.remoteModelsState.value.models)

        // First call adds new model and activates it
        vm.addOrSelectRemoteModel("p1", "qwen-max")
        val modelsAfterAdd = vm.configFlow.value.providers.single { it.id == "p1" }.models
        assertEquals(3, modelsAfterAdd.size)
        assertEquals("qwen-max", vm.activeModel.value?.model?.modelId)

        // Second call selects existing model without creating a duplicate
        vm.addOrSelectRemoteModel("p1", "gpt-test")
        val modelsAfterSelect = vm.configFlow.value.providers.single { it.id == "p1" }.models
        assertEquals(3, modelsAfterSelect.size)
        assertEquals("gpt-test", vm.activeModel.value?.model?.modelId)
    }

    private class InMemoryChatDao : ChatDao {
        private val conversationsState = MutableStateFlow<List<ConversationEntity>>(emptyList())
        private val messagesState = MutableStateFlow<List<MessageEntity>>(emptyList())

        fun seedConversations(vararg items: ConversationEntity) {
            conversationsState.value = items.toList()
        }

        override fun observeConversations(): Flow<List<ConversationEntity>> =
            conversationsState.map { list -> list.sortedByDescending { it.updatedAt } }

        override fun observeMessages(conversationId: String): Flow<List<MessageEntity>> =
            messagesState.map { list ->
                list.filter { it.conversationId == conversationId }.sortedBy { it.createdAt }
            }

        override suspend fun getMessagesOnce(conversationId: String): List<MessageEntity> =
            messagesState.value.filter { it.conversationId == conversationId }.sortedBy { it.createdAt }

        override suspend fun upsertConversation(conversation: ConversationEntity) {
            val current = conversationsState.value.toMutableList()
            val idx = current.indexOfFirst { it.id == conversation.id }
            if (idx >= 0) current[idx] = conversation else current.add(conversation)
            conversationsState.value = current
        }

        override suspend fun insertMessage(message: MessageEntity) {
            val current = messagesState.value.toMutableList()
            val idx = current.indexOfFirst { it.id == message.id }
            if (idx >= 0) current[idx] = message else current.add(message)
            messagesState.value = current
        }

        override suspend fun updateMessage(message: MessageEntity) {
            insertMessage(message)
        }

        override suspend fun updateActiveLeaf(conversationId: String, activeLeafId: String?, updatedAt: Long) {
            conversationsState.value = conversationsState.value.map { conv ->
                if (conv.id == conversationId) {
                    conv.copy(activeLeafId = activeLeafId, updatedAt = updatedAt)
                } else {
                    conv
                }
            }
        }

        override suspend fun deleteConversation(conversationId: String) {
            conversationsState.value = conversationsState.value.filterNot { it.id == conversationId }
            messagesState.value = messagesState.value.filterNot { it.conversationId == conversationId }
        }

        override suspend fun clearAll() {
            conversationsState.value = emptyList()
            messagesState.value = emptyList()
        }
    }
}
