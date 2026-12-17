package com.kestrel.app

import android.app.Application
import androidx.room.Room
import com.kestrel.app.data.KestrelDatabase
import com.kestrel.app.data.MIGRATION_1_2
import com.kestrel.app.provider.ProviderPreset
import com.kestrel.app.provider.ProviderPresetCatalog
import com.kestrel.app.settings.LocaleSettingsStore

class KestrelApplication : Application() {
    lateinit var database: KestrelDatabase
        private set

    var providerPresets: List<ProviderPreset> = emptyList()
        private set

    var providerPresetLoadError: String? = null
        private set

    override fun onCreate() {
        super.onCreate()
        LocaleSettingsStore(this).apply()
        providerPresets = runCatching { ProviderPresetCatalog.load(this) }
            .onFailure { providerPresetLoadError = it.message ?: "Provider presets could not be loaded." }
            .getOrDefault(emptyList())

        database = Room.databaseBuilder(this, KestrelDatabase::class.java, "kestrel.db")
            .addMigrations(MIGRATION_1_2)
            .fallbackToDestructiveMigration()
            .build()
    }
}
