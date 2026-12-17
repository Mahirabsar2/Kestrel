package com.kestrel.app.provider

import com.kestrel.app.model.ChatMessage
import com.kestrel.app.model.MessageRole
import com.kestrel.app.model.ToolCall
import kotlinx.serialization.json.*
import java.util.UUID

/** Parsers for the compatibility differences commonly found in OpenAI-compatible endpoints. */
object ProviderCompatibility {
    private val json = Json { ignoreUnknownKeys = true }

    fun parseToolCalls(raw: JsonArray?): List<ToolCall> = raw.orEmpty().mapNotNull { element ->
        val call = element as? JsonObject ?: return@mapNotNull null
        val fn = call["function"] as? JsonObject ?: call
        val name = fn["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val id = call["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: "kestrel_${UUID.randomUUID()}"
        val arguments = fn["arguments"] ?: fn["parameters"] ?: JsonObject(emptyMap())
        ToolCall(id, name, when (arguments) {
            is JsonPrimitive -> if (arguments.isString) arguments.content else arguments.toString()
            else -> arguments.toString()
        })
    }

    fun parseAssistantMessage(message: JsonObject): ChatMessage {
        val rawContent = when (val value = message["content"]) {
            null, JsonNull -> ""
            is JsonPrimitive -> value.contentOrNull.orEmpty()
            is JsonArray -> value.mapNotNull { block ->
                val obj = block as? JsonObject ?: return@mapNotNull null
                if (obj["type"]?.jsonPrimitive?.contentOrNull in setOf("text", null)) {
                    obj["text"]?.jsonPrimitive?.contentOrNull
                } else null
            }.joinToString("\n")
            else -> value.toString()
        }
        val calls = parseToolCalls(message["tool_calls"] as? JsonArray)
        val legacy = message["function_call"] as? JsonObject
        val allCalls = if (legacy != null) calls + parseToolCalls(JsonArray(listOf(buildJsonObject {
            put("function", legacy)
        }))) else calls
        return ChatMessage(MessageRole.ASSISTANT, stripThinkBlocks(rawContent), allCalls)
    }

    /** Removes provider-specific hidden thinking markup from the visible assistant text. */
    fun stripThinkBlocks(value: String): String =
        value.replace(Regex("(?is)<think>.*?</think>"), "")
            .replace(Regex("[ \\t]{2,}"), " ")
            .trim()

    fun errorMessage(body: String): String {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return "The provider returned an empty error response."
        val parsed = runCatching { json.parseToJsonElement(trimmed).jsonObject }.getOrNull()
        val nested = parsed?.get("error") as? JsonObject
        val message = nested?.get("message")?.jsonPrimitive?.contentOrNull
            ?: parsed?.get("message")?.jsonPrimitive?.contentOrNull
            ?: parsed?.get("detail")?.jsonPrimitive?.contentOrNull
        if (!message.isNullOrBlank()) return message.take(300)
        return if (trimmed.startsWith("<!DOCTYPE", true) || trimmed.startsWith("<html", true)) {
            "The server returned an HTML page instead of JSON: " + trimmed.take(300)
        } else trimmed.take(300)
    }

    fun mapHttpError(status: Int, body: String, retryAfter: String? = null): ProviderError {
        val detail = errorMessage(body)
        val contextError = status == 400 && Regex("(?i)(context length|maximum context|too many tokens|prompt is too long)").containsMatchIn(detail)
        return when {
            status == 401 -> ProviderError.Unauthorized()
            status == 403 -> ProviderError.Forbidden()
            status == 404 -> ProviderError.NotFound()
            status == 429 -> ProviderError.RateLimited(parseRetryAfterSeconds(retryAfter))
            status in 500..599 -> ProviderError.ServerError()
            contextError -> ProviderError.ContextTooLong()
            else -> ProviderError.InvalidResponse()
        }
    }

    private fun parseRetryAfterSeconds(value: String?): Long? {
        val raw = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        raw.toLongOrNull()?.let { return it.coerceAtLeast(0) }
        return runCatching {
            val target = java.time.ZonedDateTime.parse(
                raw,
                java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME
            ).toEpochSecond()
            (target - java.time.Instant.now().epochSecond).coerceAtLeast(0)
        }.getOrNull()
    }
}

data class StreamDelta(val text: String = "", val toolCalls: List<ToolCall> = emptyList(), val done: Boolean = false)

/** Incremental SSE parser; tolerates comment lines and both "data:" and "data: " framing. */
class OpenAiStreamAccumulator {
    private data class CallBuilder(
        var id: String = "",
        var name: String = "",
        val arguments: StringBuilder = StringBuilder()
    )

    private val calls = sortedMapOf<Int, CallBuilder>()
    private var fallbackIndex = 0
    private var activeFallbackIndex: Int? = null

