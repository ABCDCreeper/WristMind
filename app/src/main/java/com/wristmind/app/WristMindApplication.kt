package com.wristmind.app

import android.app.Application
import com.wristmind.app.agent.AgentEngine
import com.wristmind.app.agent.tools.ToolRegistry
import com.wristmind.app.data.config.AndroidKeystoreCipher
import com.wristmind.app.data.config.ConfigRepository
import com.wristmind.app.data.db.ChatDao
import com.wristmind.app.data.db.WristMindDatabase
import com.wristmind.app.lan.LanConfigServer
import com.wristmind.app.lan.OpenAiModelTester
import com.wristmind.app.network.OkHttpFactory
import java.io.File

/**
 * WristMind standalone Wear OS / ColorOS Watch application entrypoint and dependency container.
 */
class WristMindApplication : Application() {

    val configRepository: ConfigRepository by lazy {
        ConfigRepository(
            storageFile = File(filesDir, CONFIG_FILE_NAME),
            cipher = AndroidKeystoreCipher()
        )
    }

    val database: WristMindDatabase by lazy {
        WristMindDatabase.getInstance(this)
    }

    val chatDao: ChatDao by lazy {
        database.chatDao()
    }

    val toolRegistry: ToolRegistry by lazy {
        ToolRegistry.createDefault(
            clientProvider = {
                OkHttpFactory.clientFor(configRepository.configFlow.value.proxyConfig)
            },
            searchConfigProvider = {
                configRepository.configFlow.value.searchConfig
            }
        )
    }

    val agentEngine: AgentEngine by lazy {
        AgentEngine(
            clientProvider = OkHttpFactory::clientFor,
            toolRegistry = toolRegistry,
            coalesceIntervalMs = 45L
        )
    }

    fun createLanConfigServer(
        onConfigSynced: () -> Unit,
        onStopped: () -> Unit = {}
    ): LanConfigServer = LanConfigServer(
        configRepository = configRepository,
        modelTester = OpenAiModelTester::test,
        onConfigSynced = onConfigSynced,
        onStopped = onStopped
    )

    companion object {
        private const val CONFIG_FILE_NAME = "wristmind_config.json"
    }
}
