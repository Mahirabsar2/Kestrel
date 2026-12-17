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
 * Uses only synthetic data and a harmless echo tool. The optional factory lets each probe
 * explicitly enable only the feature it is testing, while normal app profiles remain conservative.
 */
class CapabilityProbeRunner(
    private val provider: ModelProvider,
    private val providerId: String,
    private val model: String,
    private val providerFactory: ((CapabilityProfile) -> ModelProvider)? = null
) {
    private fun candidate(profile: CapabilityProfile): ModelProvider =
        providerFactory?.invoke(profile) ?: provider

    suspend fun run(): ProbeReport {
        val checks = mutableListOf<ProbeCheck>()
        var profile = CapabilityProfile()
        val startTime = System.currentTimeMillis()

        val ping = try {
            withTimeout(20_000) { provider.ping() }
        } catch (e: Exception) {
            checks += ProbeCheck("reachability_auth", false, friendly(e))
            return report(profile, checks)
        }
        checks += ProbeCheck("reachability_auth", ping.ok, ping.message)
        if (!ping.ok) return report(profile, checks)

        val systemSentinel = "KESTREL_SYSTEM_PROBE_${(startTime % 100000)}"
        val systemPassed = runCatching {
            withTimeout(20_000) {
                val response = candidate(profile.copy(systemRole = true)).complete(ChatRequest(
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
        checks += ProbeCheck(
            "system_role",
            systemPassed,
            if (systemPassed) "System role accepted." else "System role was not confirmed; Kestrel will merge instructions into the first user message."
        )

        val dummyTool = ToolDefinition(
            name = "probe_echo",
            description = "Return the supplied text unchanged. This is a harmless provider capability probe.",
            risk = RiskLevel.READ,
            parametersJson = """{"type":"object","properties":{"text":{"type":"string"}},"required":["text"]}"""
        )
        val nativeCall = runCatching {
            withTimeout(20_000) {
                candidate(profile.copy(nativeTools = true, systemRole = systemPassed)).complete(ChatRequest(
                    model,
                    listOf(ChatMessage(
                        MessageRole.USER,
                        "Call probe_echo with the text value exactly equal to ok. Do not answer in prose."
                    )),
                    tools = listOf(dummyTool),
                    maxOutputTokens = 64
                )).message.toolCalls.firstOrNull { it.name == "probe_echo" }
            }
        }.getOrNull()
        val nativeTools = nativeCall != null && runCatching {
            Json.parseToJsonElement(nativeCall.arguments).jsonObject["text"]?.toString()?.trim('"') == "ok"
        }.getOrDefault(false)
        profile = profile.copy(nativeTools = nativeTools)
        checks += ProbeCheck(
            "native_tools",
            nativeTools,
            if (nativeTools) "Native tool calls are available." else "Native tool calls were not confirmed."
        )

        val toolRole = if (nativeTools && nativeCall != null) {
            runCatching {
                withTimeout(20_000) {
                    val response = candidate(profile.copy(nativeTools = true, systemRole = systemPassed, toolRole = true))
                        .complete(ChatRequest(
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
        checks += ProbeCheck(
            "tool_result_role",
            toolRole,
            if (toolRole) "Tool result messages were accepted." else "Tool result role was not confirmed; Kestrel will send results as user messages."
        )

        val textProtocol = runCatching {
            withTimeout(20_000) {
                val response = candidate(profile.copy(nativeTools = false, textProtocolWorks = true)).complete(ChatRequest(
                    model,
                    listOf(ChatMessage(
                        MessageRole.USER,
                        "For this test only, emit exactly one tool block and no prose: <kestrel_tool name=\"probe_echo\">{\"text\":\"ok\"}</kestrel_tool>"
                    )),
                    tools = listOf(dummyTool),
                    maxOutputTokens = 64
                ))
                response.message.toolCalls.any { call ->
                    call.name == "probe_echo" &&
                        runCatching {
                            Json.parseToJsonElement(call.arguments).jsonObject["text"]?.toString()?.trim('"') == "ok"
                        }.getOrDefault(false)
                }
            }
        }.getOrDefault(false)
        profile = profile.copy(textProtocolWorks = textProtocol)
        checks += ProbeCheck(
            "text_tool_protocol",
            textProtocol,
            if (textProtocol) "The text tool protocol is available." else "The text tool protocol was not confirmed."
        )

        val streaming = runCatching {
            withTimeout(20_000) {
                val chunks = candidate(profile.copy(streaming = true)).stream(ChatRequest(
                    model,
                    listOf(ChatMessage(MessageRole.USER, "Reply with the single word stream.")),
                    maxOutputTokens = 12,
                    stream = true
                )).toList()
                chunks.any { it.text.isNotEmpty() || it.finished }
            }
        }.getOrDefault(false)
        profile = profile.copy(streaming = streaming)
        checks += ProbeCheck(
            "streaming",
            streaming,
            if (streaming) "Streaming responses are available." else "Streaming was not confirmed; Kestrel will use complete responses."
        )

        val streamingTools = if (nativeTools && streaming) {
            runCatching {
                withTimeout(20_000) {
                    val chunks = candidate(profile.copy(nativeTools = true, streaming = true, streamingToolCalls = true))
                        .stream(ChatRequest(
                            model,
                            listOf(ChatMessage(
                                MessageRole.USER,
                                "Call probe_echo with text exactly ok. Do not answer in prose."
                            )),
                            tools = listOf(dummyTool),
                            maxOutputTokens = 64,
                            stream = true
                        )).toList()
                    chunks.flatMap { it.toolCalls }.any { it.name == "probe_echo" }
                }
            }.getOrDefault(false)
        } else false
        profile = profile.copy(streamingToolCalls = streamingTools)
        checks += ProbeCheck(
            "streaming_tool_calls",
            streamingTools,
            if (streamingTools) "Streaming tool-call deltas are available." else "Streaming tool calls were not confirmed."
        )

        // These probes need request fields/image parts not exposed by ChatRequest yet; keep them untested.
        checks += ProbeCheck("vision", null, "Vision probing is unavailable until ChatRequest supports image parts.")
        checks += ProbeCheck("json_mode", null, "JSON-mode probing is unavailable until ChatRequest exposes JSON mode.")
        checks += ProbeCheck("max_tokens_field", null, "The token field is selected by the provider adapter; an alternate-field retry probe is not yet exposed.")
        checks += ProbeCheck("temperature", null, "Temperature probing is unavailable until ChatRequest exposes temperature.")

        profile = profile.copy(probedAt = System.currentTimeMillis())
        return ProbeReport(providerId, model, profile, checks, ProviderFallbackLadder.choose(profile))
    }

    private fun report(profile: CapabilityProfile, checks: List<ProbeCheck>): ProbeReport {
        val tested = profile.copy(probedAt = System.currentTimeMillis())
        return ProbeReport(providerId, model, tested, checks, ProviderFallbackLadder.choose(tested))
    }

    private fun friendly(error: Throwable): String =
        error.message?.takeIf { it.isNotBlank() } ?: "The provider could not complete this capability check."
}
