package com.wristmind.app.data.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Base64

class ConfigRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    /**
     * Deterministic in-memory/XOR Base64 cipher for JVM unit tests.
     */
    private class TestXorCipher : SecretCipher {
        private val key = "wristmind-test-key".toByteArray(Charsets.UTF_8)

        override fun encrypt(plain: String): String {
            if (plain.isEmpty()) return ""
            val bytes = plain.toByteArray(Charsets.UTF_8)
            val xored = ByteArray(bytes.size) { i ->
                (bytes[i].toInt() xor key[i % key.size].toInt()).toByte()
            }
            return "testenc:" + Base64.getEncoder().encodeToString(xored)
        }

        override fun decrypt(encoded: String): String {
            if (encoded.isEmpty()) return ""
            if (!encoded.startsWith("testenc:")) return encoded
            val raw = Base64.getDecoder().decode(encoded.removePrefix("testenc:"))
            val restored = ByteArray(raw.size) { i ->
                (raw[i].toInt() xor key[i % key.size].toInt()).toByte()
            }
            return String(restored, Charsets.UTF_8)
        }
    }

    private fun newStorageFile(name: String = "config.json"): File =
        File(tempFolder.root, name)

    private fun sampleConfig(
        providerKey: String = "sk-secret-123456",
        searchKey: String = "tvly-search-987654",
        proxyPassword: String = "proxy-pass-secret",
        systemPromptOverride: String? = null
    ): AppConfig {
        val model = ModelConfig(
            id = "m1",
            displayName = "GPT-4o Mini",
            modelId = "gpt-4o-mini",
            supportsTools = true,
            temperature = 0.7f,
            maxTokens = 2048,
            systemPromptOverride = systemPromptOverride
        )
        val provider = ProviderConfig(
            id = "p1",
            name = "OpenAI",
            baseUrl = "https://api.openai.com/v1",
            apiKey = providerKey,
            models = listOf(model)
        )
        return AppConfig.default().copy(
            providers = listOf(provider),
            activeProviderId = "p1",
            activeModelId = "m1",
            searchConfig = SearchConfig(
                provider = SearchProviderType.TAVILY,
                apiKey = searchKey,
                searxngUrl = ""
            ),
            proxyConfig = ProxyConfig(
                enabled = true,
                host = "192.168.1.10",
                port = 7890,
                username = "watch",
                password = proxyPassword
            )
        )
    }

    @Test
    fun saveAndLoad_encryptsSecretsAtRest() {
        val file = newStorageFile()
        val cipher = TestXorCipher()
        val repo = ConfigRepository(file, cipher)
        val original = sampleConfig(
            providerKey = "sk-secret-123456",
            searchKey = "tvly-secret-654321",
            proxyPassword = "proxy-secret-9999"
        )

        repo.save(original)

        val diskContents = file.readText(Charsets.UTF_8)
        assertFalse("Provider key must not appear in plaintext on disk", diskContents.contains("sk-secret-123456"))
        assertFalse("Search key must not appear in plaintext on disk", diskContents.contains("tvly-secret-654321"))
        assertFalse("Proxy password must not appear in plaintext on disk", diskContents.contains("proxy-secret-9999"))
        assertTrue("Encrypted prefix should be stored on disk", diskContents.contains("testenc:"))

        val reloadedRepo = ConfigRepository(file, cipher)
        val loaded = reloadedRepo.load()
        assertEquals("sk-secret-123456", loaded.providers.single().apiKey)
        assertEquals("tvly-secret-654321", loaded.searchConfig.apiKey)
        assertEquals("proxy-secret-9999", loaded.proxyConfig.password)
        assertEquals(original, loaded)
    }

    @Test
    fun toMaskedView_masksKeysAndMergePreservesRealKeys() {
        val file = newStorageFile()
        val repo = ConfigRepository(file, TestXorCipher())
        val initial = sampleConfig(
            providerKey = "sk-1234567890abcdef",
            searchKey = "tvly-abcdef123456",
            proxyPassword = "my-proxy-password"
        )
        repo.save(initial)

        val masked = repo.toMaskedView()
        assertEquals("sk-****cdef", masked.providers.single().apiKey)
        assertEquals("tvl****3456", masked.searchConfig.apiKey)
        assertEquals("my-****word", masked.proxyConfig.password)

        // Blank proxy password remains blank in masked view
        val noProxyPass = initial.copy(proxyConfig = initial.proxyConfig.copy(password = ""))
        assertEquals("", repo.toMaskedView(noProxyPass).proxyConfig.password)

        // Client edits fontScale and globalSystemPrompt and echoes back masked secrets
        val clientUpdate = masked.copy(
            fontScale = FontScaleOption.LARGE,
            globalSystemPrompt = "Keep answers under 50 words."
        )
        val merged = repo.mergeAndSaveFromClient(clientUpdate)

        assertEquals(FontScaleOption.LARGE, merged.fontScale)
        assertEquals("Keep answers under 50 words.", merged.globalSystemPrompt)
        assertEquals("sk-1234567890abcdef", merged.providers.single().apiKey)
        assertEquals("tvly-abcdef123456", merged.searchConfig.apiKey)
        assertEquals("my-proxy-password", merged.proxyConfig.password)

        // Blank incoming preserves existing non-blank key, while __CLEAR__ clears it
        val blankKeyUpdate = merged.copy(
            providers = listOf(merged.providers.single().copy(apiKey = "")),
            searchConfig = merged.searchConfig.copy(apiKey = ConfigRepository.CLEAR_SENTINEL),
            proxyConfig = merged.proxyConfig.copy(password = ConfigRepository.CLEAR_SENTINEL)
        )
        val afterClear = repo.mergeAndSaveFromClient(blankKeyUpdate)
        assertEquals("sk-1234567890abcdef", afterClear.providers.single().apiKey)
        assertEquals("", afterClear.searchConfig.apiKey)
        assertEquals("", afterClear.proxyConfig.password)
    }

    @Test
    fun exportJson_redactsByDefaultAndIncludesWhenOptedIn() {
        val file = newStorageFile()
        val cipher = TestXorCipher()
        val repo = ConfigRepository(file, cipher)
        val original = sampleConfig(
            providerKey = "sk-export-secret-1",
            searchKey = "tvly-export-secret-2",
            proxyPassword = "proxy-export-secret-3"
        )
        repo.save(original)

        val redactedJson = repo.exportJson(includeSecrets = false)
        assertFalse(redactedJson.contains("sk-export-secret-1"))
        assertFalse(redactedJson.contains("tvly-export-secret-2"))
        assertFalse(redactedJson.contains("proxy-export-secret-3"))

        val fullJson = repo.exportJson(includeSecrets = true)
        assertTrue(fullJson.contains("sk-export-secret-1"))
        assertTrue(fullJson.contains("tvly-export-secret-2"))
        assertTrue(fullJson.contains("proxy-export-secret-3"))

        val targetRepo = ConfigRepository(newStorageFile("imported.json"), cipher)
        val importResult = targetRepo.importJson(fullJson)
        assertTrue(importResult.isSuccess)
        assertEquals(original, importResult.getOrThrow())
        assertEquals("sk-export-secret-1", targetRepo.load().providers.single().apiKey)
    }

    @Test
    fun importJson_rejectsMalformedJsonWithoutCorruptingExistingConfig() {
        val file = newStorageFile()
        val repo = ConfigRepository(file, TestXorCipher())
        val original = sampleConfig(providerKey = "sk-keep-intact")
        repo.save(original)

        val malformedResult = repo.importJson("{ invalid json !!!")
        assertTrue(malformedResult.isFailure)
        assertEquals(original, repo.configFlow.value)
        assertEquals(original, repo.load())

        val incompleteResult = repo.importJson("{}")
        assertTrue(incompleteResult.isFailure)
        assertEquals(original, repo.configFlow.value)
    }

    @Test
    fun resolveActiveModel_appliesSystemPromptOverrideOrGlobalDefault() {
        val file = newStorageFile()
        val repo = ConfigRepository(file, TestXorCipher())

        // No active provider/model -> null
        repo.save(AppConfig.default())
        assertNull(repo.resolveActiveModel())

        // Per-model override takes precedence over global prompt
        val withOverride = sampleConfig(systemPromptOverride = "Model specific prompt")
            .copy(globalSystemPrompt = "Global default prompt")
        repo.save(withOverride)
        val resolvedOverride = repo.resolveActiveModel()
        assertNotNull(resolvedOverride)
        assertEquals("Model specific prompt", resolvedOverride!!.effectiveSystemPrompt)

        // Blank override falls back to global prompt
        val withBlankOverride = sampleConfig(systemPromptOverride = "   ")
            .copy(globalSystemPrompt = "Global default prompt")
        repo.save(withBlankOverride)
        val resolvedBlank = repo.resolveActiveModel()
        assertNotNull(resolvedBlank)
        assertEquals("Global default prompt", resolvedBlank!!.effectiveSystemPrompt)

        // Null override falls back to global prompt
        val withNullOverride = sampleConfig(systemPromptOverride = null)
            .copy(globalSystemPrompt = "Global default prompt")
        repo.save(withNullOverride)
        val resolvedNull = repo.resolveActiveModel()
        assertNotNull(resolvedNull)
        assertEquals("Global default prompt", resolvedNull!!.effectiveSystemPrompt)
    }

    @Test
    fun defaultConfig_providesChineseSmartwatchDefaults() {
        val defaults = AppConfig.default()
        assertEquals(SearchProviderType.FREE_FALLBACK, defaults.searchConfig.provider)
        assertEquals(FontScaleOption.MEDIUM, defaults.fontScale)
        assertEquals(
            ToolToggles(webSearch = true, calculate = true, countText = true, fetchWebpage = true, getCurrentTime = true),
            defaults.toolToggles
        )
        assertEquals(
            listOf("语文作文", "英语作文", "精简解释", "翻译中文", "列要点", "核对计算"),
            defaults.quickPrompts.map { it.label }
        )
        assertTrue(defaults.globalSystemPrompt.contains("850"))
        assertTrue(defaults.globalSystemPrompt.contains("180"))
        assertTrue(defaults.globalSystemPrompt.contains("count_text"))
    }

    @Test
    fun load_upgradesLegacyDefaultPromptAndQuickPromptsWithoutTouchingCustomValues() {
        val file = newStorageFile("legacy.json")
        val cipher = TestXorCipher()
        val legacyConfig = AppConfig.default().copy(
            providers = listOf(
                ProviderConfig(
                    id = "p1",
                    name = "Qwen",
                    baseUrl = "https://example.com/v1",
                    apiKey = "sk-keep-me",
                    models = listOf(ModelConfig(id = "m1", displayName = "Qwen", modelId = "qwen"))
                )
            ),
            activeProviderId = "p1",
            activeModelId = "m1",
            globalSystemPrompt = AppConfig.LEGACY_DEFAULT_SYSTEM_PROMPT,
            quickPrompts = listOf(
                QuickPrompt("concise", "精简解释", "old1"),
                QuickPrompt("translate", "翻译中文", "old2"),
                QuickPrompt("bullets", "列要点", "old3"),
                QuickPrompt("verify_calc", "核对计算", "old4")
            )
        )
        ConfigRepository(file, cipher).save(legacyConfig)

        val upgraded = ConfigRepository(file, cipher).load()
        assertEquals(AppConfig.DEFAULT_SYSTEM_PROMPT, upgraded.globalSystemPrompt)
        assertEquals(
            listOf("语文作文", "英语作文", "精简解释", "翻译中文", "列要点", "核对计算"),
            upgraded.quickPrompts.map { it.label }
        )
        assertEquals("sk-keep-me", upgraded.providers.single().apiKey)

        // Custom prompt and quick prompts must remain untouched
        val customConfig = upgraded.copy(
            globalSystemPrompt = "My custom system prompt",
            quickPrompts = listOf(QuickPrompt("custom", "自定义", "Custom text"))
        )
        val customFile = newStorageFile("custom.json")
        val customRepo = ConfigRepository(customFile, cipher)
        customRepo.save(customConfig)
        val reloadedCustom = ConfigRepository(customFile, cipher).load()
        assertEquals("My custom system prompt", reloadedCustom.globalSystemPrompt)
        assertEquals(listOf("自定义"), reloadedCustom.quickPrompts.map { it.label })
    }

    @Test
    fun resolveActiveModel_appendsPromptPresetInstructionOnlyWhenNonGeneral() {
        val file = newStorageFile("preset.json")
        val repo = ConfigRepository(file, TestXorCipher())
        val base = sampleConfig().copy(globalSystemPrompt = "Base prompt", activePromptPreset = PromptPreset.GENERAL)
        repo.save(base)
        assertEquals("Base prompt", repo.resolveActiveModel()!!.effectiveSystemPrompt)

        repo.save(base.copy(activePromptPreset = PromptPreset.CHINESE_ESSAY))
        val zhPrompt = repo.resolveActiveModel()!!.effectiveSystemPrompt
        assertTrue(zhPrompt.startsWith("Base prompt\n\n"))
        assertTrue(zhPrompt.contains("850"))
        assertTrue(zhPrompt.contains("count_text"))

        repo.save(base.copy(activePromptPreset = PromptPreset.ENGLISH_ESSAY))
        val enPrompt = repo.resolveActiveModel()!!.effectiveSystemPrompt
        assertTrue(enPrompt.contains("180"))
        assertTrue(enPrompt.contains("count_text"))

        repo.save(base.copy(activePromptPreset = PromptPreset.STEM_SOLVER))
        val stemPrompt = repo.resolveActiveModel()!!.effectiveSystemPrompt
        assertTrue(stemPrompt.contains("calculate"))
    }

    @Test
    fun androidKeystoreCipher_fallsBackGracefullyWhenKeystoreUnavailable() {
        val cipher = AndroidKeystoreCipher()
        assertEquals("", cipher.encrypt(""))
        assertEquals("", cipher.decrypt(""))

        val encrypted = cipher.encrypt("sk-fallback-test-1234")
        assertTrue("Expected obf:v1: fallback prefix on JVM, got: $encrypted", encrypted.startsWith("obf:v1:"))
        assertFalse(encrypted.contains("sk-fallback-test-1234"))
        assertEquals("sk-fallback-test-1234", cipher.decrypt(encrypted))
    }
}
