package com.wristmind.app.agent.tools

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import okio.Buffer
import java.net.InetAddress
import java.nio.charset.Charset
import java.util.concurrent.TimeUnit

class FetchWebpageTool(
    private val clientProvider: () -> OkHttpClient,
    private val urlValidator: (String) -> Result<HttpUrl> = DEFAULT_URL_VALIDATOR,
    private val dnsResolver: (String) -> List<InetAddress> = DEFAULT_DNS_RESOLVER
) : AgentTool {

    constructor(
        client: OkHttpClient,
        urlValidator: (String) -> Result<HttpUrl> = DEFAULT_URL_VALIDATOR,
        dnsResolver: (String) -> List<InetAddress> = DEFAULT_DNS_RESOLVER
    ) : this({ client }, urlValidator, dnsResolver)

    override val name: String = TOOL_NAME

    override val description: String =
        "Fetch a public HTTP/HTTPS webpage and extract readable plain text (capped at 3000 characters). " +
            "Localhost, private networks, and non-HTTP(S) schemes are blocked."

    override val parametersSchema: JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("url") {
                put("type", "string")
                put("description", "Public http:// or https:// URL to fetch.")
            }
        }
        putJsonArray("required") {
            add(JsonPrimitive("url"))
        }
    }

    override suspend fun execute(argumentsJson: JsonObject): ToolExecutionResult {
        val urlElement = argumentsJson["url"]?.takeUnless { it is JsonNull }
        val rawUrl = (urlElement as? JsonPrimitive)?.contentOrNull?.trim()
        if (rawUrl.isNullOrEmpty()) {
            return ToolExecutionResult(
                output = "Missing required parameter 'url'",
                isError = true
            )
        }

        return withContext(Dispatchers.IO) {
            fetchWithValidatedRedirects(rawUrl)
        }
    }

    private suspend fun fetchWithValidatedRedirects(initialUrl: String): ToolExecutionResult {
        var currentUrl = initialUrl
        val baseClient = clientProvider()

        for (hop in 0..MAX_REDIRECTS) {
            currentCoroutineContext().ensureActive()

            val validated = validateAndPin(currentUrl).getOrElse { err ->
                return ToolExecutionResult(
                    output = "Blocked or invalid URL: ${err.message ?: "SSRF check failed"}",
                    isError = true
                )
            }

            val hopClient = buildPinnedHopClient(baseClient, validated.url.host, validated.addresses)
            val request = Request.Builder()
                .url(validated.url)
                .get()
                .header("User-Agent", USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,text/plain;q=0.9,*/*;q=0.1")
                .build()

            val outcome = try {
                hopClient.executeCancellable(request) { response ->
                    if (response.isRedirect || response.code in REDIRECT_STATUS_CODES) {
                        val location = response.header("Location")
                            ?: return@executeCancellable HopOutcome.Error(
                                "Redirect HTTP ${response.code} missing Location header"
                            )
                        if (hop >= MAX_REDIRECTS) {
                            return@executeCancellable HopOutcome.Error(
                                "Exceeded maximum redirect limit ($MAX_REDIRECTS)"
                            )
                        }
                        val nextUrl = validated.url.resolve(location)
                            ?: return@executeCancellable HopOutcome.Error(
                                "Invalid redirect Location: $location"
                            )
                        HopOutcome.Redirect(nextUrl.toString())
                    } else if (!response.isSuccessful) {
                        HopOutcome.Error("HTTP ${response.code}: ${response.message}")
                    } else {
                        val body = response.body
                            ?: return@executeCancellable HopOutcome.Success("")
                        val contentType = body.contentType()
                        if (contentType != null && !isSupportedTextType(contentType.type, contentType.subtype)) {
                            return@executeCancellable HopOutcome.Error(
                                "Unsupported non-text content type: ${contentType.type}/${contentType.subtype}"
                            )
                        }
                        val (rawBytes, _) = readBoundedBytes(body, MAX_BODY_BYTES.toLong())
                        val charset = resolveCharset(contentType?.charset(), rawBytes)
                        val rawText = String(rawBytes, charset)
                        val isHtml = isHtmlContent(contentType?.subtype, rawText)
                        val extracted = if (isHtml) {
                            HtmlTextExtractor.extractPlainText(rawText, stripLayoutTags = true)
                        } else {
                            HtmlTextExtractor.normalizeWhitespace(rawText)
                        }
                        HopOutcome.Success(extracted.take(MAX_TEXT_CHARS))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                return ToolExecutionResult(
                    output = "Failed to fetch webpage: ${e.message ?: e::class.simpleName}",
                    isError = true
                )
            }

            when (outcome) {
                is HopOutcome.Redirect -> currentUrl = outcome.nextUrl
                is HopOutcome.Success -> return ToolExecutionResult(output = outcome.text, isError = false)
                is HopOutcome.Error -> return ToolExecutionResult(output = outcome.message, isError = true)
            }
        }

        return ToolExecutionResult(
            output = "Exceeded maximum redirect limit ($MAX_REDIRECTS)",
            isError = true
        )
    }

    private fun validateAndPin(url: String): Result<ValidatedUrl> {
        // When default validator is active, resolve DNS once inside SsrfGuard to prevent DNS rebinding TOCTOU.
        if (urlValidator === DEFAULT_URL_VALIDATOR) {
            return SsrfGuard.validateUrlWithAddresses(url, dnsResolver)
        }
        return runCatching {
            val validHttpUrl = urlValidator(url).getOrThrow()
            val addresses = dnsResolver(validHttpUrl.host)
            require(addresses.isNotEmpty()) { "Could not resolve host '${validHttpUrl.host}'" }
            ValidatedUrl(url = validHttpUrl, addresses = addresses)
        }
    }

    private fun buildPinnedHopClient(
        baseClient: OkHttpClient,
        validatedHost: String,
        pinnedAddresses: List<InetAddress>
    ): OkHttpClient {
        val baseDns = baseClient.dns
        return baseClient.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    return if (hostname.equals(validatedHost, ignoreCase = true)) {
                        pinnedAddresses
                    } else {
                        baseDns.lookup(hostname)
                    }
                }
            })
            .build()
    }

    private fun readBoundedBytes(body: ResponseBody, maxBytes: Long): Pair<ByteArray, Boolean> {
        val source = body.source()
        val buffer = Buffer()
        var totalRead = 0L
        while (totalRead < maxBytes) {
            val toRead = minOf(READ_CHUNK_BYTES, maxBytes - totalRead)
            val read = source.read(buffer, toRead)
            if (read == -1L) break
            totalRead += read
        }
        val truncated = totalRead >= maxBytes && !source.exhausted()
        return buffer.readByteArray() to truncated
    }

    private fun isSupportedTextType(type: String, subtype: String): Boolean {
        val t = type.lowercase()
        val s = subtype.lowercase()
        if (t == "text") return true
        return t == "application" && (
            s == "xhtml+xml" ||
                s == "xml" ||
                s == "json" ||
                s.endsWith("+xml") ||
                s.endsWith("+json")
            )
    }

    private fun isHtmlContent(subtype: String?, text: String): Boolean {
        val s = subtype?.lowercase()
        if (s == "html" || s == "xhtml+xml") return true
        if (s == "plain" || s == "json") return false
        val prefix = text.take(512).trimStart().lowercase()
        return prefix.startsWith("<!doctype html") ||
            prefix.startsWith("<html") ||
            prefix.contains("<body") ||
            prefix.contains("<head")
    }

    private fun resolveCharset(headerCharset: Charset?, rawBytes: ByteArray): Charset {
        if (headerCharset != null) return headerCharset
        val headAscii = String(rawBytes, 0, minOf(rawBytes.size, 2048), Charsets.ISO_8859_1)
        val match = META_CHARSET_REGEX.find(headAscii)
        val detectedName = match?.groupValues?.getOrNull(1)?.trim()
        if (!detectedName.isNullOrEmpty()) {
            val parsed = runCatching { Charset.forName(detectedName) }.getOrNull()
            if (parsed != null) return parsed
        }
        return Charsets.UTF_8
    }

    private sealed interface HopOutcome {
        data class Redirect(val nextUrl: String) : HopOutcome
        data class Success(val text: String) : HopOutcome
        data class Error(val message: String) : HopOutcome
    }

    companion object {
        const val TOOL_NAME = "fetch_webpage"
        const val MAX_REDIRECTS = 5
        const val MAX_BODY_BYTES = 256 * 1024
        const val MAX_TEXT_CHARS = 3_000
        const val TIMEOUT_SECONDS = 10L
        private const val READ_CHUNK_BYTES = 8_192L
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13; WearOS) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

        private val REDIRECT_STATUS_CODES = setOf(300, 301, 302, 303, 307, 308)
        private val META_CHARSET_REGEX =
            Regex("""charset\s*=\s*["']?([A-Za-z0-9._-]+)""", RegexOption.IGNORE_CASE)

        private val DEFAULT_URL_VALIDATOR: (String) -> Result<HttpUrl> = { SsrfGuard.validateUrl(it) }
        private val DEFAULT_DNS_RESOLVER: (String) -> List<InetAddress> = {
            InetAddress.getAllByName(it).toList()
        }
    }
}

/**
 * Linear-time HTML tag stripper and entity decoder.
 * Avoids regex backtracking on large or malformed HTML documents.
 */
internal object HtmlTextExtractor {

    private val RAW_SKIP_TAGS = setOf("script", "style", "noscript", "svg")
    private val NESTED_SKIP_TAGS = setOf("nav", "footer")
    private val BLOCK_BREAK_TAGS = setOf(
        "p", "br", "div", "li", "tr", "h1", "h2", "h3", "h4", "h5", "h6",
        "blockquote", "hr", "section", "article", "header", "title", "td", "th"
    )
    private const val MAX_TAG_SCAN_CHARS = 4_096

    private val NAMED_ENTITIES = mapOf(
        "amp" to "&",
        "lt" to "<",
        "gt" to ">",
        "quot" to "\"",
        "apos" to "'",
        "nbsp" to " ",
        "ndash" to "-",
        "mdash" to "—",
        "hellip" to "…",
        "copy" to "©",
        "reg" to "®",
        "trade" to "™",
        "lsquo" to "'",
        "rsquo" to "'",
        "ldquo" to "\"",
        "rdquo" to "\"",
        "bull" to "•",
        "middot" to "·",
        "times" to "×",
        "divide" to "÷",
        "yen" to "¥",
        "euro" to "€",
        "pound" to "£",
        "cent" to "¢"
    )

    fun extractPlainText(html: String, stripLayoutTags: Boolean = true): String {
        val sb = StringBuilder(minOf(html.length, 4_096))
        var i = 0
        val len = html.length

        while (i < len) {
            val ch = html[i]
            if (ch != '<') {
                sb.append(ch)
                i++
                continue
            }

            if (i + 1 >= len || !isTagStartChar(html[i + 1])) {
                sb.append('<')
                i++
                continue
            }

            if (html.startsWith("<!--", i)) {
                val endComment = html.indexOf("-->", i + 4)
                i = if (endComment == -1) len else endComment + 3
                continue
            }

            if (html.startsWith("<![CDATA[", i)) {
                val endCdata = html.indexOf("]]>", i + 9)
                if (endCdata == -1) {
                    sb.append(html, i + 9, len)
                    i = len
                } else {
                    sb.append(html, i + 9, endCdata)
                    i = endCdata + 3
                }
                continue
            }

            val tagEnd = findTagEnd(html, i + 1)
            if (tagEnd == -1) {
                sb.append('<')
                i++
                continue
            }

            val inside = html.substring(i + 1, tagEnd).trim()
            i = tagEnd + 1
            if (inside.isEmpty() || inside.startsWith("!")) {
                continue
            }

            val isClosing = inside.startsWith("/")
            val afterSlash = if (isClosing) inside.substring(1).trimStart() else inside
            val tagName = readTagName(afterSlash).lowercase()
            if (tagName.isEmpty()) continue

            val isSelfClosing = !isClosing && inside.endsWith("/")
            if (!isClosing && !isSelfClosing && stripLayoutTags) {
                if (tagName in RAW_SKIP_TAGS) {
                    i = skipUntilClosingTag(html, i, tagName)
                    continue
                }
                if (tagName in NESTED_SKIP_TAGS) {
                    i = skipNestedTag(html, i, tagName)
                    continue
                }
            }

            if (tagName in BLOCK_BREAK_TAGS) {
                sb.append('\n')
            }
        }

        return normalizeWhitespace(decodeEntities(sb.toString()))
    }

    fun decodeEntities(input: String): String {
        if ('&' !in input) return input
        val sb = StringBuilder(input.length)
        var i = 0
        val len = input.length
        while (i < len) {
            val ch = input[i]
            if (ch == '&') {
                val semi = input.indexOf(';', i + 1)
                if (semi != -1 && semi - i <= 12) {
                    val entity = input.substring(i + 1, semi)
                    val decoded = resolveEntity(entity)
                    if (decoded != null) {
                        sb.append(decoded)
                        i = semi + 1
                        continue
                    }
                }
            }
            sb.append(ch)
            i++
        }
        return sb.toString()
    }

    fun normalizeWhitespace(input: String): String {
        val sb = StringBuilder(input.length)
        var pendingSpace = false
        var newlineCount = 0

        for (ch in input) {
            when {
                ch == '\r' -> continue
                ch == '\n' -> {
                    pendingSpace = false
                    if (sb.isNotEmpty() && newlineCount < 2) {
                        sb.append('\n')
                        newlineCount++
                    }
                }
                ch == ' ' || ch == '\t' || ch == '\u00A0' -> {
                    if (sb.isNotEmpty() && newlineCount == 0) {
                        pendingSpace = true
                    }
                }
                else -> {
                    if (pendingSpace) {
                        sb.append(' ')
                        pendingSpace = false
                    }
                    newlineCount = 0
                    sb.append(ch)
                }
            }
        }

        return sb.toString().trim()
    }

    private fun resolveEntity(entity: String): String? {
        if (entity.startsWith("#x", ignoreCase = true)) {
            val cp = entity.substring(2).toIntOrNull(16) ?: return null
            return codePointToString(cp)
        }
        if (entity.startsWith("#")) {
            val cp = entity.substring(1).toIntOrNull(10) ?: return null
            return codePointToString(cp)
        }
        return NAMED_ENTITIES[entity.lowercase()]
    }

    private fun codePointToString(codePoint: Int): String? {
        if (codePoint !in 1..Character.MAX_CODE_POINT || codePoint in 0xD800..0xDFFF) {
            return null
        }
        return String(Character.toChars(codePoint))
    }

    private fun findTagEnd(html: String, startIndex: Int): Int {
        val limit = minOf(html.length, startIndex + MAX_TAG_SCAN_CHARS)
        var quoteChar: Char? = null
        for (j in startIndex until limit) {
            val c = html[j]
            if (quoteChar == null) {
                if (c == '"' || c == '\'') {
                    quoteChar = c
                } else if (c == '>') {
                    return j
                } else if (c == '<') {
                    return -1
                }
            } else if (c == quoteChar) {
                quoteChar = null
            }
        }
        return -1
    }

    private fun isTagStartChar(c: Char): Boolean =
        c in 'a'..'z' || c in 'A'..'Z' || c == '/' || c == '!' || c == '?'

    private fun readTagName(text: String): String {
        var end = 0
        while (end < text.length) {
            val c = text[end]
            if (c.isLetterOrDigit() || c == '-' || c == '_') {
                end++
            } else {
                break
            }
        }
        return text.substring(0, end)
    }

    private fun skipUntilClosingTag(html: String, startIndex: Int, tagName: String): Int {
        var pos = startIndex
        val len = html.length
        while (pos < len) {
            val lt = html.indexOf('<', pos)
            if (lt == -1) return len
            if (lt + 2 + tagName.length <= len &&
                html[lt + 1] == '/' &&
                html.regionMatches(lt + 2, tagName, 0, tagName.length, ignoreCase = true)
            ) {
                val afterName = lt + 2 + tagName.length
                val nextChar = if (afterName < len) html[afterName] else '>'
                if (nextChar == '>' || nextChar.isWhitespace()) {
                    val gt = html.indexOf('>', afterName)
                    return if (gt == -1) len else gt + 1
                }
            }
            pos = lt + 1
        }
        return len
    }

    private fun skipNestedTag(html: String, startIndex: Int, tagName: String): Int {
        var depth = 1
        var pos = startIndex
        val len = html.length
        while (pos < len && depth > 0) {
            val lt = html.indexOf('<', pos)
            if (lt == -1) return len
            if (html.startsWith("<!--", lt)) {
                val endComment = html.indexOf("-->", lt + 4)
                pos = if (endComment == -1) len else endComment + 3
                continue
            }
            val tagEnd = findTagEnd(html, lt + 1)
            if (tagEnd == -1) {
                pos = lt + 1
                continue
            }
            val inside = html.substring(lt + 1, tagEnd).trim()
            pos = tagEnd + 1
            if (inside.isEmpty()) continue
            val isClosing = inside.startsWith("/")
            val afterSlash = if (isClosing) inside.substring(1).trimStart() else inside
            val name = readTagName(afterSlash).lowercase()
            if (name == tagName) {
                if (isClosing) {
                    depth--
                } else if (!inside.endsWith("/")) {
                    depth++
                }
            }
        }
        return pos
    }
}
