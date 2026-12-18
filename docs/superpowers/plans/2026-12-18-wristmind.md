# WristMind Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build **WristMind**, a standalone, 60fps dual-watch LLM client with a local lightweight ReAct Agent and embedded LAN config server that runs smoothly on both Samsung Galaxy Watch 6 (One UI 8.0 / Wear OS 6 / round) and OPPO Watch 4 Pro (ColorOS Watch 3.0 / Android 11 / 378×496 rectangular / no GMS).

**Architecture:** Single-module Kotlin + Wear Compose Material 3 Android application (`com.wristmind.app`) with zero GMS dependencies, adaptive round/rectangular layouts driven by `LocalConfiguration.current.isScreenRound`, Room persistence, Android Keystore AES-GCM secret storage, OkHttp streaming OpenAI `/chat/completions` client with 45ms UI coalescing, block-level incremental Markdown rendering, 4 watch-local Agent tools, and a zero-dependency `ServerSocket` HTTP/1.1 LAN Config server.

**Tech Stack:** Kotlin 2.0.21, Gradle 8.7, AGP 8.6.1, KSP 2.0.21-1.0.25, `androidx.wear.compose:compose-material3:1.5.0` (+ `compose-foundation:1.5.0`, `compose-navigation:1.5.0`), Room 2.6.1, OkHttp 4.12.0, `kotlinx.serialization-json:1.7.3`, `kotlinx.coroutines:1.9.0`, `com.google.zxing:core:3.5.3`, JUnit 4 + OkHttp `MockWebServer` + `kotlinx-coroutines-test`.

**Spec:** `docs/superpowers/specs/2026-12-18-wristmind-design.md`

## Global Constraints

- `minSdk = 30`, `compileSdk = 35`, `targetSdk = 35`, JVM target 17.
- Zero GMS / Play Services / Firebase / Wear Data Layer dependencies; zero WebView.
- Never mix mobile `androidx.compose.material3` or legacy `androidx.wear.compose:compose-material` with `androidx.wear.compose:compose-material3:1.5.0`.
- Manifest MUST declare `<uses-feature android:name="android.hardware.type.watch" android:required="false" />`, `<uses-library android:name="com.google.android.wearable" android:required="false" />`, `<meta-data android:name="com.google.android.wearable.standalone" android:value="true" />`, and ONLY 3 permissions: `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`.
- Screen-on policy: dynamically set `FLAG_KEEP_SCREEN_ON` ONLY while generating or on the LAN Config screen; zero Foreground Service / `WAKE_LOCK` / `POST_NOTIFICATIONS`.
- Strict 5-screen architecture: Chat Home, Compose Input (native `BasicTextField`, no `RemoteInput`), History, Settings & Model Switcher (including local JSON ADB import), LAN Config Server.
- UI copy, default Quick Prompt Chips, error messages, and embedded zero-CDN LAN Config SPA are Simplified Chinese (`zh-CN`) first-class with 2–4 char compact watch labels; Android strings reside in `res/values/strings.xml`.
- OpenAI-compatible `/chat/completions` protocol only; max 5 ReAct tool rounds per user turn; 45ms SSE UI coalescing; 12-message / ~16,000-char default history window dropping completed prior turns' tool payloads.

## Review Focus

