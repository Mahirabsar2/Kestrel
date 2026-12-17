package com.kestrel.app.agent

import com.kestrel.app.model.*
import com.kestrel.app.provider.ModelProvider
import com.kestrel.app.tools.ToolRegistry
import kotlinx.coroutines.flow.toList

class SubAgentRunner(private val registry: ToolRegistry, private val provider: ModelProvider) {
    suspend fun run(
        prompt: String,
        model: String,
        depth: Int = 1,
        maxIterations: Int = 5,
        parentPermission: (String, RiskLevel) -> Boolean = { _, risk -> risk == RiskLevel.READ }
    ): String {
        require(depth in 1..2) { "Sub-agent nesting depth is limited to two." }

        // Build a child-only registry so non-READ tools are not even advertised to the child model.
        val readOnlyRegistry = ToolRegistry()
        registry.list()
            .filter { it.risk == RiskLevel.READ && parentPermission(it.name, it.risk) }
            .forEach { definition ->
                registry.get(definition.name)?.let(readOnlyRegistry::register)
            }

        val loop = AgentLoop(
            provider = provider,
            registry = readOnlyRegistry,
            permission = { name, risk, _ ->
                risk == RiskLevel.READ && parentPermission(name, risk)
            },
            maxIterations = maxIterations.coerceIn(1, 10)
        )
        val transcript = loop.run(
            messages = listOf(ChatMessage(MessageRole.USER, prompt)),
            model = model,
            context = ToolContext(sessionId = "subagent-$depth", source = "sub-agent")
        ).toList()

        return transcript.lastOrNull { it.role == MessageRole.ASSISTANT }?.content
            ?: transcript.lastOrNull()?.content
            ?: "The sub-agent did not return a response."
    }
}
