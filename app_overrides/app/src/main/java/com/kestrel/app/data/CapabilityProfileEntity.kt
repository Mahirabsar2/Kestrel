package com.kestrel.app.data

import androidx.room.Entity

@Entity(tableName = "capability_profiles", primaryKeys = ["providerId", "model"])
data class CapabilityProfileEntity(
    val providerId: String,
    val model: String,
    val nativeTools: Boolean = false,
    val parallelToolCalls: Boolean = false,
    val streaming: Boolean = false,
    val streamingToolCalls: Boolean = false,
    val systemRole: Boolean = false,
    val toolRole: Boolean = false,
    val vision: Boolean = false,
    val jsonMode: Boolean = false,
    val reasoningFields: String = "NONE",
    val maxTokensField: String = "MAX_TOKENS",
    val supportsTemperature: Boolean = false,
    val contextWindowTokens: Int? = null,
    val probedAt: Long? = null,
    val probeVersion: Int = 1,
    val textProtocolWorks: Boolean = false
)
