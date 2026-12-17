package com.kestrel.app.settings

import android.content.Context
import com.kestrel.app.model.PermissionMode

class AppSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("kestrel_app_settings", Context.MODE_PRIVATE)

    fun permissionMode(): PermissionMode =
        runCatching {
            PermissionMode.valueOf(prefs.getString("permission_mode", PermissionMode.ASK.name)!!)
        }.getOrDefault(PermissionMode.ASK)

    fun setPermissionMode(mode: PermissionMode) {
        prefs.edit().putString("permission_mode", mode.name).apply()
    }

    fun alwaysAllowedTools(): Set<String> =
        prefs.getStringSet("always_allowed_tools", emptySet())?.toSet().orEmpty()

    fun addAlwaysAllowed(toolName: String) {
        val updated = alwaysAllowedTools() + toolName
        prefs.edit().putStringSet("always_allowed_tools", updated).apply()
    }

    fun revokeAlwaysAllowed(toolName: String) {
        val updated = alwaysAllowedTools() - toolName
        prefs.edit().putStringSet("always_allowed_tools", updated).apply()
    }

    fun setAppearance(value: String) {
        require(value in setOf("system", "light", "dark"))
        prefs.edit().putString("appearance", value).apply()
    }

    fun appearance(): String = prefs.getString("appearance", "system") ?: "system"

    fun onboardingComplete(): Boolean = prefs.getBoolean("onboarding_complete", false)

    fun completeOnboarding() {
        prefs.edit().putBoolean("onboarding_complete", true).apply()
    }

    fun autoMemoryEnabled(): Boolean = prefs.getBoolean("auto_memory_enabled", false)

    fun setAutoMemoryEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("auto_memory_enabled", enabled).apply()
    }
}
