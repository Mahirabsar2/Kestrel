package com.kestrel.app.provider

enum class ReasoningField { NONE, REASONING_CONTENT, THINKING_BLOCKS, UNKNOWN }
enum class MaxTokensField { MAX_TOKENS, MAX_COMPLETION_TOKENS }

data class CapabilityProfile(
    val nativeTools: Boolean = false,
    val parallelToolCalls: Boolean = false,
    val streaming: Boolean = false,
    val streamingToolCalls: Boolean = false,
    val systemRole: Boolean = false,
    val toolRole: Boolean = false,
    val vision: Boolean = false,
    val jsonMode: Boolean = false,
    val reasoningFields: ReasoningField = ReasoningField.NONE,
    val maxTokensField: MaxTokensField = MaxTokensField.MAX_TOKENS,
    val supportsTemperature: Boolean = false,
    val contextWindowTokens: Int? = null,
    val probedAt: Long? = null,
    val probeVersion: Int = 1,
    val textProtocolWorks: Boolean = false
)

enum class ProviderFallbackLevel {
    NATIVE_TOOLS,
    NATIVE_WITH_ROLE_WORKAROUNDS,
    TEXT_TOOL_PROTOCOL,
    CHAT_ONLY
}

object ProviderFallbackLadder {
    fun choose(profile: CapabilityProfile): ProviderFallbackLevel = when {
        profile.nativeTools && profile.systemRole && profile.toolRole ->
            ProviderFallbackLevel.NATIVE_TOOLS
        profile.nativeTools && (profile.systemRole || !profile.systemRole || !profile.toolRole) ->
            ProviderFallbackLevel.NATIVE_WITH_ROLE_WORKAROUNDS
        profile.textProtocolWorks -> ProviderFallbackLevel.TEXT_TOOL_PROTOCOL
        else -> ProviderFallbackLevel.CHAT_ONLY
    }
}
