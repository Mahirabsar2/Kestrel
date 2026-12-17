package com.kestrel.app.agent

import com.kestrel.app.model.*
import com.kestrel.app.provider.ModelProvider
import com.kestrel.app.tools.ToolRegistry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class AgentLoop(
    private val provider: ModelProvider,
    private val registry: ToolRegistry,
    private val permission: suspend (String, RiskLevel, String) -> Boolean,
    private val maxIterations: Int = 25,
    private val afterTool: suspend (String, String, String) -> Unit = { _, _, _ -> },
    private val onStreamChunk: suspend (String) -> Unit = { }
) {
    fun run(
        messages: List<ChatMessage>,
        model: String,
        context: ToolContext
    ): Flow<ChatMessage> = flow {
        val transcript = messages.toMutableList()
        repeat(maxIterations.coerceIn(1, 25)) {
            val assistantText = StringBuilder()
            val streamedCalls = mutableListOf<ToolCall>()
            provider.stream(
                ChatRequest(model, transcript, registry.list(), stream = true)
            ).collect { chunk ->
                if (chunk.text.isNotEmpty()) {
                    assistantText.append(chunk.text)
                    onStreamChunk(chunk.text)
                }
                if (chunk.toolCalls.isNotEmpty()) streamedCalls += chunk.toolCalls
            }
            val uniqueCalls = streamedCalls.distinctBy { it.id }
            val assistantMessage = ChatMessage(MessageRole.ASSISTANT, assistantText.toString(), uniqueCalls)
            transcript += assistantMessage
            if (assistantMessage.content.isNotBlank() || assistantMessage.toolCalls.isEmpty()) {
                emit(assistantMessage)
            }
            if (assistantMessage.toolCalls.isEmpty()) return@flow

            for (call in assistantMessage.toolCalls) {
                if (call.name == "__kestrel_parse_error") {
                    val error = runCatching {
                        Json.parseToJsonElement(call.arguments).jsonObject["error"]?.jsonPrimitive?.content
                    }.getOrNull() ?: "The tool block could not be parsed."
                    val parseResult = ChatMessage(
                        MessageRole.TOOL,
                        "Text tool protocol parse error: $error",
                        toolCallId = call.id
                    )
                    transcript += parseResult
                    emit(parseResult)
                    continue
                }

                val tool = registry.get(call.name)
                if (tool == null) {
                    val unknown = ChatMessage(
                        MessageRole.TOOL,
                        "Unknown tool '${call.name}'. Check the available tool list and use an exact tool name.",
                        toolCallId = call.id
                    )
                    transcript += unknown
                    emit(unknown)
                    continue
                }

                val definition = tool.definition
                if (definition.risk == RiskLevel.EXTERNAL || definition.risk == RiskLevel.DANGEROUS) {
                    val restricted = ChatMessage(
                        MessageRole.TOOL,
                        "This build does not execute external-service or dangerous tools. The action was blocked before it ran.",
                        toolCallId = call.id
                    )
                    transcript += restricted
                    emit(restricted)
                    continue
                }
                if (!permission(call.name, definition.risk, call.arguments)) {
                    val denied = ChatMessage(
                        MessageRole.TOOL,
                        "Approval is required for ${call.name}; the action was not run.",
                        toolCallId = call.id
                    )
                    transcript += denied
                    emit(denied)
                    continue
                }

                val result = registry.execute(call.name, call.arguments, context)
                val toolMessage = ChatMessage(
                    MessageRole.TOOL,
                    result.content.take(12_000),
                    toolCallId = call.id
                )
                transcript += toolMessage
                emit(toolMessage)
                afterTool(call.name, call.arguments, result.content)
            }
        }
        emit(ChatMessage(MessageRole.ASSISTANT, "Stopped because the turn reached its iteration limit."))
    }
}
