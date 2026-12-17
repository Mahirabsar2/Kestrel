package com.kestrel.app.provider

import android.content.Context
import com.kestrel.app.security.SecretsStore
import kotlinx.serialization.json.*
import java.util.UUID

data class SavedProvider(
    val id: String,
    val name: String,
    val type: String,
    val baseUrl: String,
    val model: String,
    val docsUrl: String = "",
    val allowInsecureLocal: Boolean = false
)

class ProviderSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("kestrel_provider_settings", Context.MODE_PRIVATE)
    private val secrets = SecretsStore(context)
    private val json = Json { ignoreUnknownKeys = true }

    fun all(): List<SavedProvider> = runCatching {
        val source = prefs.getString("providers", "[]").orEmpty()
        (json.parseToJsonElement(source) as? JsonArray)?.mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            SavedProvider(
                id = item["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                name = item["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                type = item["type"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                baseUrl = item["baseUrl"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                model = item["model"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                docsUrl = item["docsUrl"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                allowInsecureLocal = item["allowInsecureLocal"]?.jsonPrimitive?.booleanOrNull ?: false
            )
        }.orEmpty()
    }.getOrDefault(emptyList())

    fun save(
        id: String? = null,
        name: String,
        type: String,
        baseUrl: String,
        model: String,
        docsUrl: String,
        apiKey: String,
        allowInsecureLocal: Boolean = false
    ): SavedProvider {
        require(type == "openai" || type == "anthropic")
        require(name.isNotBlank()) { "Enter a provider name." }
        require(baseUrl.isNotBlank()) { "Enter a provider base URL." }
        require(model.isNotBlank()) { "Enter the exact model name." }
        val providerId = id ?: UUID.randomUUID().toString()
        val saved = SavedProvider(providerId, name.trim(), type, baseUrl.trim(), model.trim(), docsUrl, allowInsecureLocal)
        val updated = all().filterNot { it.id == providerId } + saved
        prefs.edit().putString("providers", JsonArray(updated.map { item ->
            buildJsonObject {
                put("id", item.id)
                put("name", item.name)
                put("type", item.type)
                put("baseUrl", item.baseUrl)
                put("model", item.model)
                put("docsUrl", item.docsUrl)
                put("allowInsecureLocal", item.allowInsecureLocal)
            }
        }).toString()).apply()
        if (apiKey.isNotBlank()) secrets.put(secretKey(providerId), apiKey)
        if (prefs.getString("active_provider_id", null).isNullOrBlank()) setActive(providerId)
        return saved
    }

    fun active(): SavedProvider? {
        val id = prefs.getString("active_provider_id", null) ?: return null
        return all().firstOrNull { it.id == id }
    }

    fun setActive(id: String) {
        require(all().any { it.id == id }) { "The selected provider no longer exists." }
        prefs.edit().putString("active_provider_id", id).apply()
    }

    fun apiKey(provider: SavedProvider): String? = secrets.get(secretKey(provider.id))

    /** Active provider first, followed by other saved providers in their stored order. */
    fun fallbackChain(): List<SavedProvider> {
        val current = active() ?: return emptyList()
        return listOf(current) + all().filter { it.id != current.id }
    }

    fun profile(saved: SavedProvider): CapabilityProfile {
        val key = profileKey(saved.id, saved.model)
        val data = prefs.getString(key, null) ?: return CapabilityProfile()
        return runCatching {
            val item = json.parseToJsonElement(data).jsonObject
            CapabilityProfile(
                nativeTools = item["nativeTools"]?.jsonPrimitive?.booleanOrNull ?: false,
                parallelToolCalls = item["parallelToolCalls"]?.jsonPrimitive?.booleanOrNull ?: false,
                streaming = item["streaming"]?.jsonPrimitive?.booleanOrNull ?: false,
                streamingToolCalls = item["streamingToolCalls"]?.jsonPrimitive?.booleanOrNull ?: false,
                systemRole = item["systemRole"]?.jsonPrimitive?.booleanOrNull ?: false,
                toolRole = item["toolRole"]?.jsonPrimitive?.booleanOrNull ?: false,
                vision = item["vision"]?.jsonPrimitive?.booleanOrNull ?: false,
                jsonMode = item["jsonMode"]?.jsonPrimitive?.booleanOrNull ?: false,
                reasoningFields = runCatching {
                    ReasoningField.valueOf(item["reasoningFields"]?.jsonPrimitive?.content ?: "NONE")
                }.getOrDefault(ReasoningField.NONE),
                maxTokensField = runCatching {
                    MaxTokensField.valueOf(item["maxTokensField"]?.jsonPrimitive?.content ?: "MAX_TOKENS")
                }.getOrDefault(MaxTokensField.MAX_TOKENS),
                supportsTemperature = item["supportsTemperature"]?.jsonPrimitive?.booleanOrNull ?: false,
                contextWindowTokens = item["contextWindowTokens"]?.jsonPrimitive?.intOrNull,
                probedAt = item["probedAt"]?.jsonPrimitive?.longOrNull,
                probeVersion = item["probeVersion"]?.jsonPrimitive?.intOrNull ?: 1,
                textProtocolWorks = item["textProtocolWorks"]?.jsonPrimitive?.booleanOrNull ?: false
            )
        }.getOrDefault(CapabilityProfile())
    }

    fun saveProfile(providerId: String, model: String, profile: CapabilityProfile) {
        val data = buildJsonObject {
            put("nativeTools", profile.nativeTools)
            put("parallelToolCalls", profile.parallelToolCalls)
            put("streaming", profile.streaming)
            put("streamingToolCalls", profile.streamingToolCalls)
            put("systemRole", profile.systemRole)
            put("toolRole", profile.toolRole)
            put("vision", profile.vision)
            put("jsonMode", profile.jsonMode)
            put("reasoningFields", profile.reasoningFields.name)
            put("maxTokensField", profile.maxTokensField.name)
            put("supportsTemperature", profile.supportsTemperature)
            profile.contextWindowTokens?.let { put("contextWindowTokens", it) }
            profile.probedAt?.let { put("probedAt", it) }
            put("probeVersion", profile.probeVersion)
            put("textProtocolWorks", profile.textProtocolWorks)
        }.toString()
        prefs.edit().putString(profileKey(providerId, model), data).apply()
    }

    fun resetProfile(providerId: String, model: String) {
        prefs.edit().remove(profileKey(providerId, model)).apply()
    }

    fun provider(saved: SavedProvider, profile: CapabilityProfile? = null): ModelProvider {
        val key = apiKey(saved).orEmpty()
        require(key.isNotBlank()) { "Add the API key for this provider." }
        val config = ProviderConfig(
            saved.baseUrl, key, saved.model,
            allowInsecureLocal = saved.allowInsecureLocal,
            profile = profile ?: profile(saved)
        )
        return if (saved.type == "anthropic") AnthropicCompatibleProvider(config)
        else OpenAICompatibleProvider(config)
    }

    fun delete(id: String) {
        val previous = all().firstOrNull { it.id == id }
        if (previous != null) secrets.remove(secretKey(id))
        val remaining = all().filterNot { it.id == id }
        prefs.edit().putString("providers", JsonArray(remaining.map { item ->
            buildJsonObject {
                put("id", item.id); put("name", item.name); put("type", item.type)
                put("baseUrl", item.baseUrl); put("model", item.model); put("docsUrl", item.docsUrl); put("allowInsecureLocal", item.allowInsecureLocal)
            }
        }).toString()).apply()
        if (prefs.getString("active_provider_id", null) == id) {
            prefs.edit().putString("active_provider_id", remaining.firstOrNull()?.id).apply()
        }
    }

    private fun profileKey(providerId: String, model: String) = "provider_profile_${providerId}_${model}"
    private fun secretKey(id: String) = "provider_api_key_$id"
}
