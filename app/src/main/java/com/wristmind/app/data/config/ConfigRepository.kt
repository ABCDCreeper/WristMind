package com.wristmind.app.data.config

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

data class ResolvedModel(
    val provider: ProviderConfig,
    val model: ModelConfig,
    val effectiveSystemPrompt: String
)

class ConfigRepository(
    private val storageFile: File,
    private val cipher: SecretCipher
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val lock = Any()
    private val _configFlow = MutableStateFlow(readFromDiskOrDefault())
    val configFlow: StateFlow<AppConfig> = _configFlow.asStateFlow()

    fun load(): AppConfig = synchronized(lock) {
        val loaded = readFromDiskOrDefault()
        _configFlow.value = loaded
        loaded
    }

    fun save(config: AppConfig) = synchronized(lock) {
        val encryptedConfig = transformSecrets(config) { secret ->
            if (secret.isEmpty()) "" else cipher.encrypt(secret)
        }
        val serialized = json.encodeToString(AppConfig.serializer(), encryptedConfig)
        writeAtomically(serialized)
        _configFlow.value = config
    }

    fun toMaskedView(config: AppConfig = configFlow.value): AppConfig =
        transformSecrets(config) { secret -> maskSecret(secret) }

    fun mergeAndSaveFromClient(incoming: AppConfig): AppConfig = synchronized(lock) {
        val existing = _configFlow.value
        val existingProvidersById = existing.providers.associateBy { it.id }

        val mergedProviders = incoming.providers.map { provider ->
            val previousKey = existingProvidersById[provider.id]?.apiKey
            provider.copy(apiKey = resolveMergedSecret(provider.apiKey, previousKey))
        }
        val mergedSearch = incoming.searchConfig.copy(
            apiKey = resolveMergedSecret(incoming.searchConfig.apiKey, existing.searchConfig.apiKey)
        )
        val mergedProxy = incoming.proxyConfig.copy(
            password = resolveMergedSecret(incoming.proxyConfig.password, existing.proxyConfig.password)
        )

        val merged = incoming.copy(
            providers = mergedProviders,
            searchConfig = mergedSearch,
            proxyConfig = mergedProxy
        )
        save(merged)
        merged
    }

    fun exportJson(includeSecrets: Boolean): String {
        val current = _configFlow.value
        val payload = if (includeSecrets) {
            current
        } else {
            transformSecrets(current) { "" }
        }
        return json.encodeToString(AppConfig.serializer(), payload)
    }

    fun importJson(rawJson: String): Result<AppConfig> = synchronized(lock) {
        runCatching {
            val parsed = json.decodeFromString(AppConfig.serializer(), rawJson)
            save(parsed)
            parsed
        }
    }

    fun resolveActiveModel(): ResolvedModel? {
        val current = _configFlow.value
        val providerId = current.activeProviderId ?: return null
        val modelId = current.activeModelId ?: return null
        val provider = current.providers.firstOrNull { it.id == providerId } ?: return null
        val model = provider.models.firstOrNull { it.id == modelId } ?: return null
        val basePrompt = model.systemPromptOverride?.takeIf { it.isNotBlank() }
            ?: current.globalSystemPrompt
        val presetDirective = current.activePromptPreset.promptInstruction()
        val effectivePrompt = when {
            presetDirective.isBlank() -> basePrompt
            basePrompt.isBlank() -> presetDirective
            else -> "$basePrompt\n\n$presetDirective"
        }
        return ResolvedModel(
            provider = provider,
            model = model,
            effectiveSystemPrompt = effectivePrompt
        )
    }

    private fun readFromDiskOrDefault(): AppConfig {
        if (!storageFile.exists()) return AppConfig.default()
        return runCatching {
            val raw = storageFile.readText(Charsets.UTF_8)
            if (raw.isBlank()) return@runCatching AppConfig.default()
            val stored = json.decodeFromString(AppConfig.serializer(), raw)
            val decrypted = transformSecrets(stored) { encoded ->
                if (encoded.isEmpty()) "" else cipher.decrypt(encoded)
            }
            upgradeLegacyDefaults(decrypted)
        }.getOrElse { AppConfig.default() }
    }

    private fun upgradeLegacyDefaults(config: AppConfig): AppConfig {
        val upgradedPrompt = if (config.globalSystemPrompt.trim() == AppConfig.LEGACY_DEFAULT_SYSTEM_PROMPT) {
            AppConfig.DEFAULT_SYSTEM_PROMPT
        } else {
            config.globalSystemPrompt
        }
        val upgradedQuickPrompts = if (config.quickPrompts.map { it.id } == AppConfig.LEGACY_DEFAULT_QUICK_PROMPT_IDS) {
            AppConfig.default().quickPrompts
        } else {
            config.quickPrompts
        }
        return if (upgradedPrompt == config.globalSystemPrompt && upgradedQuickPrompts == config.quickPrompts) {
            config
        } else {
            config.copy(
                globalSystemPrompt = upgradedPrompt,
                quickPrompts = upgradedQuickPrompts
            )
        }
    }

    private fun writeAtomically(contents: String) {
        val parent = storageFile.parentFile
        if (parent != null && !parent.exists()) {
            parent.mkdirs()
        }
        val tmpFile = File(parent ?: File("."), "${storageFile.name}.tmp")
        tmpFile.writeText(contents, Charsets.UTF_8)
        try {
            Files.move(
                tmpFile.toPath(),
                storageFile.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(
                tmpFile.toPath(),
                storageFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING
            )
        }
    }

    private fun transformSecrets(config: AppConfig, transform: (String) -> String): AppConfig =
        config.copy(
            providers = config.providers.map { it.copy(apiKey = transform(it.apiKey)) },
            searchConfig = config.searchConfig.copy(apiKey = transform(config.searchConfig.apiKey)),
            proxyConfig = config.proxyConfig.copy(password = transform(config.proxyConfig.password))
        )

    private fun maskSecret(secret: String): String {
        if (secret.isBlank()) return ""
        if (secret.length <= MIN_PARTIAL_MASK_LENGTH) return MASK_PLACEHOLDER
        return secret.take(3) + MASK_PLACEHOLDER + secret.takeLast(4)
    }

    private fun resolveMergedSecret(incoming: String, existing: String?): String {
        if (incoming == CLEAR_SENTINEL) return ""
        if (existing.isNullOrBlank()) {
            return if (isMaskedSecret(incoming, null)) "" else incoming
        }
        if (incoming.isBlank() || isMaskedSecret(incoming, existing)) {
            return existing
        }
        return incoming
    }

    private fun isMaskedSecret(value: String, existing: String?): Boolean {
        if (value == MASK_PLACEHOLDER) return true
        if (existing != null && value == maskSecret(existing)) return true
        return MASKED_PATTERN.matches(value)
    }

    companion object {
        const val CLEAR_SENTINEL = "__CLEAR__"
        private const val MASK_PLACEHOLDER = "****"
        private const val MIN_PARTIAL_MASK_LENGTH = 8
        private val MASKED_PATTERN = Regex("^.{0,6}\\*{4}.{0,6}$")
    }
}
