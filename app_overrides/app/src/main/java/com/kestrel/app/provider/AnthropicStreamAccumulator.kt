package com.kestrel.app.provider

import com.kestrel.app.model.ToolCall
import kotlinx.serialization.json.*
import java.util.UUID

/** Parses Anthropic Messages SSE events and assembles tool_use input_json_delta fragments. */
class AnthropicStreamAccumulator {
    private data class ToolState(
        var id: String,
        var name: String,
        val arguments: StringBuilder = StringBuilder()
    )

    private val tools = sortedMapOf<Int, ToolState>()
    private var fallbackIndex = 0
    private val blockTypes = mutableMapOf<Int, String>()

    fun acceptEvent(event: String, data: String): StreamDelta? {
        if (data.isBlank() || data.trim() == "[DONE]") return null
        val root = runCatching { Json.parseToJsonElement(data).jsonObject }.getOrNull() ?: return null
        return when (event) {
            "content_block_start" -> {
                val index = root["index"]?.jsonPrimitive?.intOrNull ?: fallbackIndex++
                val block = root["content_block"] as? JsonObject ?: return null
                val type = block["type"]?.jsonPrimitive?.contentOrNull.orEmpty()
                blockTypes[index] = type
                if (type == "tool_use") {
                    val id = block["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                        ?: "kestrel_${UUID.randomUUID()}"
                    val name = block["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    tools[index] = ToolState(id, name)
                }
                null
            }
            "content_block_delta" -> {
                val index = root["index"]?.jsonPrimitive?.intOrNull ?: 0
                val delta = root["delta"] as? JsonObject ?: return null
                when (delta["type"]?.jsonPrimitive?.contentOrNull) {
                    "text_delta" -> StreamDelta(text = delta["text"]?.jsonPrimitive?.contentOrNull.orEmpty())
                    "input_json_delta" -> {
                        tools[index]?.arguments?.append(delta["partial_json"]?.jsonPrimitive?.contentOrNull.orEmpty())
                        null
                    }
                    // Thinking blocks are retained as non-visible data by the session layer; never emit them as user-facing text.
                    "thinking_delta", "signature_delta" -> null
                    else -> null
                }
            }
            "message_stop" -> finish()
            "error" -> {
                val message = (root["error"] as? JsonObject)?.get("message")?.jsonPrimitive?.contentOrNull
                    ?: "The Anthropic-compatible provider returned a streaming error."
                throw ProviderError.InvalidResponse()
            }
            else -> null
        }
    }

    fun finish(): StreamDelta = StreamDelta(toolCalls = tools.values.mapNotNull { tool ->
        if (tool.name.isBlank()) return@mapNotNull null
        ToolCall(tool.id, tool.name, tool.arguments.toString().ifBlank { "{}" })
    }, done = true)
}
