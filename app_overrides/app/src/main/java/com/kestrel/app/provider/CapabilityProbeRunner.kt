package com.kestrel.app.provider

import com.kestrel.app.model.*
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.toList
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

data class ProbeCheck(
    val id: String,
    val passed: Boolean?,
    val detail: String
)

data class ProbeReport(
    val providerId: String,
    val model: String,
    val profile: CapabilityProfile,
    val checks: List<ProbeCheck>,
    val fallback: ProviderFallbackLevel,
    val completedAt: Long = System.currentTimeMillis()
)

/**
 * Runs only synthetic prompts and a dummy echo tool. It never sends workspace files or chat history.
 * Unavailable probe dimensions remain false instead of being guessed as supported.
 */
class CapabilityProbeRunner(
    private val provider: ModelProvider,
    private val providerId: String,
    private val model: String
) {
    suspend fun run(): ProbeReport {
        val checks = mutableListOf<ProbeCheck>()
        var profile = CapabilityProfile()
        val startTime = System.currentTimeMillis()

        try {
            withTimeout(20_000) {
                val ping = provider.ping()
                checks += ProbeCheck("reachability_auth", ping.ok, ping.message)
                if (!ping.ok) {
                    return ProbeReport(providerId, model, profile.copy(probedAt = System.currentTimeMillis()), checks,
                        ProviderFallbackLadder.choose(profile))
                }
            }
        } catch (e: Exception) {
            checks += ProbeCheck("reachability_auth", false, friendly(e))
            return ProbeReport(providerId, model, profile.copy(probedAt = System.currentTimeMillis()), checks,
                ProviderFallbackLadder.choose(profile))
        }

        val systemSentinel = "KESTREL_SYSTEM_PROBE_${(startTime % 100000).toString()}"
        val systemPassed = runCatching {
            withTimeout(20_000) {
                val response = provider.complete(ChatRequest(
                    model,
                    listOf(
                        ChatMessage(MessageRole.SYSTEM, "For this test only, reply with exactly: $systemSentinel"),
                        ChatMessage(MessageRole.USER, "Confirm the instruction.")
                    ),
                    maxOutputTokens = 24
                ))
                response.message.content.contains(systemSentinel)
            }
        }.getOrDefault(false)
        profile = profile.copy(systemRole = systemPassed)
        checks += ProbeCheck("system_role", systemPassed, if (systemPassed) "System role accepted." else "System role was not confirmed.")

        val dummyTool = ToolDefinition(
            name = "probe_echo",
            description = "Return the supplied text unchanged. This is a harmless provider capability probe.",
            risk = RiskLevel.READ,
            parametersJson = """{"type":"object","properties":{"text":{"type":"string"}},"required":["text"]}"""
        )
        val nativeCall = runCatching {
            withTimeout(20_000) {
                provider.complete(ChatRequest(
                    model,
                    listOf(
                        ChatMessage(MessageRole.USER, "Call probe_echo with the text value exactly equal to ok. Do not answer in prose.")
                    ),
                    tools = listOf(dummyTool),
                    maxOutputTokens = 64
                )).message.toolCalls.firstOrNull { it.name == "probe_echo" }
            }
        }.getOrNull()
        val nativeTools = nativeCall != null && runCatching {
            Json.parseToJsonElement(nativeCall.arguments).jsonObject["text"]?.toString()?.trim('"') == "ok"
        }.getOrDefault(false)
        profile = profile.copy(nativeTools = nativeTools)
        checks += ProbeCheck("native_tools", nativeTools, if (nativeTools) "Native tool calls are available." else "Native tool calls were not confirmed.")

        val toolRole = if (nativeTools && nativeCall != null) {
            runCatching {
                withTimeout(20_000) {
                    val response = provider.complete(ChatRequest(
                        model,
                        listOf(
                            ChatMessage(MessageRole.ASSISTANT, "", listOf(nativeCall)),
                            ChatMessage(MessageRole.TOOL, "probe_echo result: ok", toolCallId = nativeCall.id),
                            ChatMessage(MessageRole.USER, "Repeat the tool result exactly.")
                        ),
                        maxOutputTokens = 24
                    ))
                    response.message.content.contains("ok", ignoreCase = true)
                }
            }.getOrDefault(false)
        } else false
        profile = profile.copy(toolRole = toolRole)
        checks += ProbeCheck("tool_result_role", toolRole,
            if (toolRole) "Tool result messages were accepted." else "Tool result role was not confirmed.")

        val textProtocol = runCatching {
            withTimeout(20_000) {
                val response = provider.complete(ChatRequest(
                    model,
                    listOf(ChatMessage(MessageRole.USER,
                        "For this test only, emit exactly one tool block and no prose: <kestrel_tool name=\"probe_echo\">{\"text\":\"ok\"}</kestrel_tool>")),
                    maxOutputTokens = 64
                ))
                val parsed = TextToolProtocolParser.parse(response.message.content)
                parsed.calls.any { it.name == "probe_echo" && it.arguments["text"]?.toString()?.trim('"') == "ok" }
            }
        }.getOrDefault(false)
        profile = profile.copy(textProtocolWorks = textProtocol)
        checks += ProbeCheck("text_tool_protocol", textProtocol,
            if (textProtocol) "The text tool protocol is available." else "The text tool protocol was not confirmed.")

        // These capabilities require request fields or image parts not exposed by the current common interface.
        checks += ProbeCheck("streaming", null, "Streaming must be verified by the provider transport adapter.")
        checks += ProbeCheck("streaming_tool_calls", null, "Streaming tool-call deltas must be verified by the provider transport adapter.")
        checks += ProbeCheck("vision", null, "Vision probing is unavailable until image parts are supported.")
        checks += ProbeCheck("json_mode", null, "JSON-mode probing is unavailable until the request interface exposes JSON mode.")
        checks += ProbeCheck("max_tokens_field", null, "The selected token field is configured by the provider adapter.")
        checks += ProbeCheck("temperature", null, "Temperature probing is unavailable until request options are exposed.")

        profile = profile.copy(probedAt = System.currentTimeMillis())
        return ProbeReport(providerId, model, profile, checks, ProviderFallbackLadder.choose(profile))
    }

    private fun friendly(error: Throwable): String =
        error.message?.takeIf { it.isNotBlank() } ?: "The provider could not complete this capability check."
}
