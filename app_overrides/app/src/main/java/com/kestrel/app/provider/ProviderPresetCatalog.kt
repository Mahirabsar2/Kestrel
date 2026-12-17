package com.kestrel.app.provider

import android.content.Context
import kotlinx.serialization.json.*

data class ProviderPreset(
    val id: String,
    val displayName: String,
    val type: String,
    val defaultBaseUrl: String,
    val docsUrl: String,
    val knownModels: List<String>,
    val modelListEndpointUsuallyAvailable: Boolean
)

object ProviderPresetCatalog {
    private val parser = Json { ignoreUnknownKeys = true }

    fun load(context: Context): List<ProviderPreset> {
        val source = context.assets.open("presets/providers.json").bufferedReader().use { it.readText() }
        val root = parser.parseToJsonElement(source).jsonObject
        val rows = root["presets"] as? JsonArray
            ?: throw IllegalStateException("Provider presets file is missing its presets list.")
        val presets = rows.mapIndexed { index, element ->
            val item = element as? JsonObject
                ?: throw IllegalStateException("Provider preset ${index + 1} is not an object.")
            fun required(key: String): String = item[key]?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Provider preset ${index + 1} is missing '$key'.")
            val type = required("type")
            require(type == "openai" || type == "anthropic") {
                "Provider preset '${item["id"]}' has an unsupported provider type."
            }
            ProviderPreset(
                id = required("id"),
                displayName = required("displayName"),
                type = type,
                defaultBaseUrl = item["defaultBaseUrl"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                docsUrl = item["docsUrl"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                knownModels = (item["knownModels"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(),
                modelListEndpointUsuallyAvailable = item["modelListEndpointUsuallyAvailable"]?.jsonPrimitive?.booleanOrNull ?: false
            )
        }
        require(presets.map { it.id }.distinct().size == presets.size) {
            "Provider preset IDs must be unique."
        }
        return presets
    }
}