1. **Cross-chunk `<think>` tags and split UTF-8/SSE deltas**: `<think>` / `</think>` split across arbitrary chunk boundaries (e.g. `<thi` + `nk>`) or null/empty delta chunks must never corrupt reasoning vs. answer text or throw exceptions (pinned in Task 6 `SseParserTest`).
2. **HTTP 302 redirect SSRF bypass in `fetch_webpage`**: A public URL redirecting to `http://127.0.0.1:8765/api/config` or RFC1918/link-local/IPv6-ULA addresses must be blocked on every hop (pinned in Task 5 `ToolsTest`).
3. **API key clobbering on partial LAN Config edits**: Submitting masked placeholders (`sk-****abcd`) in `POST /api/config` when editing unrelated fields must preserve stored real keys; `GET /api/export` must default to redacted keys unless explicitly opted in (pinned in Task 2 `ConfigRepositoryTest` and Task 8 `LanConfigServerTest`).
4. **Non-standard OpenAI proxy `baseUrl` normalization & unsupported-tools HTTP 400 fallback**: `baseUrl` with trailing slashes, missing `/v1`, or already ending in `/chat/completions` must normalize cleanly; HTTP 400 indicating `tools` unsupported must retry once without `tools` and emit a non-blocking notice (pinned in Task 6 `SseParserTest` & `AgentLoopTest`).
5. **Pathological math inputs & unclosed streaming code fences**: `fact(100000)`, `2^999999999`, deeply nested parentheses, division by zero, and unclosed ```` ```kotlin ```` blocks mid-stream must terminate cleanly within bounds without OOM, stack overflow, or UI crashes (pinned in Task 4 `MathEngineTest` and Task 7 `MarkdownParserTest`).

---

## File Structure Overview

- Root build: `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradle/libs.versions.toml`, `.gitignore`, `app/build.gradle.kts`, `app/proguard-rules.pro`
- Manifest & resources: `app/src/main/AndroidManifest.xml`, `app/src/main/res/xml/network_security_config.xml`, `app/src/main/res/values/strings.xml`, launcher icon drawables
- `com.wristmind.app.data.config`: `AppConfig.kt`, `SecretCipher.kt`, `ConfigRepository.kt`
- `com.wristmind.app.data.db`: `Entities.kt`, `ChatDao.kt`, `WristMindDatabase.kt`
- `com.wristmind.app.data.chat`: `ContextWindowBuilder.kt`
- `com.wristmind.app.agent.tools`: `MathEngine.kt`, `AgentTool.kt`, `SsrfGuard.kt`, `CalculateTool.kt`, `WebSearchTool.kt`, `FetchWebpageTool.kt`, `TimeTool.kt`
- `com.wristmind.app.network`: `OkHttpFactory.kt`, `OpenAiModels.kt`, `SseStreamParser.kt`
- `com.wristmind.app.agent`: `AgentEngine.kt`
- `com.wristmind.app.ui.markdown`: `MarkdownBlocks.kt`, `IncrementalMarkdownParser.kt`
- `com.wristmind.app.lan`: `LanConfigServer.kt`, `LanWebUiHtml.kt`, `QrCodeMatrix.kt`
- `com.wristmind.app.ui`: `theme/WristMindTheme.kt`, `components/AdaptiveWatchScaffold.kt`, `components/MessageItems.kt`, `screens/ChatScreen.kt`, `screens/ComposeInputScreen.kt`, `screens/HistoryScreen.kt`, `screens/SettingsScreen.kt`, `screens/LanConfigScreen.kt`, `MainViewModel.kt`
- Entrypoints: `WristMindApplication.kt`, `MainActivity.kt`

---

### Task 1: Android SDK Platform 35 & Dual-Watch Project Scaffolding

**Files:**
- Create: `.gitignore`, `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradle/libs.versions.toml`
- Create: `app/build.gradle.kts`, `app/proguard-rules.pro`
- Create: `app/src/main/AndroidManifest.xml`, `app/src/main/res/xml/network_security_config.xml`, `app/src/main/res/values/strings.xml`, `app/src/main/res/drawable/ic_launcher_foreground.xml`, `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml`
- Create: `app/src/main/java/com/wristmind/app/WristMindApplication.kt`, `app/src/main/java/com/wristmind/app/MainActivity.kt`
- Test: `app/src/test/java/com/wristmind/app/ManifestSmokeTest.kt`

**Interfaces:**
- Produces: Buildable Gradle Android project (`com.wristmind.app`) with `gradle` wrapper (`./gradlew`), Android SDK 35 installed in `~/Android/Sdk`, verified version catalog and manifest constraints.

- [ ] **Step 1: Ensure Android SDK Platform 35 & Build Tools 35.0.0 are installed**
  Run: `yes | ~/Android/Sdk/cmdline-tools/latest/bin/sdkmanager "platforms;android-35" "build-tools;35.0.0"`
  Expected: `platforms/android-35` and `build-tools/35.0.0` exist under `~/Android/Sdk`.

- [ ] **Step 2: Create root Gradle files, version catalog, `.gitignore`, and `local.properties`**
  - `.gitignore` excludes `local.properties`, `.gradle/`, `build/`, `app/build/`, `*.iml`, `.idea/`.
  - `local.properties` sets `sdk.dir=/home/creeper/Android/Sdk`.
  - `gradle/libs.versions.toml` pins: `agp = "8.6.1"`, `kotlin = "2.0.21"`, `ksp = "2.0.21-1.0.25"`, `composeBom = "2025.02.00"`, `wearCompose = "1.5.0"`, `room = "2.6.1"`, `okhttp = "4.12.0"`, `serialization = "1.7.3"`, `coroutines = "1.9.0"`, `zxing = "3.5.3"`, `activityCompose = "1.9.3"`, `lifecycle = "2.8.7"`, `coreKtx = "1.15.0"`, `junit = "4.13.2"`.
  - `app/build.gradle.kts` sets `namespace = "com.wristmind.app"`, `minSdk = 30`, `compileSdk = 35`, `targetSdk = 35`, `compose = true`, Room KSP, `release` with `isMinifyEnabled = true` and `isShrinkResources = true`, and `proguard-rules.pro` keeping `kotlinx.serialization` serializers & Room entities.
  - Generate Gradle wrapper (`gradle wrapper --gradle-version 8.7`).

- [ ] **Step 3: Create `AndroidManifest.xml`, `network_security_config.xml`, Chinese `strings.xml`, adaptive launcher icon, and placeholder `WristMindApplication` / `MainActivity`**
  - Manifest strictly includes `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `uses-feature watch required="false"`, `uses-library com.google.android.wearable required="false"`, `meta-data standalone=true`, `android:networkSecurityConfig="@xml/network_security_config"`.
  - `network_security_config.xml` enables cleartext traffic for custom local/proxy endpoints while keeping HTTPS default for public domains.

- [ ] **Step 4: Write `ManifestSmokeTest.kt` verifying manifest flags**
  Assert `app/src/main/AndroidManifest.xml` contains `com.google.android.wearable` with `android:required="false"`, `android.hardware.type.watch` with `android:required="false"`, `com.google.android.wearable.standalone` with `true`, and does NOT declare `FOREGROUND_SERVICE` or `WAKE_LOCK`.

- [ ] **Step 5: Run tests and assembleDebug**
  Run: `./gradlew testDebugUnitTest assembleDebug`
  Expected: `BUILD SUCCESSFUL` and `ManifestSmokeTest` PASS.

- [ ] **Step 6: Commit**
  ```bash
  git add .gitignore settings.gradle.kts build.gradle.kts gradle.properties gradle/ gradlew gradlew.bat app/
  git commit -m "chore: scaffold WristMind dual-watch Android project"
  ```

---

### Task 2: Config Schema, Secret Crypto & Local JSON Import/Export Store

**Files:**
- Create: `app/src/main/java/com/wristmind/app/data/config/AppConfig.kt`
- Create: `app/src/main/java/com/wristmind/app/data/config/SecretCipher.kt`
- Create: `app/src/main/java/com/wristmind/app/data/config/ConfigRepository.kt`
- Test: `app/src/test/java/com/wristmind/app/data/config/ConfigRepositoryTest.kt`

**Interfaces:**
- Produces:
  - `@Serializable data class AppConfig(val providers: List<ProviderConfig>, val activeProviderId: String?, val activeModelId: String?, val globalSystemPrompt: String, val quickPrompts: List<QuickPrompt>, val agentEnabled: Boolean, val toolToggles: ToolToggles, val searchConfig: SearchConfig, val proxyConfig: ProxyConfig, val fontScale: FontScaleOption, val maxHistoryMessages: Int = 12, val maxHistoryChars: Int = 16000, val maxAgentRounds: Int = 5)`
  - `@Serializable data class ProviderConfig(val id: String, val name: String, val baseUrl: String, val apiKey: String, val models: List<ModelConfig>)`
  - `@Serializable data class ModelConfig(val id: String, val displayName: String, val modelId: String, val supportsTools: Boolean = true, val temperature: Float = 0.7f, val maxTokens: Int = 2048, val systemPromptOverride: String? = null)`
  - `enum class SearchProviderType { FREE_FALLBACK, BOCHA, TAVILY, SERPER, BRAVE, SEARXNG }`
  - `enum class FontScaleOption { SMALL, MEDIUM, LARGE }`
  - `interface SecretCipher { fun encrypt(plain: String): String; fun decrypt(encoded: String): String }`
  - `class ConfigRepository(private val storageFile: File, private val cipher: SecretCipher)` with:
    - `val configFlow: StateFlow<AppConfig>`
    - `fun load(): AppConfig`
    - `fun save(config: AppConfig)`
    - `fun toMaskedView(config: AppConfig = configFlow.value): AppConfig`
    - `fun mergeAndSaveFromClient(incoming: AppConfig): AppConfig` (preserves stored real secrets whenever incoming key matches mask pattern or is blank while `existing` was non-blank unless explicitly cleared via sentinel `"__CLEAR__"`)
    - `fun exportJson(includeSecrets: Boolean): String`
    - `fun importJson(rawJson: String): Result<AppConfig>`
    - `fun resolveActiveModel(): ResolvedModel?` (`data class ResolvedModel(val provider: ProviderConfig, val model: ModelConfig, val effectiveSystemPrompt: String)`)

