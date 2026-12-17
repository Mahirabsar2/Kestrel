package com.kestrel.app.provider

import android.os.Build
import com.kestrel.app.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.ConnectException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLHandshakeException
import kotlin.random.Random
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed class ProviderError(message: String, val suggestion: String, cause: Throwable? = null) : Exception(message, cause) {
    class DnsFailure(c: Throwable? = null) : ProviderError("Host not found. Check the base URL and internet access.", "Check the URL and internet connection.", c)
    class ConnectTimeout(c: Throwable? = null) : ProviderError("The provider took too long to connect.", "Retry or check the server.", c)
    class ReadTimeout(c: Throwable? = null) : ProviderError("The provider did not reply in time.", "Raise the read timeout or retry.", c)
    class ConnectionRefused(c: Throwable? = null) : ProviderError("Nothing is listening at that address and port.", "Check the port and that the server is running.", c)
    class TlsFailure(c: Throwable? = null) : ProviderError("The TLS certificate could not be verified.", "Check the certificate, or use HTTP only on a trusted local network.", c)
    class NoInternet(c: Throwable? = null) : ProviderError("No internet connection is available.", "Reconnect and send again.", c)
    class Unauthorized : ProviderError("The API key is missing or incorrect.", "Open provider settings and check the key.")
    class Forbidden : ProviderError("The provider denied this request.", "Check the account and key permissions.")
    class NotFound : ProviderError("The model or endpoint was not found.", "Check the base URL and exact model name.")
    class RateLimited(val retryAfter: Long?) : ProviderError("The provider rate-limited this request.", "Wait for the retry countdown.")
    class ServerError : ProviderError("The provider had a server-side problem.", "Retry or use a configured fallback model.")
    class ContextTooLong : ProviderError("The conversation is longer than the model context window.", "Compact the conversation and retry once.")
    class InvalidResponse : ProviderError("The provider returned an unexpected response.", "Check the provider's API compatibility and endpoint.")
    class EmptyResponse : ProviderError("The provider returned an empty response.", "Retry once, then check the provider.")
    class Cancelled : ProviderError("The request was stopped.", "Continue when ready.")
}

interface ModelProvider {
    suspend fun complete(req: ChatRequest): ChatResponse
    fun stream(req: ChatRequest): Flow<ChatChunk>
    suspend fun listModels(): List<ModelInfo>
    suspend fun ping(): PingResult
}

data class ProviderConfig(
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val connectTimeoutMs: Long = 15_000,
    val readTimeoutMs: Long = 90_000,
    val callTimeoutMs: Long = 120_000,
    val allowInsecureLocal: Boolean = false,
    val profile: CapabilityProfile = CapabilityProfile()
)

private fun providerUserAgent(): String =
    "Kestrel/0.1.0 (Android ${Build.VERSION.SDK_INT}; ${Build.MODEL ?: "Android device"})"

private fun mapNetworkError(error: Exception): ProviderError = when (error) {
    is ProviderError -> error
    is UnknownHostException -> ProviderError.DnsFailure(error)
    is ConnectException -> ProviderError.ConnectionRefused(error)
    is SSLHandshakeException -> ProviderError.TlsFailure(error)
    is java.net.SocketTimeoutException -> {
        if (error.message.orEmpty().contains("connect", ignoreCase = true)) ProviderError.ConnectTimeout(error)
        else ProviderError.ReadTimeout(error)
    }
    is IOException -> ProviderError.NoInternet(error)
    else -> ProviderError.InvalidResponse()
}

private fun ensureAllowedUrl(config: ProviderConfig) {
    val url = config.baseUrl.trim()
    require(url.startsWith("https://", ignoreCase = true) || (config.allowInsecureLocal && (
        url.startsWith("http://localhost", true) ||
            url.startsWith("http://127.0.0.1", true) ||
            url.startsWith("http://10.", true) ||
            url.startsWith("http://192.168.", true) ||
            url.startsWith("http://172.16.", true)
        ))) { "Use HTTPS. HTTP is allowed only for a trusted local endpoint when explicitly enabled." }
    require(url.startsWith("http://") || url.startsWith("https://")) { "Enter a valid HTTP or HTTPS base URL." }
}

