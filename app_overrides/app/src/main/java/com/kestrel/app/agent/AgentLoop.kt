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
    private val afterTool: suspend (String, String, String) -> Unit = { _, _, _ -> }
) {
    fun run(
        messages: List<ChatMessage>,
        model: String,
        context: ToolContext
    ): Flow<ChatMessage> = flow {
        val transcript = messages.toMutableList()
        repeat(maxIterations.coerceIn(1, 25)) {
            val response = provider.complete(ChatRequest(model, transcript, registry.list()))
            transcript += response.message
            if (response.message.content.isNotBlank() || response.message.toolCalls.isEmpty()) {
                emit(response.message)
            }
            if (response.message.toolCalls.isEmpty()) return@flow

            for (call in response.message.toolCalls) {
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