- [ ] **Step 1: Write failing `ConfigRepositoryTest.kt`**
  Test cases:
  1. `saveAndLoad_encryptsSecretsAtRest`: verifies file on disk does not contain plaintext `sk-secret-123456` while `load()` restores exact key.
  2. `toMaskedView_masksKeysAndMergePreservesRealKeys`: verifies `sk-1234567890abcdef` masks to `sk-****cdef`, and editing `fontScale` / `globalSystemPrompt` while sending back masked keys preserves the original real API key and search key (Review Focus #3).
  3. `exportJson_redactsByDefaultAndIncludesWhenOptedIn`: `exportJson(false)` strips/redacts keys; `exportJson(true)` includes plaintext keys and re-imports cleanly via `importJson`.
  4. `importJson_rejectsMalformedJsonWithoutCorruptingExistingConfig`: invalid JSON returns `Result.failure` and keeps previous `configFlow.value` intact.
  5. `resolveActiveModel_appliesSystemPromptOverrideOrGlobalDefault`: verifies per-model override takes precedence over global prompt, and blank override falls back to global.

- [ ] **Step 2: Run test to verify it fails**
  Run: `./gradlew testDebugUnitTest --tests "com.wristmind.app.data.config.ConfigRepositoryTest"`
  Expected: FAIL (classes not found).

- [ ] **Step 3: Implement `AppConfig.kt`, `SecretCipher.kt`, and `ConfigRepository.kt`**
  - Default `AppConfig.default()` provides sensible Chinese defaults (e.g., global system prompt tuned for concise smartwatch readability, 4 default Chinese Quick Prompt Chips: `精简解释`, `翻译中文`, `列要点`, `核对计算`, `FREE_FALLBACK` search, all 4 tools enabled, `MEDIUM` font).
  - `AndroidKeystoreCipher` uses `AndroidKeyStore` AES/GCM/NoPadding (`enc:v1:<base64>`) with graceful fallback (`obf:v1:<base64>`) if `KeyStoreException` / `GeneralSecurityException` occurs on API 30 firmware.
  - `ConfigRepository` writes atomically (`tmp` file + rename) and parses with `Json { ignoreUnknownKeys = true; encodeDefaults = true }`.

- [ ] **Step 4: Run test to verify it passes**
  Run: `./gradlew testDebugUnitTest --tests "com.wristmind.app.data.config.ConfigRepositoryTest"`
  Expected: PASS (5/5 tests).

- [ ] **Step 5: Commit**
  ```bash
  git add app/src/main/java/com/wristmind/app/data/config/ app/src/test/java/com/wristmind/app/data/config/
  git commit -m "feat: add config schema, keystore cipher, and repository"
  ```

---

### Task 3: Room Persistence Layer & Multi-Turn Context Window Builder

**Files:**
- Create: `app/src/main/java/com/wristmind/app/data/db/Entities.kt`
- Create: `app/src/main/java/com/wristmind/app/data/db/ChatDao.kt`
- Create: `app/src/main/java/com/wristmind/app/data/db/WristMindDatabase.kt`
- Create: `app/src/main/java/com/wristmind/app/data/chat/ContextWindowBuilder.kt`
- Test: `app/src/test/java/com/wristmind/app/data/chat/ContextWindowBuilderTest.kt`

**Interfaces:**
- Consumes: `ResolvedModel` from Task 2.
- Produces:
  - `@Entity("conversations") data class ConversationEntity(val id: String, val title: String, val createdAt: Long, val updatedAt: Long)`
  - `@Entity("messages") data class MessageEntity(val id: String, val conversationId: String, val role: String, val content: String, val reasoning: String = "", val toolCallsJson: String? = null, val toolCallId: String? = null, val toolName: String? = null, val isPartial: Boolean = false, val createdAt: Long)`
  - `interface ChatDao` (`observeConversations`, `observeMessages`, `getMessagesOnce`, `upsertConversation`, `insertMessage`, `updateMessage`, `deleteConversation`, `clearAll`)
  - `data class ChatWireMessage(val role: String, val content: String?, val toolCallsJson: String? = null, val toolCallId: String? = null, val name: String? = null)`
  - `object ContextWindowBuilder { fun buildHistoryMessages(systemPrompt: String, persisted: List<MessageEntity>, activeTurnMessages: List<ChatWireMessage>, maxHistoryMessages: Int, maxHistoryChars: Int): List<ChatWireMessage> }`

- [ ] **Step 1: Write failing `ContextWindowBuilderTest.kt`**
  Test cases:
  1. `stripsPriorTurnToolCallsAndToolOutputs`: given 2 completed turns where turn 1 had `assistant(tool_calls)` + `tool(3000 chars)` + `assistant(final)`, output contains only `system`, turn 1 `user` + final `assistant`, turn 2 `user` + final `assistant`.
  2. `preservesFullActiveTurnToolTrace`: `activeTurnMessages` containing `user` + `assistant(tool_calls)` + `tool(result)` are appended intact after history.
  3. `enforcesMaxMessagesAndCharBudget`: 20 prior messages and a 16,000-char budget keep newest messages within both caps while never dropping `system` or `activeTurnMessages`.
  4. `midChatModelSwitchAppliesNewSystemPrompt`: calling builder with a new model's `systemPromptOverride` uses the new system prompt over existing conversation history.

- [ ] **Step 2: Run test to verify it fails**
  Run: `./gradlew testDebugUnitTest --tests "com.wristmind.app.data.chat.ContextWindowBuilderTest"`
  Expected: FAIL.

- [ ] **Step 3: Implement Room entities/DAO/database and `ContextWindowBuilder.kt`**
  - `MessageEntity` has foreign key on `conversationId` with `ON DELETE CASCADE` and index on `(conversationId, createdAt)`.
  - `ContextWindowBuilder` filters `persisted` to `role == "user"` and `role == "assistant"` with `toolCallsJson == null && content.isNotBlank()`, takes from tail within `maxHistoryMessages` and `maxHistoryChars`, prepends `system` (if non-blank), and appends `activeTurnMessages`.

- [ ] **Step 4: Run test to verify it passes**
  Run: `./gradlew testDebugUnitTest --tests "com.wristmind.app.data.chat.ContextWindowBuilderTest"`
  Expected: PASS (4/4 tests) and Room KSP compiles cleanly.

- [ ] **Step 5: Commit**
  ```bash
  git add app/src/main/java/com/wristmind/app/data/db/ app/src/main/java/com/wristmind/app/data/chat/ app/src/test/java/com/wristmind/app/data/chat/
  git commit -m "feat: add Room chat database and context window builder"
  ```

---

### Task 4: Deterministic High-Precision Math & Unit Conversion Engine

**Files:**
- Create: `app/src/main/java/com/wristmind/app/agent/tools/MathEngine.kt`
- Test: `app/src/test/java/com/wristmind/app/agent/tools/MathEngineTest.kt`

**Interfaces:**
- Produces:
  - `object MathEngine { fun evaluate(expression: String, precision: Int = 12): Result<String> }`

- [ ] **Step 1: Write failing `MathEngineTest.kt`**
  Test cases:
  1. `exactBigDecimalArithmetic`: `"0.1 + 0.2"` -> `"0.3"`, `"(12345678901234567890 * 2) + 1"` -> `"24691357802469135781"`, `"2^10 + 3*4"` -> `"1036"`, `"10 % 3"` -> `"1"`.
  2. `scientificFunctionsAndConstants`: `"sin(rad(30))"` ≈ `"0.5"`, `"sqrt(144) + log10(1000) + ln(e)"` -> `"16"`, `"deg(pi)"` -> `"180"`.
  3. `combinatoricsAndIntegerOps`: `"fact(10)"` -> `"3628800"`, `"nCr(10, 3)"` -> `"120"`, `"nPr(5, 2)"` -> `"20"`, `"gcd(48, 18)"` -> `"6"`, `"lcm(12, 18)"` -> `"36"`.
  4. `baseAndUnitConversions`: `"toHex(255)"` -> `"0xFF"`, `"toBin(10)"` -> `"0b1010"`, `"convert(100, 'c', 'f')"` -> `"212"`, `"convert(1.5, 'km', 'm')"` -> `"1500"`, `"convert(1, 'gb', 'mb')"` -> `"1024"`.
  5. `pathologicalAndErrorCases` (Review Focus #5): `"1 / 0"` returns `Result.failure`; `"fact(100000)"` returns `Result.failure` (bounded `n <= 170`); `"2^999999999"` returns `Result.failure` (bounded exponent); 300 nested `"(((...1...)))"` returns `Result.failure` (max recursion depth 64); malformed syntax returns clear failure message.

- [ ] **Step 2: Run test to verify it fails**
  Run: `./gradlew testDebugUnitTest --tests "com.wristmind.app.agent.tools.MathEngineTest"`
  Expected: FAIL.

- [ ] **Step 3: Implement `MathEngine.kt`**
  - Pure Kotlin tokenizer + recursive-descent parser (`Expression → Term → Power → Unary → Primary`) with `maxDepth = 64` and `MathContext(precision.coerceIn(1, 34))`.
  - Exact `BigDecimal` path for `+ - * / %` and integer `^` (with `|exp| <= 10_000` guard); double-precision math for transcendental functions, formatting clean decimal output via `stripTrailingZeros().toPlainString()` (or scientific notation for extreme magnitudes).
  - Supports string unit literals `'km'` or `"km"` inside `convert(value, from, to)` covering length (`mm,cm,m,km,in,ft,mi`), mass (`mg,g,kg,t,oz,lb`), temperature (`c,f,k`), time (`ms,s,min,h,d`), speed (`m/s,km/h,mph`), data (`b,kb,mb,gb,tb`), area (`cm2,m2,km2,ha`), angle (`deg,rad`).

- [ ] **Step 4: Run test to verify it passes**
  Run: `./gradlew testDebugUnitTest --tests "com.wristmind.app.agent.tools.MathEngineTest"`
  Expected: PASS (5/5 tests).

- [ ] **Step 5: Commit**
  ```bash
  git add app/src/main/java/com/wristmind/app/agent/tools/MathEngine.kt app/src/test/java/com/wristmind/app/agent/tools/MathEngineTest.kt
  git commit -m "feat: add deterministic BigDecimal math and unit conversion engine"
  ```

---

### Task 5: Online Search, SSRF-Safe Webpage Fetcher, Time & Tool Registry

**Files:**
- Create: `app/src/main/java/com/wristmind/app/agent/tools/AgentTool.kt`
- Create: `app/src/main/java/com/wristmind/app/agent/tools/SsrfGuard.kt`
- Create: `app/src/main/java/com/wristmind/app/agent/tools/CalculateTool.kt`
- Create: `app/src/main/java/com/wristmind/app/agent/tools/WebSearchTool.kt`
- Create: `app/src/main/java/com/wristmind/app/agent/tools/FetchWebpageTool.kt`
- Create: `app/src/main/java/com/wristmind/app/agent/tools/TimeTool.kt`
- Test: `app/src/test/java/com/wristmind/app/agent/tools/ToolsTest.kt`

**Interfaces:**
- Consumes: `MathEngine` (Task 4), `SearchConfig`, `ToolToggles` (Task 2).
- Produces:
  - `data class ToolExecutionResult(val output: String, val isError: Boolean = false)`
  - `interface AgentTool { val name: String; val description: String; val parametersSchema: JsonObject; suspend fun execute(argumentsJson: JsonObject): ToolExecutionResult }`
  - `class ToolRegistry(private val tools: Map<String, AgentTool>)` with `fun openAiToolsJson(toggles: ToolToggles): JsonArray` and `suspend fun execute(name: String, rawArguments: String): ToolExecutionResult`
  - `object SsrfGuard { fun validateUrl(url: String, resolver: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() }): Result<HttpUrl> }`

- [ ] **Step 1: Write failing `ToolsTest.kt`**
  Test cases:
  1. `ssrfGuard_blocksLocalhostPrivateAndLinkLocalAddresses`: rejects `http://127.0.0.1:8765/`, `http://localhost/`, `http://10.0.0.1/`, `http://172.16.5.1/`, `http://192.168.1.1/`, `http://169.254.169.254/`, `http://[::1]/`, `file:///etc/passwd`; allows public IP `93.184.216.34`.
  2. `fetchWebpage_blocksRedirectToPrivateIp` (Review Focus #2): `MockWebServer` responds with `302 Location: http://127.0.0.1:8765/api/config` -> `FetchWebpageTool` with manual redirect validation returns `isError = true` and does NOT follow the redirect.
  3. `fetchWebpage_stripsHtmlAndCapsAt3000CharsAnd256KB`: `MockWebServer` returns HTML with `<script>`, `<style>`, entities (`&amp;`, `&nbsp;`), and >4,000 chars -> returns clean plain text `<= 3000` chars with scripts stripped.
  4. `webSearch_parsesBochaTavilyAndSearxngResponses`: tests each provider's JSON response parsing against `MockWebServer` endpoints and caps results to `max_results`.
  5. `timeTool_returnsIso8601WithWeekdayAndZone`: verifies JSON output contains valid ISO-8601 datetime, weekday, and timezone.
  6. `toolRegistry_respectsToolToggles`: disabling `web_search` omits it from `openAiToolsJson`.

- [ ] **Step 2: Run test to verify it fails**
  Run: `./gradlew testDebugUnitTest --tests "com.wristmind.app.agent.tools.ToolsTest"`
  Expected: FAIL.

- [ ] **Step 3: Implement `AgentTool.kt`, `SsrfGuard.kt`, `CalculateTool.kt`, `WebSearchTool.kt`, `FetchWebpageTool.kt`, `TimeTool.kt`**
  - `FetchWebpageTool` sets `followRedirects(false)` on derived OkHttpClient, loops up to 5 hops validating every redirect target through `SsrfGuard`, reads at most `256 * 1024` bytes, strips `<script>/<style>/<nav>/<footer>` and HTML tags, decodes common HTML entities, truncates to 3,000 chars.
  - `WebSearchTool` supports `BOCHA` (`https://api.bochaai.com/v1/web-search`), `TAVILY` (`https://api.tavily.com/search`), `SERPER` (`https://google.serper.dev/search`), `BRAVE` (`https://api.search.brave.com/res/v1/web/search`), `SEARXNG` (`{customUrl}/search?format=json&q=...`), and `FREE_FALLBACK` (DuckDuckGo Lite HTML + Wikipedia OpenSearch fallback), with injectable base URLs for unit tests and 12s timeout.
  - `CalculateTool` runs `MathEngine.evaluate` inside `withTimeout(1000L)`.

- [ ] **Step 4: Run test to verify it passes**
  Run: `./gradlew testDebugUnitTest --tests "com.wristmind.app.agent.tools.ToolsTest"`
  Expected: PASS (6/6 tests).

- [ ] **Step 5: Commit**
  ```bash
  git add app/src/main/java/com/wristmind/app/agent/tools/ app/src/test/java/com/wristmind/app/agent/tools/
  git commit -m "feat: add web search, SSRF-safe webpage fetcher, time, and tool registry"
  ```

---

### Task 6: OpenAI Streaming Client, SSE Coalescer & ReAct Agent Loop

**Files:**
- Create: `app/src/main/java/com/wristmind/app/network/OkHttpFactory.kt`
- Create: `app/src/main/java/com/wristmind/app/network/OpenAiModels.kt`
- Create: `app/src/main/java/com/wristmind/app/network/SseStreamParser.kt`
- Create: `app/src/main/java/com/wristmind/app/agent/AgentEngine.kt`
- Test: `app/src/test/java/com/wristmind/app/network/SseParserTest.kt`
- Test: `app/src/test/java/com/wristmind/app/agent/AgentLoopTest.kt`

**Interfaces:**
- Consumes: `ResolvedModel`, `ProxyConfig`, `ToolToggles` (Task 2), `ContextWindowBuilder`, `ChatWireMessage` (Task 3), `ToolRegistry` (Task 5).
- Produces:
  - `fun normalizeChatCompletionsUrl(baseUrl: String): String`
  - `data class ToolCallTrace(val id: String, val name: String, val arguments: String, val status: ToolCallStatus, val resultPreview: String? = null)`
  - `enum class ToolCallStatus { RUNNING, DONE, ERROR }`
  - `data class TurnSnapshot(val content: String, val reasoning: String, val toolCalls: List<ToolCallTrace>, val isStreaming: Boolean, val notice: String? = null, val error: String? = null)`
  - `class AgentEngine(private val clientProvider: (ProxyConfig) -> OkHttpClient, private val toolRegistry: ToolRegistry, private val coalesceIntervalMs: Long = 45L)` with:
    - `fun runTurn(model: ResolvedModel, history: List<MessageEntity>, userMessage: String, agentEnabled: Boolean, toolToggles: ToolToggles, proxyConfig: ProxyConfig, maxHistoryMessages: Int, maxHistoryChars: Int, maxRounds: Int): Flow<TurnSnapshot>`

- [ ] **Step 1: Write failing `SseParserTest.kt` and `AgentLoopTest.kt`**
  `SseParserTest` cases:
  1. `normalizesBaseUrlsCorrectly` (Review Focus #4): `"https://api.openai.com/v1"` -> `".../v1/chat/completions"`, `"https://api.openai.com/v1/"` -> `".../v1/chat/completions"`, `"https://proxy.example.com/custom/chat/completions"` -> unchanged, `"https://api.deepseek.com"` -> `"https://api.deepseek.com/v1/chat/completions"`.
  2. `splitsCrossChunkThinkTagsCleanly` (Review Focus #1): chunks `["<thi", "nk>先算", "一步</th", "ink>最终", "答案"]` produce `reasoning = "先算一步"` and `content = "最终答案"`.
  3. `handlesReasoningContentAndToolCallDeltasByIndex`: merges multi-chunk `tool_calls` across index 0 and index 1, ignores null/empty deltas and malformed JSON lines gracefully.

  `AgentLoopTest` cases (using `MockWebServer`):
  1. `executesMultiRoundReactLoopWithParallelTools`: Round 1 returns 2 `tool_calls` (`calculate` + `get_current_time`), both execute concurrently, Round 2 streams final answer; final `TurnSnapshot` contains both `DONE` tool traces and final answer.
  2. `retriesWithoutToolsOnHttp400UnsupportedTools` (Review Focus #4): Server returns HTTP 400 `{"error":{"message":"tools are not supported"}}`, engine automatically retries without `tools` and emits `notice` + streamed answer.
  3. `stopsAtMaxRoundsCap`: infinite tool-call loop terminates cleanly at `maxRounds = 5` without hanging.
  4. `cancellationPreservesPartialContent`: cancelling coroutine mid-stream stops OkHttp call immediately and last emitted snapshot retains partial streamed text.

- [ ] **Step 2: Run tests to verify they fail**
  Run: `./gradlew testDebugUnitTest --tests "com.wristmind.app.network.SseParserTest" --tests "com.wristmind.app.agent.AgentLoopTest"`
  Expected: FAIL.

- [ ] **Step 3: Implement `OkHttpFactory.kt`, `OpenAiModels.kt`, `SseStreamParser.kt`, and `AgentEngine.kt`**
  - `SseStreamParser` uses an explicit streaming tag state machine (`OUTSIDE`, `MAYBE_OPEN`, `INSIDE_THINK`, `MAYBE_CLOSE`) so arbitrary UTF-8 chunk splits across `<think>` / `</think>` never leak partial tags into `content`.
  - `AgentEngine` buffers streaming deltas on `Dispatchers.IO`, emits snapshots at most every `coalesceIntervalMs` (45ms) via elapsed monotonic time check, flushes immediately on tool start/completion/finish/error, and cancels active OkHttp `Call` in `invokeOnCancellation` / `finally`.

- [ ] **Step 4: Run tests to verify they pass**
  Run: `./gradlew testDebugUnitTest --tests "com.wristmind.app.network.SseParserTest" --tests "com.wristmind.app.agent.AgentLoopTest"`
  Expected: PASS (all 7 tests).

- [ ] **Step 5: Commit**
  ```bash
  git add app/src/main/java/com/wristmind/app/network/ app/src/main/java/com/wristmind/app/agent/AgentEngine.kt app/src/test/java/com/wristmind/app/network/ app/src/test/java/com/wristmind/app/agent/
  git commit -m "feat: add OpenAI SSE streaming parser, coalescer, and ReAct Agent engine"
  ```

---

### Task 7: Block-Level Incremental Markdown Parser & Math Prettifier

**Files:**
- Create: `app/src/main/java/com/wristmind/app/ui/markdown/MarkdownBlocks.kt`
- Create: `app/src/main/java/com/wristmind/app/ui/markdown/IncrementalMarkdownParser.kt`
- Test: `app/src/test/java/com/wristmind/app/ui/markdown/MarkdownParserTest.kt`

**Interfaces:**
- Produces:
  - `@Immutable sealed interface RenderBlock { val index: Int }` with `Heading(index, level, text)`, `Paragraph(index, spans)`, `CodeBlock(index, language, code, isClosed)`, `BulletList(index, items)`
  - `@Immutable data class InlineSpan(val text: String, val bold: Boolean = false, val italic: Boolean = false, val code: Boolean = false, val isLink: Boolean = false)`
  - `object IncrementalMarkdownParser { fun parse(markdown: String): List<RenderBlock>; fun prettifyMath(text: String): String }`

- [ ] **Step 1: Write failing `MarkdownParserTest.kt`**
  Test cases:
  1. `streamingPrefixPreservesCompletedBlockEquality`: parsing `"段落一\n\n段落二前半"` vs `"段落一\n\n段落二前半后半"` yields identical `blocks[0]` (equal value and `index == 0`), updating only `blocks[1]`.
  2. `parsesHeadingsListsAndInlineStyles`: verifies `# 标题`, `- 条目`, `**粗体**`, `*斜体*`, `` `code` ``, `[链接](https://a.com)`.
  3. `handlesUnclosedCodeFenceMidStream` (Review Focus #5): `"示例：\n```kotlin\nval x = 1"` parses into `Paragraph` + `CodeBlock(language="kotlin", code="val x = 1", isClosed=false)` without throwing.
  4. `prettifiesCommonLatexMathSymbols`: `"a \\times b \\le c \\div 2, \\sqrt{x^2 + y^3}, \\frac{a+1}{b}, \\pi \\pm 1"` -> `"a × b ≤ c ÷ 2, √(x² + y³), (a+1)/(b), π ± 1"`.

- [ ] **Step 2: Run test to verify it fails**
  Run: `./gradlew testDebugUnitTest --tests "com.wristmind.app.ui.markdown.MarkdownParserTest"`
  Expected: FAIL.

- [ ] **Step 3: Implement `MarkdownBlocks.kt` and `IncrementalMarkdownParser.kt`**
  - Single-pass line scanner splitting blank-line paragraphs, `#`–`###` headings, `- `/`• `/numbered bullet runs, and ```` ``` ```` fenced code blocks.
  - Lightweight regex-based math prettifier applied to non-code text spans only (never corrupts code blocks!).

- [ ] **Step 4: Run test to verify it passes**
  Run: `./gradlew testDebugUnitTest --tests "com.wristmind.app.ui.markdown.MarkdownParserTest"`
  Expected: PASS (4/4 tests).

- [ ] **Step 5: Commit**
  ```bash
  git add app/src/main/java/com/wristmind/app/ui/markdown/ app/src/test/java/com/wristmind/app/ui/markdown/
  git commit -m "feat: add incremental block Markdown parser and math prettifier"
  ```

---

### Task 8: Embedded LAN Config HTTP/1.1 Server, Zero-CDN Web UI & QR Matrix

**Files:**
- Create: `app/src/main/java/com/wristmind/app/lan/LanWebUiHtml.kt`
- Create: `app/src/main/java/com/wristmind/app/lan/QrCodeMatrix.kt`
- Create: `app/src/main/java/com/wristmind/app/lan/LanConfigServer.kt`
- Test: `app/src/test/java/com/wristmind/app/lan/LanConfigServerTest.kt`

**Interfaces:**
- Consumes: `ConfigRepository` (Task 2), `OkHttpFactory`, `normalizeChatCompletionsUrl` (Task 6).
- Produces:
  - `data class LanServerSession(val hostIp: String, val port: Int, val urlWithToken: String, val plainUrl: String, val pin: String)`
  - `class LanConfigServer(private val configRepository: ConfigRepository, private val modelTester: suspend (ProviderConfig, ModelConfig, ProxyConfig) -> TestModelResult, private val idleTimeoutMs: Long = 10 * 60_000L, private val onConfigSynced: () -> Unit = {})` with `fun start(bindAddress: String = "0.0.0.0", preferredPort: Int = 8765, displayIp: String = "127.0.0.1"): LanServerSession`, `fun stop()`
  - `data class QrMatrix(val size: Int, val bits: BooleanArray)` and `object QrCodeMatrix { fun encode(text: String): QrMatrix }`

- [ ] **Step 1: Write failing `LanConfigServerTest.kt`**
  Test cases:
  1. `rejectsUnauthorizedApiRequestsWith401`: `GET /api/config` without token/PIN returns `401`.
  2. `authenticatesViaPinAndServesMaskedConfig`: `POST /api/auth` with valid 4-digit PIN returns token; `GET /api/config` with `X-Auth-Token` returns `200` with masked API keys.
  3. `postConfigPreservesExistingSecretWhenMasked` (Review Focus #3): `POST /api/config` updating `globalSystemPrompt` with masked key leaves real key intact in `ConfigRepository`.
  4. `exportEndpointRedactsByDefaultAndAllowsPlaintextOptIn`: `GET /api/export` redacts keys; `GET /api/export?includeSecrets=true` returns plaintext keys.
  5. `testModelEndpointResolvesRealProviderSecret`: `POST /api/test-model` invokes `modelTester` with the unmasked real `ProviderConfig.apiKey` and returns latency + status JSON.
  6. `qrCodeMatrixEncodesUrl`: `QrCodeMatrix.encode("http://192.168.1.5:8765/?token=abc123")` produces square matrix (`size >= 21`, `bits.size == size * size`).

- [ ] **Step 2: Run test to verify it fails**
  Run: `./gradlew testDebugUnitTest --tests "com.wristmind.app.lan.LanConfigServerTest"`
  Expected: FAIL.

- [ ] **Step 3: Implement `LanWebUiHtml.kt`, `QrCodeMatrix.kt`, and `LanConfigServer.kt`**
  - `LanConfigServer` binds `ServerSocket` on `preferredPort` (falling back to `0` ephemeral port if busy), handles HTTP/1.1 requests on a bounded coroutine dispatcher, enforces `X-Auth-Token` or `?token=` auth on all `/api/*` endpoints, caps request body to 1 MB, and closes cleanly on `stop()` or idle timeout.
  - `LanWebUiHtml.kt` contains a clean, dark-mode, zero-CDN Simplified Chinese single-page app supporting: PIN login (auto-login when opened with `?token=`), Provider → Models CRUD + "测试连接" button, Search Provider selector + Key/SearXNG URL, Quick Prompts editor, Global System Prompt & History budget, HTTP Proxy settings, and Export (with explicit "包含明文 API Key（用于双表迁移）" checkbox) / Import JSON.

- [ ] **Step 4: Run test to verify it passes**
  Run: `./gradlew testDebugUnitTest --tests "com.wristmind.app.lan.LanConfigServerTest"`
  Expected: PASS (6/6 tests).

- [ ] **Step 5: Commit**
  ```bash
  git add app/src/main/java/com/wristmind/app/lan/ app/src/test/java/com/wristmind/app/lan/
  git commit -m "feat: add embedded LAN config HTTP server, zero-CDN web UI, and QR encoder"
  ```

---

### Task 9: Adaptive Dual-Watch UI (Wear Compose M3, 5 Screens, Rotary & Screen-On Lifecycle)

**Files:**
- Create: `app/src/main/java/com/wristmind/app/ui/theme/WristMindTheme.kt`
- Create: `app/src/main/java/com/wristmind/app/ui/components/AdaptiveWatchScaffold.kt`
- Create: `app/src/main/java/com/wristmind/app/ui/components/MessageItems.kt`
- Create: `app/src/main/java/com/wristmind/app/ui/screens/ChatScreen.kt`
- Create: `app/src/main/java/com/wristmind/app/ui/screens/ComposeInputScreen.kt`
- Create: `app/src/main/java/com/wristmind/app/ui/screens/HistoryScreen.kt`
- Create: `app/src/main/java/com/wristmind/app/ui/screens/SettingsScreen.kt`
- Create: `app/src/main/java/com/wristmind/app/ui/screens/LanConfigScreen.kt`
- Create: `app/src/main/java/com/wristmind/app/ui/MainViewModel.kt`
- Modify: `app/src/main/java/com/wristmind/app/WristMindApplication.kt`
- Modify: `app/src/main/java/com/wristmind/app/MainActivity.kt`

**Interfaces:**
- Consumes: `ConfigRepository` (Task 2), `WristMindDatabase`/`ChatDao` (Task 3), `ToolRegistry` (Task 5), `AgentEngine` (Task 6), `IncrementalMarkdownParser` (Task 7), `LanConfigServer`/`QrCodeMatrix` (Task 8).
- Produces: Complete 5-screen Wear Compose M3 application with adaptive round/rectangular chrome, hardware rotary scrolling, `FLAG_KEEP_SCREEN_ON` lifecycle, and local ADB JSON import (`getExternalFilesDir(null)/wristmind-config.json`).

- [ ] **Step 1: Implement `WristMindTheme.kt` and `AdaptiveWatchScaffold.kt`**
  - Pure OLED `#000000` background, subtle dark surfaces (`#15171A`, `#1F242B`), crisp `#FFFFFF` primary text, accent cyan/blue `#58A6FF`, `FontScaleOption` scaling (`0.88f / 1.0f / 1.16f`).
  - `AdaptiveWatchScaffold` checks `LocalConfiguration.current.isScreenRound`:
    - Round (Galaxy Watch 6): Wear M3 `ScreenScaffold` + `TimeText` + curved `ScrollIndicator` + circular safe horizontal/vertical padding + bottom `EdgeButton`.
    - Rectangular (OPPO Watch 4 Pro): Compact flat top bar + 8dp side padding + right-edge vertical scroll indicator + flat bottom pill dock.
  - Shared `Modifier.watchRotaryScroll(lazyListState)` wiring hardware rotary bezel/crown events smoothly to `LazyListState` (requests focus on screen entry).

- [ ] **Step 2: Implement `MessageItems.kt` and `MainViewModel.kt`**
  - `MessageItems.kt` renders keyed `LazyColumn` items: user bubble, collapsible `ThinkingCard` (`思考过程`), expandable `ToolCallCard` (`🔍 搜索`, `🧮 计算`, `📄 读网页`, `🕒 时间`), and `@Immutable` `RenderBlock` items (headings, annotated inline paragraphs, horizontally scrollable code blocks, bullet lists).
  - `MainViewModel.kt` manages active conversation, message list, live `TurnSnapshot` state, `sendMessage()`, `stopGeneration()` (cancels active job and persists partial text), `newConversation()`, `selectConversation()`, `deleteConversation()`, `selectModel()`, toggles, `importLocalJsonFile()`, and `keepScreenOn` StateFlow (`isGenerating || isLanConfigActive`).

- [ ] **Step 3: Implement the 5 screens (`ChatScreen`, `ComposeInputScreen`, `HistoryScreen`, `SettingsScreen`, `LanConfigScreen`)**
  - `ChatScreen`: top compact bar (active model pill, 历史, 新对话, 设置), block-keyed `LazyColumn` with smart auto-scroll pausing when user scrolls up + `↓` jump-to-bottom pill, bottom `输入` / `停止` dock; empty state guides first-time user straight to `局域网配置`.
  - `ComposeInputScreen`: horizontal Quick Prompt Chips at top, high-contrast `BasicTextField` with auto-focus + `SoftwareKeyboardController.show()` + `ImeAction.Send`, Agent ON/OFF pill, always-reachable `发送` button (zero `RemoteInput`).
  - `HistoryScreen`: `+ 新对话` button + saved conversations list with inline delete confirmation.
  - `SettingsScreen`: 1-tap flat model switcher (`Provider · Model`), Agent switch, 4 tool switches, Font Size (`小 / 中 / 大`), `局域网配置` button, `导入本地JSON` button (with clear status toast/banner showing path `wristmind-config.json`), `清空历史` with confirmation.
  - `LanConfigScreen`: resolves local Wi-Fi IPv4 (handles no-Wi-Fi state gracefully), starts/stops `LanConfigServer` via `DisposableEffect`, draws QR on Compose `Canvas` (tap to toggle full-screen zoom), displays plain URL + 4-digit PIN + live sync badge.

- [ ] **Step 4: Wire DI graph in `WristMindApplication.kt` and navigation + `FLAG_KEEP_SCREEN_ON` + `onStop` cancellation in `MainActivity.kt`**
  - `MainActivity` observes `viewModel.keepScreenOn` to toggle `WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON`.
  - In `onStop()`, if generating, calls `viewModel.stopGeneration()` so backgrounding/manual screen-off cleanly stops network calls and saves partial text (per Spec §4.2).
  - Navigation uses `androidx.wear.compose.navigation.SwipeDismissableNavHost` with the 5 routes (`chat`, `input`, `history`, `settings`, `lan_config`).

- [ ] **Step 5: Compile & run unit tests**
  Run: `./gradlew testDebugUnitTest assembleDebug`
  Expected: `BUILD SUCCESSFUL` with zero Wear/mobile Material3 conflicts.

- [ ] **Step 6: Commit**
  ```bash
  git add app/src/main/java/com/wristmind/app/ app/src/main/res/
  git commit -m "feat: implement adaptive dual-watch Wear Compose M3 UI and 5 screens"
  ```

---

### Task 10: Release Build, R8 Packaging & Dual-Watch Static Compatibility Verification

**Files:**
- Modify (if needed for R8 keep rules): `app/proguard-rules.pro`
- Create: `README.md` (concise Chinese build & ADB install guide for Galaxy Watch 6 and OPPO Watch 4 Pro, plus LAN Config / AP-isolation ADB JSON push instructions)

**Interfaces:**
- Produces: Verified Debug & Release APKs + static manifest/DEX verification proving Galaxy Watch 6 & OPPO Watch 4 Pro compatibility.

- [ ] **Step 1: Run full unit test suite and assemble both Debug and Release APKs**
  Run: `./gradlew testDebugUnitTest assembleDebug assembleRelease`
  Expected: All unit tests PASS; `app/build/outputs/apk/debug/app-debug.apk` and `app/build/outputs/apk/release/app-release-unsigned.apk` build cleanly with R8 enabled.

- [ ] **Step 2: Run `apkanalyzer` static compatibility checks on the built APK**
  Run:
  ```bash
  APK=app/build/outputs/apk/debug/app-debug.apk
  ~/Android/Sdk/cmdline-tools/latest/bin/apkanalyzer manifest print "$APK"
  ~/Android/Sdk/cmdline-tools/latest/bin/apkanalyzer dex packages "$APK" | grep -i "com.google.android.gms" || echo "ZERO_GMS_CONFIRMED"
  ```
  Expected:
  - `minSdkVersion="30"`, `targetSdkVersion="35"`
  - `android.hardware.type.watch` has `required="false"`
  - `com.google.android.wearable` has `required="false"`
  - `com.google.android.wearable.standalone` has `value="true"`
  - Permissions list contains ONLY `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`
  - Output prints `ZERO_GMS_CONFIRMED`.

- [ ] **Step 3: Write concise `README.md` and commit**
  Document build command, Galaxy Watch 6 wireless ADB install, OPPO Watch 4 Pro ADB sideloading, and `adb push wristmind-config.json /sdcard/Android/data/com.wristmind.app/files/wristmind-config.json`.
  ```bash
  git add README.md app/proguard-rules.pro
  git commit -m "docs: add build and dual-watch installation guide"
  ```
