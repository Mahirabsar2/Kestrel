package com.kestrel.app.agent

import com.kestrel.app.model.*
import com.kestrel.app.provider.ModelProvider
import com.kestrel.app.tools.Tool
import com.kestrel.app.tools.ToolRegistry
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.*
import org.junit.Test

class AgentLoopTests {
    @Test fun emitsPlainTextReply() = runBlocking {
        val provider = ScriptedAgentProvider { ChatResponse(ChatMessage(MessageRole.ASSISTANT, "hello")) }
        val events = AgentLoop(provider, ToolRegistry(), { _, _, _ -> true })
            .run(listOf(ChatMessage(MessageRole.USER, "hi")), "fake", ToolContext(sessionId = "s"))
            .toList()
        assertEquals("hello", events.single().content)
    }

    @Test fun executesOneApprovedToolThenReturnsFinalAnswer() = runBlocking {
        var executions = 0
        val registry = ToolRegistry()
        registry.register(Tool(ToolDefinition("lookup", "Look up a value", RiskLevel.READ)) { _, _ ->
            executions++
            ToolResult("value=42")
        })
        val provider = ScriptedAgentProvider { req ->
            if (req.messages.last().role == MessageRole.TOOL) {
                ChatResponse(ChatMessage(MessageRole.ASSISTANT, "The answer is 42."))
            } else {
                ChatResponse(ChatMessage(
                    MessageRole.ASSISTANT,
                    "",
                    listOf(ToolCall("call-1", "lookup", "{}"))
                ))
            }
        }
        val events = AgentLoop(provider, registry, { _, _, _ -> true })
            .run(listOf(ChatMessage(MessageRole.USER, "find it")), "fake", ToolContext(sessionId = "s"))
            .toList()
        assertEquals(1, executions)
        assertTrue(events.any { it.role == MessageRole.TOOL && it.content == "value=42" })
        assertEquals("The answer is 42.", events.last().content)
    }

    @Test fun executesSeveralToolCallsInOrder() = runBlocking {
        val order = mutableListOf<String>()
        val registry = ToolRegistry()
        listOf("first", "second").forEach { name ->
            registry.register(Tool(ToolDefinition(name, "Record order", RiskLevel.READ)) { _, _ ->
                order += name
                ToolResult("$name complete")
            })
        }
        val provider = ScriptedAgentProvider { req ->
            if (req.messages.last().role == MessageRole.TOOL && req.messages.count { it.role == MessageRole.TOOL } >= 2) {
                ChatResponse(ChatMessage(MessageRole.ASSISTANT, "both finished"))
            } else if (req.messages.size == 1) {
                ChatResponse(ChatMessage(
                    MessageRole.ASSISTANT,
                    "",
                    listOf(
                        ToolCall("c1", "first", "{}"),
                        ToolCall("c2", "second", "{}")
                    )
                ))
            } else {
                ChatResponse(ChatMessage(MessageRole.ASSISTANT, "both finished"))
            }
        }
        AgentLoop(provider, registry, { _, _, _ -> true })
            .run(listOf(ChatMessage(MessageRole.USER, "run both")), "fake", ToolContext())
            .toList()
        assertEquals(listOf("first", "second"), order)
    }

    @Test fun rejectsMalformedToolArgumentsAndReturnsErrorToModel() = runBlocking {
        val registry = ToolRegistry()
        registry.register(Tool(ToolDefinition("lookup", "Requires JSON", RiskLevel.READ)) { _, _ ->
            ToolResult("should not execute")
        })
        val provider = ScriptedAgentProvider { req ->
            if (req.messages.last().role == MessageRole.TOOL) {
                ChatResponse(ChatMessage(MessageRole.ASSISTANT, req.messages.last().content))
            } else {
                ChatResponse(ChatMessage(
                    MessageRole.ASSISTANT,
                    "",
                    listOf(ToolCall("bad-call", "lookup", "{bad json"))
                ))
            }
        }
        val events = AgentLoop(provider, registry, { _, _, _ -> true })
            .run(listOf(ChatMessage(MessageRole.USER, "try")), "fake", ToolContext())
            .toList()
        assertTrue(events.any { it.role == MessageRole.TOOL && it.content.contains("not valid JSON") })
    }

    @Test fun stopsAtConfiguredIterationLimit() = runBlocking {
        var requests = 0
        val registry = ToolRegistry()
        registry.register(Tool(ToolDefinition("again", "Continue loop", RiskLevel.READ)) { _, _ -> ToolResult("ok") })
        val provider = ScriptedAgentProvider {
            requests++
            ChatResponse(ChatMessage(
                MessageRole.ASSISTANT,
                "",
                listOf(ToolCall("call-$requests", "again", "{}"))
            ))
        }
        val events = AgentLoop(provider, registry, { _, _, _ -> true }, maxIterations = 2)
            .run(listOf(ChatMessage(MessageRole.USER, "loop")), "fake", ToolContext())
            .toList()
        assertEquals(2, requests)
        assertTrue(events.last().content.contains("iteration limit"))
    }

    @Test fun cancellationStopsAnInFlightProviderCall() = runBlocking {
        val provider = ScriptedAgentProvider {
            delay(10_000)
            ChatResponse(ChatMessage(MessageRole.ASSISTANT, "too late"))
        }
        val job = launch {
            AgentLoop(provider, ToolRegistry(), { _, _, _ -> true })
                .run(listOf(ChatMessage(MessageRole.USER, "wait")), "fake", ToolContext())
                .toList()
        }
        yield()
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
    }

    @Test fun approvalCallbackReceivesToolAndArguments() = runBlocking {
        val registry = ToolRegistry()
        registry.register(Tool(ToolDefinition("lookup", "Read data", RiskLevel.READ)) { _, _ -> ToolResult("done") })
        val provider = ScriptedAgentProvider { req ->
            if (req.messages.last().role == MessageRole.TOOL) {
                ChatResponse(ChatMessage(MessageRole.ASSISTANT, "complete"))
            } else {
                ChatResponse(ChatMessage(
                    MessageRole.ASSISTANT,
                    "",
                    listOf(ToolCall("call", "lookup", """{"path":"readme.md"}"""))
                ))
            }
        }
        var captured = ""
        AgentLoop(provider, registry, { name, risk, args ->
            captured = "$name|${risk.name}|$args"
            true
        }).run(listOf(ChatMessage(MessageRole.USER, "read")), "fake", ToolContext()).toList()
        assertEquals("""lookup|READ|{"path":"readme.md"}""", captured)
    }
}

private class ScriptedAgentProvider(
    private val script: suspend (ChatRequest) -> ChatResponse
) : ModelProvider {
    override suspend fun complete(req: ChatRequest): ChatResponse = script(req)
    override fun stream(req: ChatRequest): Flow<ChatChunk> = flow {
        val response = complete(req)
        if (response.message.content.isNotEmpty()) emit(ChatChunk(text = response.message.content))
        if (response.message.toolCalls.isNotEmpty()) emit(ChatChunk(toolCalls = response.message.toolCalls))
        emit(ChatChunk(finished = true))
    }
    override suspend fun listModels(): List<ModelInfo> = listOf(ModelInfo("fake"))
    override suspend fun ping(): PingResult = PingResult(true, "ok")
}
