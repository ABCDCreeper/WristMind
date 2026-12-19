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
enum class PromptPreset {
    GENERAL,
    CHINESE_ESSAY,
    ENGLISH_ESSAY,
    STEM_SOLVER;

    fun shortLabel(): String = when (this) {
        GENERAL -> "通用"
        CHINESE_ESSAY -> "语文"
        ENGLISH_ESSAY -> "英语"
        STEM_SOLVER -> "理科"
    }

    fun promptInstruction(): String = when (this) {
        GENERAL -> ""
        CHINESE_ESSAY ->
            "当前场景预设：语文议论文写作。请围绕题目立意鲜明、分论点清晰，结构为引论—本论—结论，分段明确，目标约 850 字（820~880 字），输出终稿前务必调用 count_text（mode=\"chinese\", target=850）核验字数。"
        ENGLISH_ESSAY ->
            "当前场景预设：英语作文写作。请使用自然地道的表达，结构清晰并分为 3~4 段，目标约 180 词（165~195 words），输出终稿前务必调用 count_text（mode=\"english\", target=180）核验词数。"
        STEM_SOLVER ->
            "当前场景预设：理科解题助手。请分步骤清晰作答，公式表达规范简洁，凡涉及数值计算、方程求解或单位换算务必优先调用 calculate 工具核验。"
    }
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
    val maxAgentRounds: Int = 5,
    val activePromptPreset: PromptPreset = PromptPreset.GENERAL
) {
    companion object {
        const val LEGACY_DEFAULT_SYSTEM_PROMPT =
            "你是一个运行在智能手表上的 AI 助手。请用简洁清晰的中文回答，控制篇幅，重点突出，适合小屏幕快速阅读。"

        val LEGACY_DEFAULT_QUICK_PROMPT_IDS = listOf("concise", "translate", "bullets", "verify_calc")

        const val DEFAULT_SYSTEM_PROMPT: String =
            "你是一个运行在智能手表上的 AI 助手。平时请用简洁清晰的中文回答，重点突出，适合小屏幕阅读。\n" +
                "写作专项规则：\n" +
                "1. 语文作文：默认写成议论文，字数控制在约 850 字（820~880 字），立意鲜明、论点清晰、结构严谨（引论—分论点本论—结论），分段明确。\n" +
                "2. 英语作文：字数控制在约 180 词（165~195 words），结构清晰，合理分段（一般 3~4 段），句式自然地道。\n" +
                "3. 字数核验：凡涉及语文作文、英语作文或用户指定字数/词数要求时，必须在输出终稿前调用 count_text 工具精确统计初稿字数/词数（中文传入 mode=\"chinese\" 与 target，英文传入 mode=\"english\" 与 target）；若偏少或偏多，先调整篇幅并再次调用 count_text 核验，达标后再输出完整终稿。"

        fun default(): AppConfig = AppConfig(
            providers = emptyList(),
            activeProviderId = null,
            activeModelId = null,
            globalSystemPrompt = DEFAULT_SYSTEM_PROMPT,
            quickPrompts = listOf(
                QuickPrompt(
                    id = "zh_essay",
                    label = "语文作文",
                    prompt = "请写一篇约850字的语文议论文，观点与结构清晰、合理分段，输出终稿前先调用 count_text 核对字数。题目/材料：",
                    autoSend = false
                ),
                QuickPrompt(
                    id = "en_essay",
                    label = "英语作文",
                    prompt = "请写一篇约180词的英语作文，结构清晰、合理分段，输出终稿前先调用 count_text 核对词数。题目/要求：",
                    autoSend = false
                ),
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
            maxAgentRounds = 5,
            activePromptPreset = PromptPreset.GENERAL
        )
    }
}
