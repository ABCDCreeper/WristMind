package com.wristmind.app.data.config

import kotlinx.serialization.Serializable

@Serializable
enum class SearchProviderType {
    FREE_FALLBACK,
    BOCHA,
    TAVILY,
    SERPER,
    BRAVE,
    SEARXNG
}

@Serializable
enum class FontScaleOption {
    SMALL,
    MEDIUM,
    LARGE
}

@Serializable
data class ToolToggles(
    val webSearch: Boolean = true,
    val calculate: Boolean = true,
    val countText: Boolean = true,
    val fetchWebpage: Boolean = true,
    val getCurrentTime: Boolean = true
)

@Serializable
data class SearchConfig(
    val provider: SearchProviderType = SearchProviderType.FREE_FALLBACK,
    val apiKey: String = "",
    val searxngUrl: String = ""
)

@Serializable
data class ProxyConfig(
    val enabled: Boolean = false,
    val host: String = "",
    val port: Int = 0,
    val username: String = "",
    val password: String = ""
)

@Serializable
data class QuickPrompt(
    val id: String,
    val label: String,
    val prompt: String,
    val autoSend: Boolean = false
)

@Serializable
data class ModelConfig(
    val id: String,
    val displayName: String,
    val modelId: String,
    val supportsTools: Boolean = true,
    val temperature: Float = 0.7f,
    val maxTokens: Int = 2048,
    val systemPromptOverride: String? = null
)

@Serializable
data class ProviderConfig(
    val id: String,
    val name: String,
    val baseUrl: String,
    val apiKey: String,
    val models: List<ModelConfig>
)

@Serializable
data class AppConfig(
    val providers: List<ProviderConfig>,
    val activeProviderId: String?,
    val activeModelId: String?,
    val globalSystemPrompt: String,
    val quickPrompts: List<QuickPrompt>,
    val agentEnabled: Boolean,
    val toolToggles: ToolToggles,
    val searchConfig: SearchConfig,
    val proxyConfig: ProxyConfig,
    val fontScale: FontScaleOption,
    val maxHistoryMessages: Int = 12,
    val maxHistoryChars: Int = 16000,
    val maxAgentRounds: Int = 5
) {
    companion object {
        fun default(): AppConfig = AppConfig(
            providers = emptyList(),
            activeProviderId = null,
            activeModelId = null,
            globalSystemPrompt = "你是一个运行在智能手表上的 AI 助手。请用简洁清晰的中文回答，控制篇幅，重点突出，适合小屏幕快速阅读。",
            quickPrompts = listOf(
                QuickPrompt(
                    id = "concise",
                    label = "精简解释",
                    prompt = "请用简明扼要的话解释以下内容，适合手表屏幕阅读：",
                    autoSend = false
                ),
                QuickPrompt(
                    id = "translate",
                    label = "翻译中文",
                    prompt = "请将以下内容自然准确地翻译成中文：",
                    autoSend = false
                ),
                QuickPrompt(
                    id = "bullets",
                    label = "列要点",
                    prompt = "请提炼出最核心的要点，分条简短列出：",
                    autoSend = false
                ),
                QuickPrompt(
                    id = "verify_calc",
                    label = "核对计算",
                    prompt = "请核对以下步骤和计算结果是否正确：",
                    autoSend = false
                )
            ),
            agentEnabled = true,
            toolToggles = ToolToggles(),
            searchConfig = SearchConfig(provider = SearchProviderType.FREE_FALLBACK),
            proxyConfig = ProxyConfig(),
            fontScale = FontScaleOption.MEDIUM,
            maxHistoryMessages = 12,
            maxHistoryChars = 16000,
            maxAgentRounds = 5
        )
    }
}
