package com.kestrel.app.security

import com.kestrel.app.agent.SubAgentRunner
import com.kestrel.app.model.*
import com.kestrel.app.provider.ModelProvider
import com.kestrel.app.tools.Tool
import com.kestrel.app.tools.ToolRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.junit.Assert.*
import org.junit.Test

class SecurityPolicyTests {
    @Test fun dangerousAndExternalAlwaysRequireApproval() {
        val permissions = PermissionManager(PermissionMode.AUTO_READ_WRITE)
        permissions.alwaysAllow("external_send")
        permissions.alwaysAllow("device_tap")
        assertFalse(permissions.decide("external_send", RiskLevel.EXTERNAL))
        assertFalse(permissions.decide("device_tap", RiskLevel.DANGEROUS))
        assertTrue(permissions.decide("read_file", RiskLevel.READ))
        assertTrue(permissions.decide("write_file", RiskLevel.WRITE))
    }

    @Test fun planModeAllowsOnlyRead() {
        val permissions = PermissionManager(PermissionMode.PLAN)
        assertTrue(permissions.decide("list_files", RiskLevel.READ))
        assertFalse(permissions.decide("write_file", RiskLevel.WRITE))
        assertFalse(permissions.decide("web_fetch", RiskLevel.EXTERNAL))
        assertFalse(permissions.decide("tap", RiskLevel.DANGEROUS))
    }

    @Test fun alwaysAllowCanBeRevokedForOrdinaryTools() {
        val permissions = PermissionManager(PermissionMode.ASK)
        permissions.alwaysAllow("read_file")
        assertTrue(permissions.decide("read_file", RiskLevel.READ))
        permissions.revoke("read_file")
        assertFalse(permissions.decide("read_file", RiskLevel.READ))
    }

    @Test fun subAgentReceivesOnlyReadToolsAndRunsThem() = runBlocking {
        var readExecutions = 0
        var writeExecutions = 0
        val registry = ToolRegistry()
        registry.register(Tool(ToolDefinition("lookup", "Read-only lookup", RiskLevel.READ)) { _, _ ->
            readExecutions++
            ToolResult("lookup finished")
        })
        registry.register(Tool(ToolDefinition("save", "Write action", RiskLevel.WRITE)) { _, _ ->
            writeExecutions++
            ToolResult("saved")
        })
        val fake = ReadOnlySubAgentFakeProvider()
        val result = SubAgentRunner(registry, fake).run("Inspect the data", "fake-model")
        assertEquals("child complete", result)
        assertEquals(1, readExecutions)
        assertEquals(0, writeExecutions)
        assertTrue(fake.advertisedTools.all { it == "lookup" })
    }

    @Test fun subAgentDepthIsLimitedToTwo() = runBlocking {
        val registry = ToolRegistry()
        val runner = SubAgentRunner(registry, ReadOnlySubAgentFakeProvider())
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { runner.run("nested", "fake-model", depth = 3) }
        }
    }
}

private class ReadOnlySubAgentFakeProvider : ModelProvider {
    var advertisedTools: List<String> = emptyList()

    override suspend fun complete(req: ChatRequest): ChatResponse {
        advertisedTools = req.tools.map { it.name }
        return if (req.messages.lastOrNull()?.role == MessageRole.TOOL) {
            ChatResponse(ChatMessage(MessageRole.ASSISTANT, "child complete"))
        } else {
            ChatResponse(ChatMessage(
                MessageRole.ASSISTANT,
                "",
                listOf(ToolCall("read-call", "lookup", "{}"))
            ))
        }
    }

    override fun stream(req: ChatRequest): Flow<ChatChunk> = flow {
        val result = complete(req)
        emit(ChatChunk(text = result.message.content, toolCalls = result.message.toolCalls))
        emit(ChatChunk(finished = true))
    }

    override suspend fun listModels(): List<ModelInfo> = listOf(ModelInfo("fake-model"))
    override suspend fun ping(): PingResult = PingResult(true, "ok")
}