private fun openAiChatUrls(baseUrl: String): List<String> {
    val base = baseUrl.trim().trimEnd('/')
    val primary = if (base.endsWith("/v1", true)) "$base/chat/completions" else "$base/v1/chat/completions"
    val alternate = if (base.endsWith("/v1", true)) "$base/v1/chat/completions" else "$base/chat/completions"
    return listOf(primary, alternate).distinct()
}

private fun openAiModelsUrl(baseUrl: String): String {
    val base = baseUrl.trim().trimEnd('/')
    return if (base.endsWith("/v1", true)) "$base/models" else "$base/v1/models"
}

private suspend fun <T> retryProviderRequest(block: suspend () -> T): T {
    var last: ProviderError? = null
    repeat(3) { attempt ->
        try {
            return block()
        } catch (error: ProviderError) {
            val retryable = error is ProviderError.RateLimited || error is ProviderError.ServerError ||
                error is ProviderError.ConnectTimeout || error is ProviderError.ReadTimeout ||
                error is ProviderError.ConnectionRefused || error is ProviderError.NoInternet ||
                error is ProviderError.DnsFailure
            if (!retryable || attempt == 2) throw error
            last = error
            val retryAfter = (error as? ProviderError.RateLimited)?.retryAfter
            val baseDelay = retryAfter?.coerceIn(1, 30)?.times(1000) ?: (500L shl attempt)
            delay(baseDelay + Random.nextLong(0, 250))
        }
    }
    throw last ?: ProviderError.InvalidResponse()
}


private fun toolProtocolInstructions(tools: List<ToolDefinition>, enabled: Boolean): String {
    if (tools.isEmpty()) return ""
    val definitions = tools.joinToString("\n") { tool ->
        "- ${tool.name} [${tool.risk}]: ${tool.description}\n  JSON schema: ${tool.parametersJson}"
    }
    return if (enabled) {
        """
TEXT TOOL PROTOCOL
Native tool calling is unavailable for this model, but the text tool protocol passed its capability probe.
To call a tool, return one block per call exactly as:
<kestrel_tool name="TOOL_NAME">{"arg":"value"}</kestrel_tool>
Use valid JSON with double quotes. Put nothing else inside the block. You may write normal text before or after blocks. After the blocks, stop and wait for results.
Available tools:
$definitions
        """.trimIndent()
    } else {
        """
CHAT ONLY WITH THIS MODEL
Native tool calling is unavailable and the text tool protocol has not passed its capability probe.
Do not emit tool-call syntax or claim to have used tools. Answer questions and explain what the user can do manually.
The following tools exist in Kestrel, but are unavailable with this model:
$definitions
        """.trimIndent()
    }
}

private fun decodeTextProtocol(message: ChatMessage): ChatMessage {
    val parsed = TextToolProtocolParser.parse(message.content)
    val calls = parsed.calls.map { item ->
        ToolCall("kestrel_${java.util.UUID.randomUUID()}", item.name, item.arguments.toString())
    }.toMutableList()
    parsed.errors.forEach { error ->
        calls += ToolCall(
            "kestrel_${java.util.UUID.randomUUID()}",
            "__kestrel_parse_error",
            buildJsonObject { put("error", error) }.toString()
        )
    }
    return message.copy(content = parsed.text, toolCalls = message.toolCalls + calls)
}


/** OkHttp callback execution is linked to coroutine cancellation so Stop cancels the network call. */
private suspend fun executeProviderCall(client: OkHttpClient, request: Request): String =
    suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, error: IOException) {
                if (continuation.isActive) {
                    continuation.resumeWithException(mapNetworkError(error))
                }
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    val body = response.use { result ->
                        val content = result.body?.string().orEmpty()
                        if (!result.isSuccessful) {
                            throw ProviderCompatibility.mapHttpError(
                                result.code,
                                content,
                                result.header("Retry-After")
                            )
                        }
                        if (content.isBlank()) throw ProviderError.EmptyResponse()
                        content
                    }
                    if (continuation.isActive) continuation.resume(body)
                } catch (error: Exception) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(
                            if (error is ProviderError) error else mapNetworkError(error)
                        )
                    }
                }
            }
        })
    }