    fun acceptLine(line: String): StreamDelta? {
        val trimmed = line.trimStart()
        if (trimmed.isBlank() || trimmed.startsWith(":")) return null
        if (!trimmed.startsWith("data:")) return null
        val data = trimmed.removePrefix("data:").trimStart()
        if (data == "[DONE]") return finish()
        val root = runCatching { Json.parseToJsonElement(data).jsonObject }.getOrNull() ?: return null
        val choice = (root["choices"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        val delta = choice["delta"] as? JsonObject ?: return null
        val text = delta["content"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val toolDeltas = delta["tool_calls"] as? JsonArray
        toolDeltas?.forEach { item ->
            val obj = item as? JsonObject ?: return@forEach
            val fn = obj["function"] as? JsonObject
            val explicitIndex = obj["index"]?.jsonPrimitive?.intOrNull
            val hasNewCallMarker = obj["id"]?.jsonPrimitive?.contentOrNull?.isNotBlank() == true ||
                fn?.get("name")?.jsonPrimitive?.contentOrNull?.isNotBlank() == true
            val index = explicitIndex ?: if (hasNewCallMarker && activeFallbackIndex != null) {
                fallbackIndex++
                fallbackIndex - 1
            } else {
                activeFallbackIndex ?: 0
            }
            if (explicitIndex == null) activeFallbackIndex = index
            fallbackIndex = maxOf(fallbackIndex, index + 1)
            val builder = calls.getOrPut(index) { CallBuilder() }
            obj["id"]?.jsonPrimitive?.contentOrNull?.let { if (it.isNotBlank()) builder.id = it }
            fn?.get("name")?.jsonPrimitive?.contentOrNull?.let { builder.name += it }
            fn?.get("arguments")?.jsonPrimitive?.contentOrNull?.let { builder.arguments.append(it) }
        }
        // Some legacy providers send function_call rather than tool_calls.
        (delta["function_call"] as? JsonObject)?.let { fn ->
            val builder = calls.getOrPut(0) { CallBuilder(id = "kestrel_${UUID.randomUUID()}") }
            fn["name"]?.jsonPrimitive?.contentOrNull?.let { builder.name += it }
            fn["arguments"]?.jsonPrimitive?.contentOrNull?.let { builder.arguments.append(it) }
        }
        val finishReason = choice["finish_reason"]?.jsonPrimitive?.contentOrNull
        return if (finishReason in setOf("tool_calls", "function_call", "stop", "end_turn") && calls.isNotEmpty()) {
            StreamDelta(text = text, toolCalls = buildCalls(), done = true)
        } else if (text.isNotEmpty()) StreamDelta(text = text) else null
    }

    fun finish(): StreamDelta = StreamDelta(toolCalls = buildCalls(), done = true)

    private fun buildCalls(): List<ToolCall> = calls.values.mapNotNull { call ->
        if (call.name.isBlank()) return@mapNotNull null
        ToolCall(
            call.id.ifBlank { "kestrel_${UUID.randomUUID()}" },
            call.name,
            call.arguments.toString().ifBlank { "{}" }
        )
    }
}

data class TextProtocolCall(val name: String, val arguments: JsonObject, val rawArguments: String)
data class TextProtocolParseResult(val text: String, val calls: List<TextProtocolCall>, val errors: List<String>)

/** Fallback tool protocol for providers whose native function calling is unavailable. */
object TextToolProtocolParser {
    private val block = Regex(
        """<kestrel_tool\s+name\s*=\s*["']([^"']+)["']\s*>(.*?)</kestrel_tool>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    fun parse(reply: String): TextProtocolParseResult {
        val calls = mutableListOf<TextProtocolCall>()
        val errors = mutableListOf<String>()
        val matches = block.findAll(reply).toList()
        matches.forEachIndexed { index, match ->
            val name = match.groupValues[1].trim()
            val raw = match.groupValues[2].replace(Regex("^\\s*```(?:json)?\\s*", RegexOption.IGNORE_CASE), "")
                .replace(Regex("\\s*```\\s*$"), "").trim()
            val repaired = repairJson(raw)
            val args = runCatching { Json.parseToJsonElement(repaired).jsonObject }.getOrNull()
            if (name.isBlank() || args == null) {
                errors += "Tool block ${index + 1} has invalid JSON near character ${firstErrorOffset(repaired)}."
            } else {
                calls += TextProtocolCall(name, args, raw)
            }
        }
        val visible = block.replace(reply, "").trim()
        return TextProtocolParseResult(visible, calls, errors)
    }

    fun repairJson(input: String): String {
        val noFences = input.replace(Regex("^```(?:json)?\\s*", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s*```$"), "")
        val escapedLines = StringBuilder()
        var inString = false
        var escaped = false
        for (ch in noFences) {
            when {
                escaped -> { escapedLines.append(ch); escaped = false }
                ch == '\\' && inString -> { escapedLines.append(ch); escaped = true }
                ch == '"' -> { escapedLines.append(ch); inString = !inString }
                ch == '\n' && inString -> escapedLines.append("\\n")
                ch == '\r' && inString -> Unit
                else -> escapedLines.append(ch)
            }
        }
        return escapedLines.toString().replace(Regex(",\\s*([}\\]])"), "$1")
    }

    private fun firstErrorOffset(value: String): Int =
        runCatching { Json.parseToJsonElement(value) }.exceptionOrNull()?.message
            ?.let { Regex("offset (\\d+)").find(it)?.groupValues?.get(1)?.toIntOrNull() } ?: 0
}