class OpenAICompatibleProvider(private val config: ProviderConfig) : ModelProvider {
    private val client = OkHttpClient.Builder()
        .connectTimeout(config.connectTimeoutMs, TimeUnit.MILLISECONDS)
        .readTimeout(config.readTimeoutMs, TimeUnit.MILLISECONDS)
        .callTimeout(config.callTimeoutMs, TimeUnit.MILLISECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun complete(req: ChatRequest): ChatResponse {
        ensureAllowedUrl(config)
        val body = requestBody(req, streaming = false)
        val responseText = retryProviderRequest { executeWithBaseUrlFallback(body) }
        val root = runCatching { json.parseToJsonElement(responseText).jsonObject }
            .getOrElse { throw ProviderError.InvalidResponse() }
        val choice = (root["choices"] as? JsonArray)?.firstOrNull() as? JsonObject ?: throw ProviderError.EmptyResponse()
        val message = choice["message"] as? JsonObject ?: throw ProviderError.InvalidResponse()
        val nativeMessage = ProviderCompatibility.parseAssistantMessage(message)
        val parsed = if (config.profile.nativeTools || !config.profile.textProtocolWorks) nativeMessage else decodeTextProtocol(nativeMessage)
        val usage = root["usage"] as? JsonObject
        return ChatResponse(
            parsed,
            usage?.get("prompt_tokens")?.jsonPrimitive?.intOrNull ?: 0,
            usage?.get("completion_tokens")?.jsonPrimitive?.intOrNull ?: 0
        )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun stream(req: ChatRequest): Flow<ChatChunk> = channelFlow {
        if (!config.profile.streaming) {
            val response = complete(req.copy(stream = false))
            if (response.message.content.isNotEmpty()) trySend(ChatChunk(text = response.message.content))
            if (response.message.toolCalls.isNotEmpty()) trySend(ChatChunk(toolCalls = response.message.toolCalls))
            trySend(ChatChunk(finished = true))
            return@channelFlow
        }
        ensureAllowedUrl(config)
        val body = requestBody(req, streaming = true)
        withContext(Dispatchers.IO) {
            var response: Response? = null
            try {
                val urls = openAiChatUrls(config.baseUrl)
                var lastNotFound: ProviderError.NotFound? = null
                for (url in urls) {
                    val request = Request.Builder()
                        .url(url)
                        .header("Authorization", "Bearer ${config.apiKey}")
                        .header("User-Agent", providerUserAgent())
                        .header("Accept", "text/event-stream")
                        .post(body.toRequestBody("application/json".toMediaType()))
                        .build()
                    response = client.newCall(request).execute()
                    if (response.code == 404 && url != urls.last()) {
                        response.close()
                        response = null
                        lastNotFound = ProviderError.NotFound()
                        continue
                    }
                    break
                }
                val res = response ?: throw (lastNotFound ?: ProviderError.NotFound())
                res.use {
                    if (!it.isSuccessful) {
                        val errorBody = it.body?.string().orEmpty()
                        throw ProviderCompatibility.mapHttpError(it.code, errorBody, it.header("Retry-After"))
                    }
                    val source = it.body?.source() ?: throw ProviderError.EmptyResponse()
                    val accumulator = OpenAiStreamAccumulator()
                    var done = false
                    while (!source.exhausted() && !done) {
                        val line = source.readUtf8Line() ?: break
                        val delta = accumulator.acceptLine(line) ?: continue
                        if (delta.text.isNotEmpty() || delta.toolCalls.isNotEmpty() || delta.done) {
                            trySend(ChatChunk(delta.text, delta.toolCalls, delta.done))
                        }
                        done = delta.done
                    }
                    if (!done) {
                        val final = accumulator.finish()
                        trySend(ChatChunk(toolCalls = final.toolCalls, finished = true))
                    }
                }
            } catch (error: Exception) {
                close(mapNetworkError(error))
            } finally {
                response?.close()
            }
        }
    }

    override suspend fun listModels(): List<ModelInfo> {
        ensureAllowedUrl(config)
        val request = Request.Builder()
            .url(openAiModelsUrl(config.baseUrl))
            .header("Authorization", "Bearer ${config.apiKey}")
            .header("User-Agent", providerUserAgent())
            .get()
            .build()
        val text = try {
            executeRequest(request)
        } catch (e: ProviderError.NotFound) {
            return emptyList()
        }
        val data = runCatching { json.parseToJsonElement(text).jsonObject["data"]?.jsonArray }.getOrNull()
        return data?.mapNotNull { (it as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull?.let(::ModelInfo) }.orEmpty()
    }

    override suspend fun ping(): PingResult = try {
        complete(ChatRequest(config.model, listOf(ChatMessage(MessageRole.USER, "ping")), maxOutputTokens = 8))
        PingResult(true, "Connection successful")
    } catch (e: Exception) {
        PingResult(false, e.message ?: "Provider unavailable")
    }

    private fun requestBody(req: ChatRequest, streaming: Boolean): String {
        val originalSystem = req.messages.filter { it.role == MessageRole.SYSTEM }.joinToString("\n") { it.content }
        val protocol = if (!config.profile.nativeTools) toolProtocolInstructions(req.tools, config.profile.textProtocolWorks) else ""
        val system = listOf(originalSystem, protocol).filter { it.isNotBlank() }.joinToString("\n\n")
        val outgoing = req.messages.filter { it.role != MessageRole.SYSTEM }.toMutableList()
        if (system.isNotBlank()) {
            if (config.profile.systemRole) {
                outgoing.add(0, ChatMessage(MessageRole.SYSTEM, system))
            } else {
                val firstUser = outgoing.indexOfFirst { it.role == MessageRole.USER }
                if (firstUser >= 0) {
                    val first = outgoing[firstUser]
                    outgoing[firstUser] = first.copy(content = "[System instructions]\n$system\n\n${first.content}")
                } else {
                    outgoing.add(0, ChatMessage(MessageRole.USER, "[System instructions]\n$system"))
                }
            }
        }
        val messages = outgoing.map { m -> buildJsonObject {
            val role = when (m.role) {
                MessageRole.USER -> "user"
                MessageRole.ASSISTANT -> "assistant"
                MessageRole.TOOL -> if (config.profile.toolRole) "tool" else "user"
                MessageRole.SYSTEM -> "system"
            }
            put("role", role)
            val content = if (m.role == MessageRole.TOOL && !config.profile.toolRole) {
                "Tool result for ${m.toolCallId ?: "unknown"}:\n${m.content}"
            } else ProviderCompatibility.stripThinkBlocks(m.content)
            put("content", content)
            if (m.toolCallId != null && m.role == MessageRole.TOOL && config.profile.toolRole) put("tool_call_id", m.toolCallId)
            if (m.toolCalls.isNotEmpty()) put("tool_calls", JsonArray(m.toolCalls.map { c ->
                buildJsonObject {
                    put("id", c.id.ifBlank { "kestrel_${java.util.UUID.randomUUID()}" })
                    put("type", "function")
                    put("function", buildJsonObject { put("name", c.name); put("arguments", c.arguments) })
                }
            }))
        } }
        return buildJsonObject {
            put("model", req.model)
            put("messages", JsonArray(messages))
            put("stream", streaming)
            if (config.profile.maxTokensField == MaxTokensField.MAX_COMPLETION_TOKENS) put("max_completion_tokens", req.maxOutputTokens)
            else put("max_tokens", req.maxOutputTokens)
            if (req.tools.isNotEmpty() && config.profile.nativeTools) {
                put("tools", JsonArray(req.tools.map { tool ->
                    buildJsonObject {
                        put("type", "function")
                        put("function", buildJsonObject {
                            put("name", tool.name)
                            put("description", tool.description)
                            put("parameters", runCatching { Json.parseToJsonElement(tool.parametersJson) }.getOrElse { JsonObject(emptyMap()) })
                        })
                    }
                }))
                if (!config.profile.parallelToolCalls) put("parallel_tool_calls", false)
            }
        }.toString()
    }

    private suspend fun executeWithBaseUrlFallback(body: String): String {
        val urls = openAiChatUrls(config.baseUrl)
        var last: ProviderError.NotFound? = null
        for (url in urls) {
            val request = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer ${config.apiKey}")
                .header("User-Agent", providerUserAgent())
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()
            try {
                return executeRequest(request)
            } catch (e: ProviderError.NotFound) {
                last = e
            }
        }
        throw last ?: ProviderError.NotFound()
    }

    private suspend fun executeRequest(request: Request): String = executeProviderCall(client, request)
}

class AnthropicCompatibleProvider(private val config: ProviderConfig) : ModelProvider {
    private val client = OkHttpClient.Builder()
        .connectTimeout(config.connectTimeoutMs, TimeUnit.MILLISECONDS)
        .readTimeout(config.readTimeoutMs, TimeUnit.MILLISECONDS)
        .callTimeout(config.callTimeoutMs, TimeUnit.MILLISECONDS)
        .build()

    override suspend fun complete(req: ChatRequest): ChatResponse {
        ensureAllowedUrl(config)
        val payload = requestBody(req, streaming = false)
        val request = Request.Builder()
            .url(anthropicMessagesUrl(config.baseUrl))
            .header("x-api-key", config.apiKey)
            .header("anthropic-version", "2023-06-01")
            .header("User-Agent", providerUserAgent())
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()
        val text = retryProviderRequest { executeRequest(request) }
        val obj = runCatching { Json.parseToJsonElement(text).jsonObject }
            .getOrElse { throw ProviderError.InvalidResponse() }
        val blocks = obj["content"] as? JsonArray ?: throw ProviderError.EmptyResponse()
        val textParts = mutableListOf<String>()
        val calls = mutableListOf<ToolCall>()
        blocks.forEach { block ->
            val item = block as? JsonObject ?: return@forEach
            when (item["type"]?.jsonPrimitive?.contentOrNull) {
                "text" -> item["text"]?.jsonPrimitive?.contentOrNull?.let(textParts::add)
                "tool_use" -> {
                    val id = item["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                        ?: "kestrel_${java.util.UUID.randomUUID()}"
                    val name = item["name"]?.jsonPrimitive?.contentOrNull ?: return@forEach
                    val args = item["input"] as? JsonObject ?: JsonObject(emptyMap())
                    calls += ToolCall(id, name, args.toString())
                }
            }
        }
        if (textParts.isEmpty() && calls.isEmpty()) throw ProviderError.EmptyResponse()
        val combined = ChatMessage(MessageRole.ASSISTANT, textParts.joinToString("\n"), calls)
        val parsedMessage = if (config.profile.nativeTools || !config.profile.textProtocolWorks) combined else decodeTextProtocol(combined)
        val usage = obj["usage"] as? JsonObject
        return ChatResponse(
            parsedMessage,
            usage?.get("input_tokens")?.jsonPrimitive?.intOrNull ?: 0,
            usage?.get("output_tokens")?.jsonPrimitive?.intOrNull ?: 0
        )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun stream(req: ChatRequest): Flow<ChatChunk> = channelFlow {
        if (!config.profile.streaming) {
            val result = complete(req.copy(stream = false))
            if (result.message.content.isNotEmpty()) trySend(ChatChunk(text = result.message.content))
            if (result.message.toolCalls.isNotEmpty()) trySend(ChatChunk(toolCalls = result.message.toolCalls))
            trySend(ChatChunk(finished = true))
            return@channelFlow
        }
        ensureAllowedUrl(config)
        val payload = requestBody(req, streaming = true)
        withContext(Dispatchers.IO) {
            try {
                val request = Request.Builder()
                    .url(anthropicMessagesUrl(config.baseUrl))
                    .header("x-api-key", config.apiKey)
                    .header("anthropic-version", "2023-06-01")
                    .header("User-Agent", providerUserAgent())
                    .header("Accept", "text/event-stream")
                    .post(payload.toRequestBody("application/json".toMediaType()))
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        val errorBody = response.body?.string().orEmpty()
                        throw ProviderCompatibility.mapHttpError(
                            response.code, errorBody, response.header("Retry-After")
                        )
                    }
                    val source = response.body?.source() ?: throw ProviderError.EmptyResponse()
                    val accumulator = AnthropicStreamAccumulator()
                    var eventName = ""
                    var finished = false
                    while (!source.exhausted() && !finished) {
                        val line = source.readUtf8Line() ?: break
                        when {
                            line.startsWith(":") -> Unit
                            line.startsWith("event:") -> eventName = line.removePrefix("event:").trim()
                            line.startsWith("data:") -> {
                                val data = line.removePrefix("data:").trimStart()
                                val delta = accumulator.acceptEvent(eventName, data)
                                if (delta != null) {
                                    if (delta.text.isNotEmpty() || delta.toolCalls.isNotEmpty() || delta.done) {
                                        trySend(ChatChunk(delta.text, delta.toolCalls, delta.done))
                                    }
                                    finished = delta.done
                                }
                            }
                            line.isBlank() -> eventName = ""
                        }
                    }
                    if (!finished) {
                        val finalChunk = accumulator.finish()
                        trySend(ChatChunk(toolCalls = finalChunk.toolCalls, finished = true))
                    }
                }
            } catch (error: Exception) {
                close(mapNetworkError(error))
            }
        }
    }

    override suspend fun listModels(): List<ModelInfo> {
        ensureAllowedUrl(config)
        val request = Request.Builder()
            .url(anthropicModelsUrl(config.baseUrl))
            .header("x-api-key", config.apiKey)
            .header("anthropic-version", "2023-06-01")
            .header("User-Agent", providerUserAgent())
            .get()
            .build()
        val response = try { executeRequest(request) } catch (e: ProviderError.NotFound) { return emptyList() }
        val data = runCatching { Json.parseToJsonElement(response).jsonObject["data"]?.jsonArray }.getOrNull()
        return data?.mapNotNull { (it as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull?.let(::ModelInfo) }.orEmpty()
    }

    override suspend fun ping(): PingResult = try {
        complete(ChatRequest(config.model, listOf(ChatMessage(MessageRole.USER, "ping")), maxOutputTokens = 8))
        PingResult(true, "Connection successful")
    } catch (e: Exception) {
        PingResult(false, e.message ?: "Provider unavailable")
    }

    private fun requestBody(req: ChatRequest, streaming: Boolean): String {
        val originalSystem = req.messages.filter { it.role == MessageRole.SYSTEM }.joinToString("\n") { it.content }
        val protocol = if (!config.profile.nativeTools) toolProtocolInstructions(req.tools, config.profile.textProtocolWorks) else ""
        val systemText = listOf(originalSystem, protocol).filter { it.isNotBlank() }.joinToString("\n\n")
        val toolIds = req.messages.filter { it.role == MessageRole.ASSISTANT }.flatMap { it.toolCalls }.map { it.id }.toSet()
        val messages = mutableListOf<Pair<String, JsonElement>>()
        req.messages.filter { it.role != MessageRole.SYSTEM }.forEach { message ->
            when (message.role) {
                MessageRole.USER -> messages += "user" to JsonPrimitive(message.content)
                MessageRole.ASSISTANT -> {
                    val blocks = buildJsonArray {
                        if (message.content.isNotBlank()) add(buildJsonObject { put("type", "text"); put("text", ProviderCompatibility.stripThinkBlocks(message.content)) })
                        message.toolCalls.forEach { call ->
                            add(buildJsonObject {
                                put("type", "tool_use")
                                put("id", call.id.ifBlank { "kestrel_${java.util.UUID.randomUUID()}" })
                                put("name", call.name)
                                put("input", runCatching { Json.parseToJsonElement(call.arguments).jsonObject }.getOrElse { JsonObject(emptyMap()) })
                            })
                        }
                    }
                    if (blocks.isNotEmpty()) messages += "assistant" to blocks
                }
                MessageRole.TOOL -> {
                    val callId = message.toolCallId ?: "kestrel_missing_result"
                    // A repair block keeps orphan tool results in a valid Anthropic assistant/user sequence.
                    if (callId !in toolIds) {
                        messages += "assistant" to buildJsonArray {
                            add(buildJsonObject { put("type", "text"); put("text", "A tool result was restored after a missing assistant tool-use record.") })
                            add(buildJsonObject { put("type", "tool_use"); put("id", callId); put("name", "restored_tool"); put("input", buildJsonObject { }) })
                        }
                    }
                    messages += "user" to buildJsonArray {
                        add(buildJsonObject { put("type", "tool_result"); put("tool_use_id", callId); put("content", message.content) })
                    }
                }
                MessageRole.SYSTEM -> Unit
            }
        }
        if (systemText.isNotBlank() && !config.profile.systemRole) {
            val firstUser = messages.indexOfFirst { it.first == "user" }
            if (firstUser >= 0) {
                val previous = messages[firstUser].second
                val prefix = buildJsonObject { put("type", "text"); put("text", "[System instructions]\n$systemText") }
                val blocks = if (previous is JsonArray) JsonArray(listOf(prefix) + previous) else JsonArray(listOf(prefix, buildJsonObject {
                    put("type", "text"); put("text", (previous as? JsonPrimitive)?.contentOrNull.orEmpty())
                }))
                messages[firstUser] = "user" to blocks
            } else {
                messages.add(0, "user" to JsonArray(listOf(buildJsonObject { put("type", "text"); put("text", "[System instructions]\n$systemText") })))
            }
        }
        val merged = mutableListOf<Pair<String, JsonElement>>()
        messages.forEach { item ->
            val last = merged.lastOrNull()
            if (last != null && last.first == item.first) {
                val combined = JsonArray(asBlocks(last.second) + asBlocks(item.second))
                merged[merged.lastIndex] = item.first to combined
            } else merged += item
        }
        return buildJsonObject {
            put("model", req.model)
            put("max_tokens", req.maxOutputTokens) // Required by Anthropic-compatible endpoints.
            if (systemText.isNotBlank() && config.profile.systemRole) put("system", systemText)
            put("messages", JsonArray(merged.map { (role, content) ->
                buildJsonObject { put("role", role); put("content", content) }
            }))
            if (req.tools.isNotEmpty() && config.profile.nativeTools) put("tools", JsonArray(req.tools.map { tool ->
                buildJsonObject {
                    put("name", tool.name)
                    put("description", tool.description)
                    put("input_schema", runCatching { Json.parseToJsonElement(tool.parametersJson) }.getOrElse { JsonObject(emptyMap()) })
                }
            }))
            put("stream", streaming)
        }.toString()
    }

    private fun asBlocks(element: JsonElement): List<JsonElement> =
        if (element is JsonArray) element.toList() else listOf(buildJsonObject { put("type", "text"); put("text", (element as? JsonPrimitive)?.contentOrNull.orEmpty()) })

    private suspend fun executeRequest(request: Request): String = executeProviderCall(client, request)
}

private fun anthropicMessagesUrl(baseUrl: String): String {
    val base = baseUrl.trim().trimEnd('/')
    return if (base.endsWith("/v1", true)) "$base/messages" else "$base/v1/messages"
}

private fun anthropicModelsUrl(baseUrl: String): String {
    val base = baseUrl.trim().trimEnd('/')
    return if (base.endsWith("/v1", true)) "$base/models" else "$base/v1/models"
}

class LocalLiteRtProvider : ModelProvider {
    override suspend fun complete(req: ChatRequest): ChatResponse =
        throw ProviderError.InvalidResponse()
    override fun stream(req: ChatRequest): Flow<ChatChunk> = flow {
        throw ProviderError.InvalidResponse()
    }
    override suspend fun listModels(): List<ModelInfo> = emptyList()
    override suspend fun ping(): PingResult = PingResult(
        false,
        "On-device LiteRT-LM runtime is not bundled in this build. Choose a cloud provider or add a compatible runtime."
    )
}
